package com.github.tvbox.osc.util;

import android.net.Uri;
import android.os.Environment;
import android.text.TextUtils;
import android.util.Base64;

import com.github.catvod.net.OkHttp;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.server.ControlManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.lzy.okgo.OkGo;
import com.orhanobut.hawk.Hawk;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FileUtils {

    public static boolean writeSimple(byte[] data, File dst) {
        try {
            if (dst.exists())
                dst.delete();
            BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(dst));
            bos.write(data);
            bos.close();
            return true;
        } catch (IOException e) {
            e.printStackTrace();
        }
        return false;
    }

    public static byte[] readSimple(File src) {
        try {
            BufferedInputStream bis = new BufferedInputStream(new FileInputStream(src));
            int len = bis.available();
            byte[] data = new byte[len];
            bis.read(data);
            bis.close();
            return data;
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    public static void copyFile(File source, File dest) throws IOException {
        InputStream is = null;
        OutputStream os = null;
        try {
            is = new FileInputStream(source);
            os = new FileOutputStream(dest);
            byte[] buffer = new byte[1024];
            int length;
            while ((length = is.read(buffer)) > 0) {
                os.write(buffer, 0, length);
            }
        } finally {
            is.close();
            os.close();
        }
    }

    public static void recursiveDelete(File file) {
        if (!file.exists())
            return;
        if (file.isDirectory()) {
            for (File f : file.listFiles()) {
                recursiveDelete(f);
            }
        }
        file.delete();
    }

    public static String readFileToString(String path, String charsetName) {
        // 定义返回结果
        String jsonString = "";

        BufferedReader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(new FileInputStream(new File(path)), charsetName));// 读取文件
            String thisLine = null;
            while ((thisLine = in.readLine()) != null) {
                jsonString += thisLine;
            }
            in.close();
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException el) {
                }
            }
        }
        // 返回拼接好的JSON String
        return jsonString;
    }

    public static String getRootPath() {
        return Environment.getExternalStorageDirectory().getAbsolutePath();
    }

    public static File getLocal(String path) {
        return new File(path.replace("file:/", getRootPath()));
    }

    public static File getCacheDir() {
        return App.getInstance().getCacheDir();
    }

    public static String getCachePath() {
        return getCacheDir().getAbsolutePath();
    }
    public static String getFilePath() {
        return App.getInstance().getFilesDir().getAbsolutePath();
    }

    public static void cleanDirectory(File dir) {
        if (!dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;
        for(File one : files) {
            try {
                deleteFile(one);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    public static boolean isWeekAgo(File file)
    {
        long oneWeekMillis = 3L * 24 * 60 * 60 * 1000;
        long timeDiff = System.currentTimeMillis() - file.lastModified();
        return timeDiff > oneWeekMillis;
    }

    /** 爬虫包按内容命名：换了内容就是另一个文件，不会命中旧的已编译产物 */
    public static File contentNamed(File source, File dir) {
        if (source == null || !source.exists() || source.length() <= 0) return source;
        String md5 = MD5.getFileMd5(source);
        if (TextUtils.isEmpty(md5)) return source;
        File target = new File(dir, md5 + ".jar");
        if (!target.exists() && !dir.exists()) dir.mkdirs();
        if (!target.exists() && !source.equals(target)) {
            try {
                copyFile(source, target);
            } catch (IOException e) {
                e.printStackTrace();
                return source;
            }
        }
        return target.exists() ? target : source;
    }

    /** 下载爬虫包：内容变了才替换，下载失败沿用旧文件 */
    public static File refreshSpiderFile(File file, String url) {
        boolean managedLocal = LocalConfigSources.isManaged(App.getInstance(), url);
        File temp = new File(file.getAbsolutePath() + ".new");
        okhttp3.Response response = null;
        InputStream is = null;
        OutputStream os = null;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (temp.exists()) temp.delete();
            response = OkGo.<File>get(url).execute();
            if (managedLocal && !response.isSuccessful()) throw new IOException("本地资源读取失败：HTTP " + response.code());
            // SYMPL 1.9：非本地包也要查状态码。此前一次 403 就把错误页写进
            // temp 并替换掉好 jar，且不可自愈；现在失败保旧 jar。
            if (!response.isSuccessful()) {
                LOG.i("echo-refreshSpiderFile HTTP " + response.code() + "，沿用旧文件 " + file.getName());
                return file;
            }
            if (response.body() == null) {
                if (managedLocal) throw new IOException("本地配置资源没有返回内容");
                return file;
            }
            is = response.body().byteStream();
            os = new FileOutputStream(temp);
            byte[] buffer = new byte[16384];
            int length;
            while ((length = is.read(buffer)) != -1) {
                os.write(buffer, 0, length);
            }
            os.flush();
        } catch (Throwable e) {
            if (managedLocal) {
                temp.delete();
                throw new IllegalStateException("无法读取本地配置资源，请检查原文件和授权", e);
            }
            e.printStackTrace();
        } finally {
            closeQuietly(is);
            closeQuietly(os);
            closeQuietly(response);
        }
        if (!temp.exists() || temp.length() <= 0) {
            temp.delete();
            if (managedLocal) throw new IllegalStateException("本地配置资源为空，未使用旧缓存");
            return file;
        }
        if (file.exists() && MD5.getFileMd5(temp).equalsIgnoreCase(MD5.getFileMd5(file))) {
            temp.delete();
            return file;
        }
        if (managedLocal) {
            // Same-directory rename publishes the complete resource without first deleting the old cache.
            if (!temp.renameTo(file)) {
                temp.delete();
                throw new IllegalStateException("本地配置资源更新失败，已保留旧文件");
            }
            return file;
        }
        file.setWritable(true);
        file.delete();
        if (!temp.renameTo(file)) {
            try {
                copyFile(temp, file);
            } catch (IOException e) {
                e.printStackTrace();
            }
            temp.delete();
        }
        return file;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        try {
            if (closeable != null) closeable.close();
        } catch (Exception ignored) {
        }
    }

    public static void deleteFile(File file) {
        if (!file.exists()) return;
        if (file.isFile()) {
            // 爬虫包加载时会被设成只读，不改回来删不掉
            file.setWritable(true);
            file.delete();
            return;
        }
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files == null || files.length == 0) {
                if (file.canWrite()) file.delete();
                return;
            }
            for(File one : files) {
                deleteFile(one);
            }
        }
        return;
    }

    public static void cleanPlayerCache() {
        String ijkCachePath = getCachePath() + "/ijkcaches/";
        String thunderCachePath = getCachePath() + "/thunder/";
        File ijkCacheDir = new File(ijkCachePath);
        File thunderCacheDir = new File(thunderCachePath);
        try {
            if (ijkCacheDir.exists()) cleanDirectory(ijkCacheDir);
        } catch (Exception e) {
            e.printStackTrace();
        }
        try {
            if (thunderCacheDir.exists()) cleanDirectory(thunderCacheDir);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void clearSpiderCacheFiles() {
        cleanDirectory(new File(getFilePath() + "/csp/"));
        cleanDirectory(new File(getCachePath() + "/jar/"));
        cleanDirectory(new File(getCachePath() + "/py/"));
        cleanDirectory(new File(getCachePath() + "/catvod_jsapi/"));
        clearJsModuleCache();
    }

    private static void clearJsModuleCache() {
        File externalCacheDir = new File(getExternalCachePath());
        File[] files = externalCacheDir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file != null && file.getName().startsWith("qjscache_")) {
                deleteFile(file);
            }
        }
    }

    public static String read(String path) {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(getLocal(path))));
            StringBuilder sb = new StringBuilder();
            String text;
            while ((text = br.readLine()) != null) sb.append(text).append("\n");
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String getFileName(String filePath){
        if(TextUtils.isEmpty(filePath)) return "";
        String fileName = filePath;
        int p = fileName.lastIndexOf(File.separatorChar);
        if(p != -1){
            fileName = fileName.substring(p + 1);
        }
        return fileName;
    }

    public static String getFileNameWithoutExt(String filePath){
        if(TextUtils.isEmpty(filePath)) return "";
        String fileName = filePath;
        int p = fileName.lastIndexOf(File.separatorChar);
        if(p != -1){
            fileName = fileName.substring(p + 1);
        }
        p = fileName.indexOf('.');
        if(p != -1){
            fileName = fileName.substring(0, p);
        }
        return fileName;
    }


    public static boolean hasExtension(String path) {
        int lastDotIndex = path.lastIndexOf(".");
        int lastSlashIndex = Math.max(path.lastIndexOf("/"), path.lastIndexOf("\\"));
        // 如果路径中有点号，并且点号在最后一个斜杠之后，认为有后缀
        return lastDotIndex > lastSlashIndex && lastDotIndex < path.length() - 1;
    }

    public static void saveCache(File cache,String json){
        try {
            File cacheDir = cache.getParentFile();
            if (!cacheDir.exists())
                cacheDir.mkdirs();
            if (cache.exists())
                cache.delete();
            FileOutputStream fos = new FileOutputStream(cache);
            fos.write(json.getBytes("UTF-8"));
            fos.flush();
            fos.close();
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }





    //JS  工具方法
    private static final Pattern URL_JOIN = Pattern.compile("^http.*\\.(js|txt|json)", Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);

    /** 错误页（403 HTML 等）不是脚本，不能缓存也不能当脚本用 */
    private static boolean isInvalidScript(String content) {
        if (TextUtils.isEmpty(content)) return true;
        String trim = content.trim();
        if (trim.startsWith("\uFEFF")) trim = trim.substring(1).trim();
        String lower = trim.toLowerCase();
        return lower.startsWith("<")
                || lower.startsWith("{\"code\":404")
                || lower.startsWith("404")
                || lower.startsWith("not found");
    }
    public static String loadModule(String name) {
        // Keep managed failures outside the legacy catch: an HTTP error page is never script source.
        if (LocalConfigSources.isManaged(App.getInstance(), name)) return loadManagedModule(name);
        String rel = null;
        try {
            // SYMPL 1.11：smtv 等模板源 import assets://js/lib/cat.js（Crypto），
            // 同类模板还会裸 import crypto-js/cheerio 等内置库。相对路径被解析成
            // 站点同目录地址后服务端多半 404，必须先认内置库名再走网络。
            String[] builtinLibs = {"gbk.js", "模板.js", "cat.js", "crypto-js.js",
                    "cheerio.min.js", "similarity.js", "utils.js", "net.js", "polyfill.js"};
            for (String lib : builtinLibs) {
                if (name.contains(lib)) { name = lib; break; }
            }
            LOG.i("echo-loadModule "+name);
            Matcher m = URL_JOIN.matcher(name);
            if (m.find()) {
                if (!Hawk.get(HawkConfig.DEBUG_OPEN, false)) {
                    String cache = getCache(MD5.encode(name));
                    // 403 等错误页曾被当脚本缓存 7 天，缓存无效时重新拉
                    if (StringUtils.isEmpty(cache) || isInvalidScript(cache)) {
                        String netStr = get(name);
                        if (!TextUtils.isEmpty(netStr) && !isInvalidScript(netStr)) {
                            setCache(604800, MD5.encode(name), netStr);
                        }
                        rel= netStr;
                    } else {
                        rel= cache;
                    }
                } else {
                    rel= get(name);
                }
            } else if (name.startsWith("assets://")) {
                rel= getAsOpen(name.substring(9));
            } else if (isAsFile(name, "js/lib")) {
                rel=getAsOpen("js/lib/" + name);
            } else if (name.startsWith("file://")) {
                rel=get(ControlManager.get()
                        .getAddress(true) + "file/" + name.replace("file:///", "")
                        .replace("file://", ""));
            } else if (name.startsWith("clan://localhost/")) {
                rel=get(ControlManager.get()
                        .getAddress(true) + "file/" + name.replace("clan://localhost/", ""));
            } else if (name.startsWith("clan://")) {
                String substring = name.substring(7);
                int indexOf = substring.indexOf(47);
                rel=get("http://" + substring.substring(0, indexOf) + "/file/" + substring.substring(indexOf + 1));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return rel;
    }

    private static String loadManagedModule(String name) {
        try {
            Uri uri = Uri.parse(name);
            String scheme = uri.getScheme();
            String url = name;
            if ("clan".equals(scheme) && "localhost".equals(uri.getHost())) {
                String path = uri.getEncodedPath();
                if (path == null) throw new IOException("本地配置资源路径无效");
                url = ControlManager.get().getAddress(true) + "file/" + path.replaceFirst("^/+", "");
                if (uri.getEncodedQuery() != null) url += "?" + uri.getEncodedQuery();
            } else if ("file".equals(scheme)) {
                String path = uri.getPath();
                if (path == null) throw new IOException("本地配置资源路径无效");
                File storage = Environment.getExternalStorageDirectory().getCanonicalFile();
                File resource = new File(path).getCanonicalFile();
                if (!resource.toPath().startsWith(storage.toPath())) throw new IOException("本地配置资源不在主存储卷内");
                String relative = storage.toPath().relativize(resource.toPath()).toString().replace(File.separatorChar, '/');
                url = ControlManager.get().getAddress(true) + "file/" + Uri.encode(relative, "/");
            } else if (!"http".equals(scheme) && !"https".equals(scheme)) {
                throw new IOException("本地配置资源地址无效");
            }
            try (okhttp3.Response response = OkHttp.newCall(url).execute()) {
                if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                if (response.body() == null) throw new IOException("本地配置资源没有返回内容");
                String content = response.body().string();
                if (content.isEmpty()) throw new IOException("本地配置资源为空");
                return content;
            }
        } catch (Exception error) {
            throw new IllegalStateException("本地配置资源读取失败，请检查原文件和授权", error);
        }
    }


    private static final Map<String, Set<String>> cachedDirFiles = new HashMap<>();
    public static boolean isAsFile(String name,String dir) {
        // 1. 先从缓存里取目录列表
        Set<String> files = cachedDirFiles.get(dir);
        if (files == null) {
            LOG.i("echo-读取AssetsList");
            try {
                String[] list = App.getInstance().getAssets().list(dir);
                files = new HashSet<>(Arrays.asList(list));
            } catch (IOException e) {
                files = Collections.emptySet();
            }
            cachedDirFiles.put(dir, files);
        }
        // 2. 内存查找
        return files.contains(name.trim());
    }

    public static String getAsOpen(String name) {
        // SYMPL 1.11：cat.js 约 486KB，available()+单次 read 不保证读满，
        // 截断的脚本编译失败会让 import {Crypto} 的模板源整站加载为空。
        try (InputStream is = App.getInstance().getAssets().open(name);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = is.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        } catch (Exception e) {
            e.printStackTrace();
        }
        return "";
    }

    public static String getCache(String name) {
        try {
            String code = "";
            File file = open(name);
            if (file.exists()) {
                code = new String(readSimple(file));
            }
            if (TextUtils.isEmpty(code)) {
                return "";
            }
            JsonObject asJsonObject = (new Gson().fromJson(code, JsonObject.class)).getAsJsonObject();
            if (((long) asJsonObject.get("expires").getAsInt()) <= System.currentTimeMillis() / 1000) {
                recursiveDelete(open(name));
            }
            return asJsonObject.get("data").getAsString();
        } catch (Exception e4) {
            return "";
        }
    }

    public static void setCache(int time, String name, String data) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("expires", (int) (time + (System.currentTimeMillis() / 1000)));
            jSONObject.put("data", data);
            writeSimple(jSONObject.toString().getBytes(), open(name));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void setCacheByte(String name, byte[] data) {
        try {
            writeSimple(byteMerger("//DRPY".getBytes(), Base64.encode(data, Base64.URL_SAFE)), open("B_" + name));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static byte[] byteMerger(byte[] bt1, byte[] bt2){
        byte[] bt3 = new byte[bt1.length+bt2.length];
        System.arraycopy(bt1, 0, bt3, 0, bt1.length);
        System.arraycopy(bt2, 0, bt3, bt1.length, bt2.length);
        return bt3;
    }

    public static String get(String str) {
        return get(str, null);
    }

    public static String get(String str, Map<String, String> headerMap) {
        if (headerMap == null) {
            headerMap=new HashMap<>();
            headerMap.put("User-Agent", UA.random());
        }
        return OkHttp.string(str, headerMap);
    }

    public static File open(String str) {
        return new File(getExternalCachePath() + "/qjscache_" + str + ".js");
    }
    public static String getExternalCachePath() {
        File externalCacheDir = App.getInstance().getExternalCacheDir();
        if (externalCacheDir == null){
            return getCachePath();
        }
        return externalCacheDir.getAbsolutePath();
    }
}
