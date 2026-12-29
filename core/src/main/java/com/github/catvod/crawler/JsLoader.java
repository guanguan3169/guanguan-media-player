package com.github.catvod.crawler;


import android.util.Log;

import com.github.tvbox.osc.base.App;

import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.MD5;

import com.github.catvod.crawler.js.JsSpider;

import java.io.File;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dalvik.system.DexClassLoader;

public class JsLoader {
    private static final ConcurrentHashMap<String, Spider> spiders = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> spiderFingerprints = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Class<?>> classes = new ConcurrentHashMap<>();
    //当前的Js爬虫key
    private volatile String recentKey = "";

    public static void destroy() {
        for (Spider spider : spiders.values()){
            spider.cancelByTag();
            spider.destroy();
        }
    }

    public synchronized void clear() {
        for (Spider spider : spiders.values()) {
            spider.cancelByTag();
            spider.destroy();
        }
        spiders.clear();
        spiderFingerprints.clear();
        classes.clear();
        recentKey = "";
    }

    public static void stopAll() {
        for (Spider spider : spiders.values()){
            spider.cancelByTag();
        }
    }

    /** 停搜索，不碰详情/播放正在跑的请求 */
    public static void stopSearch() {
        for (Spider spider : spiders.values()){
            spider.cancelSearch();
        }
    }

    private boolean loadClassLoader(String jar, String key) {
        boolean success = false;
        Class<?> classInit = null;
        try {
            File cacheDir = new File(App.getInstance().getCacheDir().getAbsolutePath() + "/catvod_jsapi");
            if (!cacheDir.exists())
                cacheDir.mkdirs();
            DexClassLoader classLoader = new DexClassLoader(jar, cacheDir.getAbsolutePath(), null, App.getInstance().getClassLoader());
            int count = 0;
            do {
                try {
                    try {
                        classInit = classLoader.loadClass("com.github.catvod.js.Function");
                        classInit.getDeclaredConstructor(com.whl.quickjs.wrapper.QuickJSContext.class);
                        Log.i("JSLoader", "echo-load_com.github.catvod.js.Function");
                    } catch (Throwable ignored) {
                        classInit = classLoader.loadClass("com.github.catvod.js.Method");
                        classInit.getDeclaredConstructor(com.whl.quickjs.wrapper.QuickJSContext.class);
                        Log.i("JSLoader", "echo-load_com.github.catvod.js.Method");
                    }
                    if (classInit != null) {
                        Log.i("JSLoader", "echo-自定义jsapi代码加载成功!");
                        success = true;
                        break;
                    }
                    Thread.sleep(200);
                } catch (Throwable th) {
                    th.printStackTrace();
                }
                count++;
            } while (count < 5);

            if (success) {
                classes.put(key, classInit);
            }
        } catch (Throwable th) {
            th.printStackTrace();
        }
        return success;
    }

    private Class<?> loadJarInternal(String jar, String md5, String key) {
        if (classes.containsKey(key)){
            Log.i("JSLoader", "echo-loadJarInternal cached");
            return classes.get(key);
        }
        File cache = new File(App.getInstance().getFilesDir().getAbsolutePath() + "/csp/" + key + ".jar");
        File jarFile;
        if (!com.github.tvbox.osc.util.LocalConfigSources.isManaged(App.getInstance(), jar) &&
                !md5.isEmpty() && cache.exists() && MD5.getFileMd5(cache).equalsIgnoreCase(md5)) {
            jarFile = FileUtils.contentNamed(cache, cache.getParentFile());
        } else {
            jarFile = FileUtils.contentNamed(FileUtils.refreshSpiderFile(cache, jar), cache.getParentFile());
        }
        if (jarFile != null && jarFile.exists() && loadClassLoader(jarFile.getAbsolutePath(), key)) {
            return classes.get(key);
        }
        return null;
    }

    public synchronized Spider getSpider(String key, String api, String ext, String jar) {
        com.github.tvbox.osc.security.ExecutionGuard.require("quickjs");
        com.whl.quickjs.android.QuickJSLoader.init();
        recentKey = key;
        // 直读原文件：文件改了就失效缓存重新加载；api/ext 变了也要重新 init，
        // 加载失败的 spider 不复用（否则一次 403 就一直 home 返回空）
        String fingerprint = api + "|" + ext + "|" + fileFingerprint(api);
        if (spiders.containsKey(key)){
            Spider cached = spiders.get(key);
            boolean loaded = !(cached instanceof JsSpider) || ((JsSpider) cached).isLoaded();
            if (loaded && fingerprint.equals(spiderFingerprints.get(key))) {
                Log.i("JSLoader", "echo-getSpider cached "+key);
                return cached;
            }
            Spider old = spiders.remove(key);
            if (old != null) old.destroy();
        }
        Class<?> classLoader = null;
        if (!jar.isEmpty()) {
            String[] urls = jar.split(";md5;");
            String jarUrl = urls[0];
            String jarKey = MD5.string2MD5(jarUrl);
            String jarMd5 = urls.length > 1 ? urls[1].trim() : "";
            classLoader = loadJarInternal(jarUrl, jarMd5, jarKey);
        }
        try {
            Log.i("JSLoader", "echo-getSpider load");
            Spider sp = new JsSpider(key, api, classLoader);
            sp.siteKey = key;
            sp.init(App.getInstance(), ext);
            spiders.put(key, sp);
            spiderFingerprints.put(key, fingerprint);
            return sp;
        } catch (Throwable th) {
            LOG.i("echo-getSpider-error "+th.getMessage());
        }
        return new SpiderNull();
    }

    private String fileFingerprint(String api) {
        if (api == null || !api.startsWith("file://")) return "";
        try {
            String path = java.net.URLDecoder.decode(api.substring("file://".length()), "UTF-8");
            File file = new File(path);
            return file.exists() ? file.lastModified() + ":" + file.length() : "missing";
        } catch (Exception e) {
            return "";
        }
    }

    public Object[] proxyInvoke(Map<String, String> params) {
        try {
            Spider proxyFun = spiders.get(recentKey);
            if (proxyFun != null) {
                return proxyFun.proxyLocal(params);
            }
        } catch (Throwable th) {
        }
        return null;
    }
}
