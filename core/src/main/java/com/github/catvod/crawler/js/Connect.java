package com.github.catvod.crawler.js;

import android.util.Base64;

import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.OkGoHelper;
import com.google.common.net.HttpHeaders;
import com.lzy.okgo.OkGo;
import com.whl.quickjs.wrapper.JSArray;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.JSUtils;
import com.whl.quickjs.wrapper.QuickJSContext;

import java.util.List;
import java.util.Map;
import java.util.Random;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class Connect {
    static OkHttpClient client;
    
    public static Call to(String url, Req req) {
        return to(url, req, "js_okhttp_tag");
    }

    public static Call to(String url, Req req, String tag) {
        // SYMPL 1.9：redirect:0 接上 noRedirect client。此前字段解析了没人执行，
        // 要拿 302 Location 的源必空。
        client = req.isRedirect() ? OkGoHelper.getDefaultClient()
                : com.github.catvod.net.OkHttp.noRedirect();
        if (client == null) client = OkGoHelper.getDefaultClient();
        if (req.hasTimeout()) {
            int connect = req.getConnectTimeout();
            int read = req.getReadTimeout();
            // SYMPL 1.11：smtv home 会 Promise.all 并发十几个筛选请求，OkHttp 默认
            // per-host 5 个排队，callTimeout=max(connect,read) 会把排队时间也算进去，
            // 没轮到执行就超时、分类/筛选整片空。放宽 JS 客户端并发，callTimeout 给足
            // 连接+读取+排队余量。
            okhttp3.Dispatcher dispatcher = new okhttp3.Dispatcher();
            dispatcher.setMaxRequests(64);
            dispatcher.setMaxRequestsPerHost(32);
            client = client.newBuilder()
                    .dispatcher(dispatcher)
                    .connectTimeout(connect, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .readTimeout(read, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .writeTimeout(read, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .callTimeout((long) connect + read * 2L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .build();
        }
        return client.newCall(getRequest(url, req, Headers.of(req.getHeader()), tag));
    }

    /** 结果异常时记一笔，源失效和壳报错好区分 */
    public static void check(String url, Response res) {
        try {
            int code = res.code();
            if (code >= 400) {
                JsSpiderDiag.http(url, "HTTP " + code + " " + describe(res.request()));
                return;
            }
            if (res.body() != null && res.body().contentLength() == 0) {
                JsSpiderDiag.http(url, "响应为空 " + describe(res.request()));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String describe(Request request) {
        if (request == null) return "";
        StringBuilder sb = new StringBuilder(request.method()).append(" headers=");
        for (String name : request.headers().names()) sb.append(name).append(':').append(request.headers().get(name)).append(";");
        return sb.toString();
    }    

    public static JSObject success(QuickJSContext ctx, Req req, Response res) {
        try {
            byte[] bytes = res.body() == null ? new byte[0] : res.body().bytes();
            JsSpiderDiag.response(res.request() == null ? "" : res.request().url().toString(), res.code(), bytes);
            JSObject jsObject = ctx.createNewJSObject();
            JSObject jsHeader = ctx.createNewJSObject();
            setHeader(ctx, res, jsHeader);
            ctx.setProperty(jsObject, "code", res.code());
            ctx.setProperty(jsObject, "ok", res.isSuccessful());
            ctx.setProperty(jsObject, "url", res.request() == null ? "" : res.request().url().toString());
            ctx.setProperty(jsObject, "headers", jsHeader);
            if (req.getBuffer() == 0) ctx.setProperty(jsObject, "content", new String(bytes, req.getCharset()));
            if (req.getBuffer() == 1) {
                JSArray array = ctx.createNewJSArray();
                for (int i = 0; i < bytes.length; i++) array.set((int) bytes[i], i);
                ctx.setProperty(jsObject, "content", array);
            }
            if (req.getBuffer() == 2) ctx.setProperty(jsObject, "content", Base64.encodeToString(bytes, Base64.DEFAULT | Base64.NO_WRAP));
            if (req.getBuffer() == 3) {
                JsFile stream = JsFile.find(req.getStreamId());
                if (stream != null) stream.writeBytes(bytes);
            }
            return jsObject;
        } catch (Exception e) {
            return error(ctx);
        }
    }

    public static JSObject error(QuickJSContext ctx) {
        JSObject jsObject = ctx.createNewJSObject();
        JSObject jsHeader = ctx.createNewJSObject();
        ctx.setProperty(jsObject, "code", 500);
        ctx.setProperty(jsObject, "ok", false);
        ctx.setProperty(jsObject, "url", "");
        ctx.setProperty(jsObject, "headers", jsHeader);
        ctx.setProperty(jsObject, "content", "");
        return jsObject;
    }

    private static Request getRequest(String url, Req req, Headers headers, String tag) {
        if (req.getMethod().equalsIgnoreCase("post")) {
            return new Request.Builder().url(url).tag(tag).headers(headers).post(getPostBody(req, headers.get(HttpHeaders.CONTENT_TYPE))).build();
        } else if (req.getMethod().equalsIgnoreCase("header")) {
            return new Request.Builder().url(url).tag(tag).headers(headers).head().build();
        } else {
            return new Request.Builder().url(url).tag(tag).headers(headers).get().build();
        }
    }

    private static RequestBody getPostBody(Req req, String contentType) {
        if (req.getBodyBase64() != null) {
            MediaType type = MediaType.get(contentType == null ? "application/octet-stream" : contentType);
            return RequestBody.create(type, Base64.decode(req.getBodyBase64(), Base64.DEFAULT));
        }
        if (req.getData() != null && req.getPostType().equals("json")) return getJsonBody(req);
        if (req.getData() != null && req.getPostType().equals("form")) return getFormBody(req);
        if (req.getData() != null && req.getPostType().equals("form-data")) return getFormDataBody(req);
        if (req.getBody() != null && contentType != null) return RequestBody.create(MediaType.get(contentType), req.getBody());
        return RequestBody.create(null, "");
    }

    private static RequestBody getJsonBody(Req req) {
        return RequestBody.create(MediaType.get("application/json"), req.getData().toString());
    }

    private static RequestBody getFormBody(Req req) {
        FormBody.Builder formBody = new FormBody.Builder();
        Map<String, String> params = Json.toMap(req.getData());
        for (String key : params.keySet()) formBody.add(key, params.get(key));
        return formBody.build();
    }

    private static RequestBody getFormDataBody(Req req) {
        String boundary = "--dio-boundary-" + new Random().nextInt(42949) + "" + new Random().nextInt(67296);
        MultipartBody.Builder builder = new MultipartBody.Builder(boundary).setType(MultipartBody.FORM);
        Map<String, String> params = Json.toMap(req.getData());
        for (String key : params.keySet()) builder.addFormDataPart(key, params.get(key));
        return builder.build();
    }

    private static void setHeader(QuickJSContext ctx, Response res, JSObject object) {
        for (Map.Entry<String, List<String>> entry : res.headers().toMultimap().entrySet()) {
            if (entry.getValue().size() == 1) ctx.setProperty(object, entry.getKey(), entry.getValue().get(0));
            if (entry.getValue().size() >= 2) ctx.setProperty(object, entry.getKey(), new JSUtils<String>().toArray(ctx, entry.getValue()));
        }
    }
    public static void cancelByTag(Object tag) {
        try {
            if (client != null) {
                for (Call call : client.dispatcher().queuedCalls()) {
                    if (tag.equals(call.request().tag())) {
                        call.cancel();
                    }
                }
                for (Call call : client.dispatcher().runningCalls()) {
                    if (tag.equals(call.request().tag())) {
                        call.cancel();
                    }
                }
            }
            OkGo.getInstance().cancelTag(tag);
            cancelDefaultClient(tag);
            // redirect:0 的请求跑在 noRedirect client 上，它的 dispatcher 也要掐
            OkHttpClient noRedirect = OkGoHelper.getNoRedirectClient();
            if (noRedirect != null && noRedirect != client) {
                for (Call call : noRedirect.dispatcher().queuedCalls()) {
                    if (tag.equals(call.request().tag())) call.cancel();
                }
                for (Call call : noRedirect.dispatcher().runningCalls()) {
                    if (tag.equals(call.request().tag())) call.cancel();
                }
            }
        } catch (Exception e) {
        }
    }

    private static void cancelDefaultClient(Object tag) {
        OkHttpClient defaultClient = OkGoHelper.getDefaultClient();
        if (defaultClient == null || tag == null) return;
        for (Call call : defaultClient.dispatcher().queuedCalls()) {
            if (tag.equals(call.request().tag())) {
                call.cancel();
            }
        }
        for (Call call : defaultClient.dispatcher().runningCalls()) {
            if (tag.equals(call.request().tag())) {
                call.cancel();
            }
        }
    }
}
