package com.github.catvod.crawler.js;

import android.content.Context;
import android.text.TextUtils;
import android.util.Base64;
import com.github.catvod.crawler.Spider;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.MD5;

import com.whl.quickjs.wrapper.ContextSetter;
import com.whl.quickjs.wrapper.Function;
import com.whl.quickjs.wrapper.JSArray;

import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSMethod;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.JSUtils;
import com.whl.quickjs.wrapper.QuickJSContext;
import com.whl.quickjs.wrapper.UriUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;


public class JsSpider extends Spider {

    private static final byte BYTECODE_VERSION = 67;
    private static final String SEARCH_TAG = ":search";
    private static final String EMPTY_MODULE_CODE =
            "const empty = null;\n" +
            "export default empty;\n" +
            "export const JSEncrypt = empty;\n" +
            "export const NodeRSA = empty;\n" +
            "export const pako = empty;\n" +
            "export const JSON5 = empty;\n" +
            "export const mb = empty;\n" +
            "export const parse = empty;\n" +
            "export const stringify = empty;\n" +
            "export const inflate = empty;\n" +
            "export const deflate = empty;\n" +
            "export const gzip = empty;\n" +
            "export const ungzip = empty;\n" +
            "export const encrypt = empty;\n" +
            "export const decrypt = empty;\n" +
            // cat.js 的命名导出：库加载失败时 import {Crypto} 也不能因缺导出整站链接失败
            "export const Crypto = empty;\n" +
            "export const cheerio = empty;\n" +
            "export const dayjs = empty;\n" +
            "export const Uri = empty;\n" +
            "export const _ = empty;\n" +
            "export const html = empty;\n" +
            "export const jinja2 = empty;\n" +
            "export const jp = empty;\n" +
            "export const jpo = empty;\n" +
            "export const load = empty;\n" +
            "export const merge = empty;\n" +
            "export const parseHTML = empty;\n" +
            "export const root = empty;\n" +
            "export const text = empty;\n" +
            "export const xml = empty;\n" +
            "export const contains = empty;";

    private final ExecutorService executor;
    private final Class<?> dex;
    private QuickJSContext ctx;
    private JSObject jsObject;
    private final String key;
    private final String api;
    private Global global;
    private boolean cat;
    private volatile boolean loaded;
    // SYMPL 1.9：init 抛错（如 ext 拉取失败）标记失效，JsLoader 下次 getSpider
    // 会销毁重建重试；此前 init 空 catch、loaded 只代表脚本求值，一次失败永久空。
    private volatile boolean initFailed;
    private byte[] emptyModuleBytecode;
    private final AtomicBoolean destroyed = new AtomicBoolean(false);
    // SYMPL 1.13：正在等 Promise 的调用登记表，destroy 时逐个以错误完成，
    // 等待线程立刻醒来报错，不干等 90/180 秒超时。
    private final Set<Async.Result> activeResults = ConcurrentHashMap.newKeySet();

    public JsSpider(String key, String api, Class<?> cls) throws Exception {
        this.key = "J" + MD5.encode(key);
        this.executor = Executors.newSingleThreadExecutor();
        this.api = api;
        this.dex = cls;
        initializeJS();
    }
    public void cancelByTag() {
        Connect.cancelByTag(key);
    }

    /** 只掐搜索请求，不碰正在跑的详情/播放 */
    @Override
    public void cancelSearch() {
        Connect.cancelByTag(key + SEARCH_TAG);
    }

    private JSObject createObject() {
        return ctx.createNewJSObject();
    }

    private JSArray createArray() {
        return ctx.createNewJSArray();
    }

    private void set(JSObject object, String name, Object value) {
        ctx.setProperty(object, name, value);
    }

    private Object get(JSObject object, String name) {
        return ctx.getProperty(object, name);
    }

    private JSONArray toJsonArray(JSArray array) {
        return JSUtils.toJsonArray(array);
    }

    private void bind(JSObject target, Object receiver) {
        for (Method method : receiver.getClass().getMethods()) {
            if (method.isAnnotationPresent(ContextSetter.class)) {
                try {
                    method.invoke(receiver, ctx);
                } catch (Throwable ignored) {
                }
            }
        }
        for (Method method : receiver.getClass().getMethods()) {
            if (!isQuickJsMethod(method)) continue;
            String name = methodName(method);
            set(target, name, new JSCallFunction() {
                @Override
                public Object call(Object... args) {
                    try {
                        return method.invoke(receiver, args);
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            });
        }
    }

    private boolean isQuickJsMethod(Method method) {
        return method.isAnnotationPresent(Function.class) || method.isAnnotationPresent(JSMethod.class);
    }

    private String methodName(Method method) {
        Function function = method.getAnnotation(Function.class);
        if (function != null && !TextUtils.isEmpty(function.name())) return function.name();
        return method.getName();
    }

    private void submit(Runnable runnable) {
        if (destroyed.get()) return;
        try {
            executor.submit(runnable);
        } catch (RejectedExecutionException ignored) {
            // 与 destroy 的 shutdown 竞态：迟到任务安全丢弃，不崩进程
        }
    }

    private <T> Future<T> submit(Callable<T> callable) {
        if (destroyed.get()) throw new IllegalStateException("源已销毁");
        try {
            return executor.submit(callable);
        } catch (RejectedExecutionException e) {
            throw new IllegalStateException("源已销毁", e);
        }
    }

    private Object call(String func, Object... args) {
        if (destroyed.get() || jsObject == null) {
            JsSpiderDiag.report(api, func, "源未加载完成");
            return null;
        }
        try {
            // SYMPL 1.12：只把「调用源方法 + 挂 then/catch」放 JS 单线程执行，
            // 等 Promise 的 latch 必须在调用线程等。旧写法在 executor 线程里
            // latch.await()，而 async:true 的 http 回调和 setTimeout 回调也要
            // executor.submit 回同一单线程——回调排在等待者后面永不执行，
            // smtv 这类全程 await req(async:true) 的源 init/home 永挂骨架屏。
            Async.Result result = submit(() -> {
                JsSpiderDiag.enter(api);
                if (global != null) global.setFunc(func);
                try {
                    return Async.run(jsObject, func, args);
                } finally {
                    JsSpiderDiag.leave();
                }
            }).get();
            activeResults.add(result);
            try {
                // 登记与 destroy 竞态：destroy 已扫过登记表时这里自己失败
                if (destroyed.get()) result.fail(new IllegalStateException("源已销毁"));
                Object value = result.get(timeoutMs(func));
                if (result.isMissing()) JsSpiderDiag.report(api, func, "源没有实现 " + func);
                return value;
            } finally {
                activeResults.remove(result);
                if (global != null) global.clearFunc();
            }
        } catch (InterruptedException | ExecutionException e) {
            if ("init".equals(func)) initFailed = true;
            JsSpiderDiag.report(api, func, e);
            return null;
        } catch (Exception e) {
            // 超时等：显形报错返回空，首页走错误页而不是无限骨架屏
            if ("init".equals(func)) initFailed = true;
            JsSpiderDiag.report(api, func, e);
            return null;
        }
    }

    private static long timeoutMs(String func) {
        // play 可能逐条线路重试（smtv 最多 8 条 × 15 秒），给足；其余 90 秒
        return "play".equals(func) ? 180_000L : 90_000L;
    }

    /** 源脚本是否加载成功（init 抛错也算失效，可重试） */
    public boolean isLoaded() {
        return loaded && jsObject != null && !initFailed;
    }

    private JSObject cfg(String ext) {
        JSObject cfg = createObject();
        set(cfg, "stype", 3);
        set(cfg, "skey", TextUtils.isEmpty(siteKey) ? key : siteKey);
        // smtv 模板 ext 是对象 {cos,main,masterKey,appId,edition}，必须原样以对象进 cfg.ext；
        // 数组型 ext 同理。ctx.parse 返回 JSObject/JSArray 都可直接挂。
        if (Json.invalid(ext)) set(cfg, "ext", ext);
        else set(cfg, "ext", ctx.parse(ext));
        return cfg;
    }

    /**
     * api 带鉴权参数（如 drpy2.min.js?k=xxx）时，ext 和相对模块同站无参数会被服务端 403，
     * 规则加载不到、home 返回空。同站且无 query 时把 api 的 query 跟过去；
     * ext 是相对路径时先按 api 地址解析。
     */
    private String withApiQuery(String url) {
        try {
            if (url == null || api == null) return url;
            // ext 是 JSON 对象/数组字符串时不是地址，绝不能按相对路径改写
            String trimmed = url.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) return url;
            int q = api.indexOf('?');
            if (q < 0 || q == api.length() - 1) return url;
            String query = api.substring(q + 1);
            String target = url.trim();
            if (target.startsWith("./") || target.startsWith("../")) {
                target = UriUtil.resolve(api, target);
            }
            if (!target.startsWith("http://") && !target.startsWith("https://")) return url;
            if (target.contains("?")) return target;
            String apiHost = hostOf(api);
            if (apiHost == null || !apiHost.equals(hostOf(target))) return target;
            return target + "?" + query;
        } catch (Throwable ignored) {
            return url;
        }
    }

    private static String hostOf(String url) {
        try {
            int start = url.indexOf("://");
            if (start < 0) return null;
            int end = url.indexOf('/', start + 3);
            return end < 0 ? url.substring(start + 3) : url.substring(start + 3, end);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void init(Context context, String extend) {
        try {
            String ext = withApiQuery(extend);
            if (cat) call("init", submit(() -> cfg(ext)).get());
            else call("init", Json.valid(ext) ? ctx.parse(ext) : ext);
        } catch (Exception e) {
            initFailed = true;
            JsSpiderDiag.report(api, "init", e);
        }
    }

    @Override
    public String homeContent(boolean filter) {
        try {
            return (String) call("home", filter);
        }catch (Exception e){
           return null;
        }
    }

    @Override
    public String homeVideoContent() {
        try {
            return (String) call("homeVod");
        }catch (Exception e){
            return null;
        }
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend)  {
        try {
            JSObject obj = submit(() -> new JSUtils<String>().toObj(ctx, extend)).get();
            String result = (String) call("category", tid, pg, filter, obj);
            return Json.categoryPage(result, pg);
        }catch (Exception e){
            return null;
        }
    }

    @Override
    public String detailContent(List<String> ids)  {
        try {
            return (String) call("detail", ids.get(0));
        }catch (Exception e){
            return null;
        }
    }

    @Override
    public String searchContent(String key, boolean quick)  {
        try {
            return (String) call("search", key, quick);
        }catch (Exception e){
            return null;
        }
    }


    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) {
        try {
            JSArray array = submit(() -> new JSUtils<String>().toArray(ctx, vipFlags)).get();
            return (String) call("play", flag, id, array);
        }catch (Exception e){
            return null;
        }
    }

    @Override
    public String liveContent(String url) {
        try {
            return (String) call("live", url);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean manualVideoCheck()  {
        try {
            return (Boolean) call("sniffer");
        }catch (Exception e){
            return false;
        }
    }

    @Override
    public boolean isVideoFormat(String url) {
        try {
            return (Boolean) call("isVideo", url);
        }catch (Exception e){
            return false;
        }
    }

    @Override
    public Object[] proxyLocal(Map<String, String> params)  {
        try {
            if ("catvod".equals(params.get("from"))) return proxy2(params);
            else return submit(() -> proxy1(params)).get();

        }catch (Exception E){
            return new Object[0];
        }
    }

    @Override
    public String action(String action) {
        try {
            return (String) call("action", action);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String callExtension(String method, Map<String, Object> args) throws Exception {
        Object result;
        if ("commentContent".equals(method) || "comment".equals(method)) {
            Object ids = submit(() -> ctx.parse(new org.json.JSONArray((List<?>) args.get("ids")).toString())).get();
            result = call(method, ids, String.valueOf(args.get("pg")));
        } else {
            Object object = submit(() -> ctx.parse(new JSONObject(args).toString())).get();
            result = call(method, object);
        }
        if (result instanceof JSObject) {
            JSObject object = (JSObject) result;
            return submit(object::stringify).get();
        }
        return result == null ? null : result.toString();
    }

    @Override
    public void destroy() {
        if (!destroyed.compareAndSet(false, true)) return;
        // SYMPL 1.13：先关 Global 的门（取消在途 async req 与定时器，
        // 迟到回调一律丢弃），再唤醒所有等 Promise 的线程，最后才销毁
        // JS 上下文并 shutdown executor。旧顺序只 shutdown 不设防，
        // OkHttp 回调线程往已终止的池 submit 直接崩进程。
        if (global != null) global.close();
        for (Async.Result result : activeResults) {
            result.fail(new IllegalStateException("源已销毁"));
        }
        activeResults.clear();
        try {
            executor.submit(() -> {
                try {
                    jsObject = null;
                    if (ctx != null) ctx.destroy();
                } catch (Throwable th) {
                    LOG.i("echo-js-destroy-error " + th.getMessage());
                } finally {
                    executor.shutdown();
                }
            });
        } catch (Throwable th) {
            executor.shutdownNow();
        }
    }

    private static final String SPIDER_STRING_CODE = "import * as spider from '%s'\n\n" +
            "if (!globalThis.__JS_SPIDER__) {\n" +
            "    if (spider.__jsEvalReturn) {\n" +
            "        globalThis.req = http\n" +
            "        globalThis.__JS_SPIDER__ = spider.__jsEvalReturn()\n" +
            "        globalThis.__JS_SPIDER__.is_cat = true\n" +
            "    } else if (spider.default) {\n" +
            "        globalThis.__JS_SPIDER__ = typeof spider.default === 'function' ? spider.default() : spider.default\n" +
            "    }\n" +
            "}\n";
    private void initializeJS() throws Exception {
        submit(() -> {
            if (ctx == null) createCtx();
            if (dex != null) createDex();

            String content = FileUtils.loadModule(api);            
            if (isInvalidModuleContent(content)) {
                JsSpiderDiag.report(api, "load", "源脚本为空或抓取失败");
                return null;
            }
            
            if(content.startsWith("//bb")){
                cat = true;
                byte[] b = Base64.decode(content.replace("//bb",""), 0);
                try {
                    ctx.execute(byteFF(b));
                    ctx.evaluateModule(String.format(SPIDER_STRING_CODE, key + ".js") + "globalThis." + key + " = globalThis.__JS_SPIDER__;", "tv_box_root.js");
                } catch (Throwable th) {
                    JsSpiderDiag.report(api, "load", th);
                    return null;
                }
                //ctx.execute(byteFF(b), key + ".js","__jsEvalReturn");
                //ctx.evaluate("globalThis." + key + " = __JS_SPIDER__;");
            } else {
                if (content.contains("__JS_SPIDER__")) {
                    content = content.replaceAll("__JS_SPIDER__\\s*=", "export default ");
                }
                String moduleExtName = "default";
                // SYMPL 1.17：gg5 这类双导出模板同时有 __jsEvalReturn 和
                // export default。SPIDER_STRING_CODE 优先走 __jsEvalReturn
                // （CatVod 约定，init 收 cfg 对象含 ext），cat 标记必须跟它
                // 一致；旧条件要求「有 __jsEvalReturn 且无 export default」
                // 才置 cat，双导出源 init 收到的是 ext 裸字符串，源里
                // cfg.ext 取不到、域名为空，home 恒返回空分类（星剧/火花
                // 首页暂无内容，OK影视正常）。
                if (content.contains("__jsEvalReturn")) {
                    moduleExtName = "__jsEvalReturn";
                    cat = true;
                }
                try {
                    ctx.evaluateModule(content, api);
                    ctx.evaluateModule(String.format(SPIDER_STRING_CODE, api) + "globalThis." + key + " = globalThis.__JS_SPIDER__;", "tv_box_root.js");
                } catch (Throwable th) {
                    JsSpiderDiag.report(api, "load", th);
                    return null;
                }
                //ctx.evaluateModule(content, api, moduleExtName);
                //ctx.evaluate("globalThis." + key + " = __JS_SPIDER__;");                
            }
            jsObject = (JSObject) get(ctx.getGlobalObject(), key);
            if (jsObject != null) {
                jsObject.hold();
                // SPIDER_STRING_CODE 走 __jsEvalReturn 时给对象打了 is_cat，
                // 以它为准再同步一次，避免脚本形态判断与实际入口不一致
                try {
                    Object isCat = get(jsObject, "is_cat");
                    if (Boolean.TRUE.equals(isCat)) cat = true;
                } catch (Throwable ignored) {
                }
                loaded = true;
            } else {
                JsSpiderDiag.report(api, "load", "源没有导出爬虫对象");
            }
            return null;
        }).get();
    }

    public static byte[] byteFF(byte[] bytes) {
        byte[] newBt = new byte[bytes.length - 4];
        newBt[0] = BYTECODE_VERSION;
        System.arraycopy(bytes, 5, newBt, 1, bytes.length - 5);
        return newBt;
    }

    private void createCtx() {
        ctx = QuickJSContext.create();
        emptyModuleBytecode = ctx.compileModule(EMPTY_MODULE_CODE, "empty.js");
        ctx.setModuleLoader(new QuickJSContext.BytecodeModuleLoader() {
            @Override
            public byte[] getModuleBytecode(String moduleName) {
                String ss = FileUtils.loadModule(moduleName);
                if (isInvalidModuleContent(ss)) {
                    JsSpiderDiag.report(api, "module", moduleName + " 加载为空");
                    return compileEmptyModule(moduleName);
                }
                if(ss.startsWith("//DRPY")){
                    try {
                        byte[] bytes = bytecode(Base64.decode(ss.replace("//DRPY",""), Base64.URL_SAFE));
                        if (bytes == null) JsSpiderDiag.report(api, "module", moduleName + " 字节码版本不匹配");
                        return bytes == null ? compileEmptyModule(moduleName) : bytes;
                    } catch (Throwable th) {
                        JsSpiderDiag.report(api, "module", th);
                        return compileEmptyModule(moduleName);
                    }
                } else if(ss.startsWith("//bb")){
                    try {
                        byte[] b = Base64.decode(ss.replace("//bb",""), 0);
                        return byteFF(b);
                    } catch (Throwable th) {
                        JsSpiderDiag.report(api, "module", th);
                        return compileEmptyModule(moduleName);
                    }
                } else {
                    return compileModule(moduleName, ss);
                }
            }

            @Override
            public String moduleNormalizeName(String moduleBaseName, String moduleName) {
                // assets:// 内置库（cat.js 等）保持原样，不跟站点 api 拼、也不跟鉴权参数
                if (moduleName != null && moduleName.startsWith("assets://")) return moduleName;
                return withApiQuery(UriUtil.resolve(moduleBaseName, moduleName));
            }
        });
        ctx.setConsole(new QuickJSContext.Console() {
            @Override
            public void log(String s) {
                LOG.i("echo-QuJs " + s);
            }
            @Override
            public void info(String s) {
                LOG.i("echo-QuJs " + s);
            }
            @Override
            public void warn(String s) {
                LOG.i("echo-QuJs " + s);
            }
            @Override
            public void error(String s) {
                LOG.i("echo-QuJs " + s);
            }
        });

        global = new Global(executor, key);
        bind(ctx.getGlobalObject(), global);

        JSObject local = createObject();
        set(ctx.getGlobalObject(), "local", local);
        bind(local, new local());

        String net = FileUtils.loadModule("net.js");
        if (!isInvalidModuleContent(net)) ctx.getGlobalObject().getContext().evaluate(net);
        String polyfill = FileUtils.loadModule("polyfill.js");
        if (!isInvalidModuleContent(polyfill)) {
            try {
                ctx.getGlobalObject().getContext().evaluate(polyfill);
            } catch (Throwable th) {
                JsSpiderDiag.report(api, "polyfill", th);
            }
        }
        preloadTemplate();
    }

    private byte[] compileEmptyModule(String moduleName) {
        LOG.i("echo-getModuleBytecode empty :" + moduleName);
        return emptyModuleBytecode;
    }

    private static byte[] bytecode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        if (bytes[0] == BYTECODE_VERSION) return bytes;
        LOG.i("echo-bytecode-version-mismatch actual=" + bytes[0] + ", expected=" + BYTECODE_VERSION);
        return null;
    }

    private byte[] compileModule(String moduleName, String content) {
        try {
            if (moduleName != null && moduleName.contains("cheerio.min.js")) {
                byte[] bytecode = ctx.compileModule(content, "cheerio.min.js");
                FileUtils.setCacheByte("cheerio.min", bytecode);
                return bytecode;
            } else if (moduleName != null && moduleName.contains("crypto-js.js")) {
                byte[] bytecode = ctx.compileModule(content, "crypto-js.js");
                FileUtils.setCacheByte("crypto-js", bytecode);
                return bytecode;
            }
            return ctx.compileModule(content, moduleName);
        } catch (Throwable th) {
            JsSpiderDiag.report(api, "compile " + moduleName, th);
            return compileEmptyModule(moduleName);
        }
    }

    private boolean isInvalidModuleContent(String content) {
        if (TextUtils.isEmpty(content)) return true;
        String trim = content.trim();
        if (trim.startsWith("\uFEFF")) trim = trim.substring(1).trim();
        String lower = trim.toLowerCase();
        return lower.startsWith("<")
                || lower.startsWith("{\"code\":404")
                || lower.startsWith("404")
                || lower.startsWith("not found");
    }

    private void preloadTemplate() {
        try {
            String template = "import tpl from '模板.js';\n"
                    + "globalThis.muban = tpl.muban;\n"
                    + "globalThis.getMubans = tpl.getMubans;";
            ctx.evaluateModule(template, "tv_box_template.js");
        } catch (Throwable th) {
            LOG.i("echo-preloadTemplate-error " + th.getMessage());
        }
    }

    private void createDex() {
        try {
            JSObject obj = createObject();
            Class<?> clz = dex;
            Class<?>[] classes = clz.getDeclaredClasses();
            set(ctx.getGlobalObject(), "jsapi", obj);
            if (classes.length == 0) invokeSingle(clz, obj);
            if (classes.length >= 1) invokeMultiple(clz, obj);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    private void invokeSingle(Class<?> clz, JSObject jsObj) throws Throwable {
        invoke(clz, jsObj, clz.getDeclaredConstructor(QuickJSContext.class).newInstance(ctx));
    }

    private void invokeMultiple(Class<?> clz, JSObject jsObj) throws Throwable {
        for (Class<?> subClz : clz.getDeclaredClasses()) {
            Object javaObj = subClz.getDeclaredConstructor(clz).newInstance(clz.getDeclaredConstructor(QuickJSContext.class).newInstance(ctx));
            JSObject subObj = createObject();
            invoke(subClz, subObj, javaObj);
            set(jsObj, subClz.getSimpleName(), subObj);
        }
    }

    private void invoke(Class<?> clz, JSObject jsObj, Object javaObj) {
        for (Method method : clz.getMethods()) {
            if (!isQuickJsMethod(method)) continue;
            invoke(jsObj, method, javaObj);
        }
    }

    private void invoke(JSObject jsObj, Method method, Object javaObj) {
        set(jsObj, methodName(method), new JSCallFunction() {
            @Override
            public Object call(Object... objects) {
                try {
                    return method.invoke(javaObj, objects);
                } catch (Throwable e) {
                    return null;
                }
            }
        });
    }

    private String getContent() {
        String global = "globalThis." + key;
        String content = FileUtils.loadModule(api);
        if (isInvalidModuleContent(content)) {return null;}
        if (content.contains("__jsEvalReturn")) {
            ctx.evaluate("req = http");
            return content.concat(global).concat(" = __jsEvalReturn()");
        } else if (content.contains("__JS_SPIDER__")) {
            return content.replace("__JS_SPIDER__", global);
        } else {
            return content.replaceAll("export default.*?[{]", global + " = {");
        }
    }

    private Object[] proxy1(Map<String, String> params) {
        JSObject object = new JSUtils<String>().toObj(ctx, params);
        JSONArray array = toJsonArray((JSArray) jsObject.getJSFunction("proxy").call(object));
        boolean headerAvailable = array.length() > 3 && array.opt(3) != null;
        Object[] result = new Object[4];
        result[0] = array.opt(0);
        result[1] = array.opt(1);
        result[2] = getStream(array.opt(2));
        result[3] = headerAvailable ? getHeader(array.opt(3)) : null;
        if (array.length() > 4) {
            try {
                if ( array.optInt(4) == 1) {
                    String content = array.optString(2);
                    if (content.contains("base64,")) content = content.substring(content.indexOf("base64,") + 7);
                    result[2] = new ByteArrayInputStream(Base64.decode(content, Base64.DEFAULT));
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return result;
    }

    private Map<String, String> getHeader(Object headerRaw) {
        Map<String, String> headers = new HashMap<>();
        if (headerRaw instanceof JSONObject) {
            JSONObject json = (JSONObject) headerRaw;
            Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                headers.put(key, json.optString(key));
            }
        } else if (headerRaw instanceof String) {
            try {
                JSONObject json = new JSONObject((String) headerRaw);
                Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    headers.put(key, json.optString(key));
                }
            } catch (JSONException e) {
                LOG.i("getHeader: 无法解析 String 为 JSON"+ e);
            }
        } else if (headerRaw instanceof Map) {
            //noinspection unchecked
            for (Map.Entry<Object, Object> entry : ((Map<Object, Object>) headerRaw).entrySet()) {
                headers.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
            }
        }
        return headers;
    }
    
    private Object[] proxy2(Map<String, String> params) throws Exception {
        String url = params.get("url");
        String header = params.get("header");
        JSArray array = submit(() -> new JSUtils<String>().toArray(ctx, Arrays.asList(url.split("/")))).get();
        Object object = submit(() -> ctx.parse(header)).get();
        String json = (String) call("proxy", array, object);
        Res res = Res.objectFrom(json);
        String contentType = res.getContentType();
        if (TextUtils.isEmpty(contentType)) contentType = "application/octet-stream";
        Object[] result = new Object[3];
        result[0] = 200;
        result[1] = contentType;
        if (res.getBuffer() == 2) {
            result[2] = new ByteArrayInputStream(Base64.decode(res.getContent(), Base64.DEFAULT));
        } else {
            result[2] = new ByteArrayInputStream(res.getContent().getBytes());
        }
        return result;
    }
    private ByteArrayInputStream getStream(Object o) {
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            byte[] bytes = new byte[a.length()];
            for (int i = 0; i < a.length(); i++) bytes[i] = (byte) a.optInt(i);
            return new ByteArrayInputStream(bytes);
        } else {
            return new ByteArrayInputStream(o.toString().getBytes());
        }
    }
}
