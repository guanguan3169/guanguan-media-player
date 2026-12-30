package com.github.catvod.crawler.js;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import com.github.catvod.Proxy;
import com.github.catvod.crawler.js.rsa.RSAEncrypt;
import com.whl.quickjs.wrapper.ContextSetter;
import com.whl.quickjs.wrapper.Function;
import com.whl.quickjs.wrapper.JSArray;
import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSFunction;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.JSUtils;
import com.whl.quickjs.wrapper.QuickJSContext;

import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;

import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

public class Global {
    private QuickJSContext runtime;
    public ExecutorService executor;
    private final Timer timer;
    private final String httpTag;
    private volatile String func;
    // SYMPL 1.13：spider 销毁（切接口/切站重建）后 executor 已 shutdown，
    // 在途 async req 的 OkHttp 回调再 submit 会抛 RejectedExecutionException
    // 直接崩进程（1.12 真机启动崩溃）。closed 在销毁最先置位：迟到回调
    // 一律安全丢弃，在途 call 全部取消，等待的 Promise 由 JsSpider.destroy
    // 主动以错误完成，不干等超时。
    private volatile boolean closed;
    private final Set<Call> inFlight = ConcurrentHashMap.newKeySet();

    /** spider 销毁时调用：先关门，再取消在途请求与定时器 */
    public void close() {
        closed = true;
        try {
            timer.cancel();
        } catch (Throwable ignored) {
        }
        for (Call call : inFlight) {
            try {
                call.cancel();
            } catch (Throwable ignored) {
            }
        }
        inFlight.clear();
    }

    public boolean isClosed() {
        return closed;
    }

    /**
     * 回调统一入口：已关直接丢弃；submit 与 shutdown 竞态被拒也丢弃；
     * 已排队但执行前被关的，执行时再判一次，绝不碰已销毁的 JS 上下文。
     * onDropped 做资源清理（如关 Response body）。
     */
    private boolean postToJs(Runnable runnable, Runnable onDropped) {
        if (closed) {
            if (onDropped != null) onDropped.run();
            return false;
        }
        try {
            executor.submit(() -> {
                if (closed) {
                    if (onDropped != null) onDropped.run();
                    return;
                }
                runnable.run();
            });
            return true;
        } catch (RejectedExecutionException e) {
            if (onDropped != null) onDropped.run();
            return false;
        }
    }

    public Global(ExecutorService executor) {
        this(executor, "js_okhttp_tag");
    }

    public Global(ExecutorService executor, String httpTag) {
        this.executor = executor;
        this.timer = new Timer();
        this.httpTag = httpTag;
    }

    /** 当前调用的源方法，请求按「源 + 方法」打 tag，取消搜索时不会误伤详情 */
    public void setFunc(String func) {
        this.func = func;
    }

    public void clearFunc() {
        this.func = null;
    }

    private String httpTag() {
        String current = func;
        return current == null ? httpTag : httpTag + ":" + current;
    }

    @Keep
    @Function
    public String getProxy(boolean local) {
        return Proxy.getUrl(local) + "?do=js";
    }

    @Keep
    @Function
    public String js2Proxy(Boolean dynamic, Integer siteType, String siteKey, String url, JSObject headers) {
        boolean local = dynamic == null || !dynamic;
        return getProxy(local) + "&from=catvod" + "&siteType=" + siteType + "&siteKey=" + siteKey + "&header=" + URLEncoder.encode(headers.stringify()) + "&url=" + URLEncoder.encode(url);
    }

    @Keep
    @Function
    public String joinUrl(String parent, String child) {
        return HtmlParser.joinUrl(parent, child);
    }

    @Keep
    @Function
    public String pd(String html, String rule, String add_url) {
        return HtmlParser.parseDomForUrl(html, rule, add_url);
    }

    @Keep
    @Function
    public String pdfh(String html, String rule) {
        return HtmlParser.parseDomForUrl(html, rule, "");
    }

    @Keep
    @Function
    public JSArray pdfa(String html, String rule) {

        return new JSUtils<String>().toArray(runtime, HtmlParser.parseDomForArray(html, rule));
    }

    @Keep
    @Function
    public JSArray pdfla(String html, String p1, String list_text, String list_url, String add_url) {
        return new JSUtils<String>().toArray(runtime, HtmlParser.parseDomForList(html, p1, list_text, list_url, add_url));
    }

    @Keep
    @Function
    public String s2t(String text) {
        try {
            return Trans.s2t(false, text);
        } catch (Exception e) {
            return "";
        }
    }

    @Keep
    @Function
    public String t2s(String text) {
        try {
            return Trans.t2s(false, text);
        } catch (Exception e) {
            return "";
        }
    }

    @Keep
    @Function
    public String aesX(String mode, boolean encrypt, String input, boolean inBase64, String key, String iv, boolean outBase64) {
        String result = Crypto.aes(mode, encrypt, input, inBase64, key, iv, outBase64);
        //LOG.e("aesX",String.format("mode:%s\nencrypt:%s\ninBase64:%s\noutBase64:%s\nkey:%s\niv:%s\ninput:\n%s\nresult:\n%s", mode, encrypt, inBase64, outBase64, key, iv, input, result));
        return result;
    }

    @Keep
    @Function
    public String rsaX(String mode, boolean pub, boolean encrypt, String input, boolean inBase64, String key, boolean outBase64) {
        String result = Crypto.rsa(mode, pub, encrypt, input, inBase64, key, outBase64);
        //LOG.e("aesX",String.format("mode:%s\npub:%s\nencrypt:%s\ninBase64:%s\noutBase64:%s\nkey:\n%s\ninput:\n%s\nresult:\n%s", mode, pub, encrypt, inBase64, outBase64, key, input, result));
        return result;
    }

    @Keep
    @Function
    public String rsaEncrypt(String data, String key) {
        return  rsaEncrypt(data, key, null);
    }
    /**
     * RSA 加密
     *
     * @param data    要加密的数据
     * @param key     密钥，type 为 1 则公钥，type 为 2 则私钥
     * @param options 加密的选项，包含加密配置和类型：{ config: "RSA/ECB/PKCS1Padding", type: 1, long: 1 }
     *                config 加密的配置，默认 RSA/ECB/PKCS1Padding （可选）
     *                type 加密类型，1 公钥加密 私钥解密，2 私钥加密 公钥解密（可选，默认 1）
     *                long 加密方式，1 普通，2 分段（可选，默认 1）
     *                block 分段长度，false 固定117，true 自动（可选，默认 true ）
     * @return 返回加密结果
     */

    @Keep
    @Function
    public String rsaEncrypt(String data, String key, JSObject options) {
        int mLong = 1;
        int mType = 1;
        boolean mBlock = true;
        String mConfig = null;
        if (options != null) {
            JSONObject op = JSUtils.toJsonObject(options);
            if (op.has("config")) {
                try {
                    mConfig = (String) op.get("config");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("type")) {
                try {
                    mType = ((Double) op.get("type")).intValue();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("long")) {
                try {
                    mLong = ((Double) op.get("long")).intValue();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("block")) {
                try {
                    mBlock = (Boolean) op.get("block");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
        try {
            switch (mType) {
                case 1:
                    if (mConfig != null) {
                        return RSAEncrypt.encryptByPublicKey(data, key, mConfig, mLong, mBlock);
                    } else {
                        return RSAEncrypt.encryptByPublicKey(data, key, mLong, mBlock);
                    }
                case 2:
                    if (mConfig != null) {
                        return RSAEncrypt.encryptByPrivateKey(data, key, mConfig, mLong, mBlock);
                    } else {
                        return RSAEncrypt.encryptByPrivateKey(data, key, mLong, mBlock);
                    }
                default:
                    return "";
            }
        } catch (Exception e) {
            return "";
        }
    }

    @Keep
    @Function
    public String rsaDecrypt(String encryptBase64Data, String key) {
        return  rsaDecrypt(encryptBase64Data, key, null);
    }

    /**
     * RSA 解密
     *
     * @param encryptBase64Data 加密后的 Base64 字符串
     * @param key               密钥，type 为 1 则私钥，type 为 2 则公钥
     * @param options           解密的选项，包含解密配置和类型：{ config: "RSA/ECB/PKCS1Padding", type: 1, long: 1 }
     *                          config 解密的配置，默认 RSA/ECB/PKCS1Padding （可选）
     *                          type 解密类型，1 公钥加密 私钥解密，2 私钥加密 公钥解密（可选，默认 1）
     *                          long 解密方式，1 普通，2 分段（可选，默认 1）
     *                          block 分段长度，false 固定128，true 自动（可选，默认 true ）
     * @return 返回解密结果
     */
    @Keep
    @Function
    public String rsaDecrypt(String encryptBase64Data, String key, JSObject options) {
        int mLong = 1;
        int mType = 1;
        boolean mBlock = true;
        String mConfig = null;
        if (options != null) {
            JSONObject op = JSUtils.toJsonObject(options);
            if (op.has("config")) {
                try {
                    mConfig = (String) op.get("config");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("type")) {
                try {
                    mType = ((Double) op.get("type")).intValue();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("long")) {
                try {
                    mLong = ((Double) op.get("long")).intValue();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            if (op.has("block")) {
                try {
                    mBlock = (Boolean) op.get("block");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
        try {
            switch (mType) {
                case 1:
                    if (mConfig != null) {
                        return RSAEncrypt.decryptByPrivateKey(encryptBase64Data, key, mConfig, mLong, mBlock);
                    } else {
                        return RSAEncrypt.decryptByPrivateKey(encryptBase64Data, key, mLong, mBlock);
                    }
                case 2:
                    if (mConfig != null) {
                        return RSAEncrypt.decryptByPublicKey(encryptBase64Data, key, mConfig, mLong, mBlock);
                    } else {
                        return RSAEncrypt.decryptByPublicKey(encryptBase64Data, key, mLong, mBlock);
                    }
                default:
                    return "";
            }
        } catch (Exception e) {
            return "";
        }
    }

    /** 源里写的是 new JSFile(path)，原生函数不能被 new，实际构造函数在 polyfill.js */
    @Keep
    @Function(name = "__jsFile")
    public JSObject JSFile(String path) {
        JsFile file = new JsFile(path);
        JSObject object = runtime.createNewJSObject();
        runtime.setProperty(object, "id", file.getId());
        for (java.lang.reflect.Method method : JsFile.class.getMethods()) {
            if (!method.isAnnotationPresent(Function.class)) continue;
            setFunction(object, method.getName(), method, file);
        }
        return object;
    }

    private void setFunction(JSObject target, String name, java.lang.reflect.Method method, Object receiver) {
        runtime.setProperty(target, name, (JSCallFunction) args -> {
            try {
                return method.invoke(receiver, args);
            } catch (Throwable th) {
                return null;
            }
        });
    }

    private JSObject req(String url, JSObject options) {
        if (closed) return Connect.error(runtime);
        try {
            Req req = Req.objectFrom(JSUtils.toJsonObject(options).toString());
            Response res = Connect.to(url, req, httpTag()).execute();
            Connect.check(url, res);
            return Connect.success(runtime, req, res);
        } catch (Exception e) {
            JsSpiderDiag.http(url, "请求异常 " + JsSpiderDiag.describe(e));
            return Connect.error(runtime);
        }
    }

    @Keep
    @Function
    public JSObject _http(String url, JSObject options) {
        JSFunction complete = options.getJSFunction("complete");
        if (complete == null) return req(url, options);
        if (closed) return Connect.error(runtime);
        Req req = Req.objectFrom(JSUtils.toJsonObject(options).toString());
        Call call = Connect.to(url, req, httpTag());
        inFlight.add(call);
        // add 与 close() 竞态：close 已扫过 inFlight 时这里自己取消
        if (closed) {
            inFlight.remove(call);
            call.cancel();
            return Connect.error(runtime);
        }
        call.enqueue(getCallback(complete, req));
        return null;
    }

    @Keep
    @Function
    public String md5X(String text) {
        return Crypto.md5(text);
    }

    @Keep
    @Function
    public String desX(String mode, boolean encrypt, String input, boolean inBase64, String key, String iv, boolean outBase64) {
        return Crypto.des(mode, encrypt, input, inBase64, key, iv, outBase64);
    }

    @Keep
    @Function
    public String base64Encode(String text) {
        try {
            return android.util.Base64.encodeToString(text.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    @Keep
    @Function
    public String base64Decode(String text) {
        try {
            return new String(android.util.Base64.decode(text, android.util.Base64.DEFAULT), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    @Keep
    @Function
    public void setTimeout(JSFunction func, Integer delay) {
        if (closed) return;
        func.hold();
        try {
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    postToJs(() -> func.call(), null);
                }
            }, delay == null ? 0 : Math.max(0, delay));
        } catch (IllegalStateException e) {
            // timer 已被 close() 取消，迟到的 setTimeout 直接丢弃
        }
    }

    private Callback getCallback(JSFunction complete, Req req) {
        return new Callback() {
            @Override
            public void onResponse(@NonNull Call call, @NonNull Response res) {
                inFlight.remove(call);
                if (closed) {
                    res.close();
                    return;
                }
                Connect.check(call.request().url().toString(), res);
                postToJs(() -> complete.call(Connect.success(runtime, req, res)), res::close);
            }

            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                inFlight.remove(call);
                if (closed) return;
                JsSpiderDiag.http(call.request().url().toString(), "请求异常 " + e);
                postToJs(() -> complete.call(Connect.error(runtime)), null);
            }
        };
    }
    @Keep
    // 声明用于依赖注入的 QuickJSContext
    @ContextSetter
    public void setJSContext(QuickJSContext runtime) {
        this.runtime = runtime;
    }

}
