package com.github.tvbox.osc.util;

import java.io.IOException;
import java.net.URLDecoder;

import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * URL userinfo（https://user:pass@host/path，如坚果云 WebDAV 链接）转 Basic 认证头。
 * OkHttp 解析 userinfo 后不会自动发送 Authorization，坚果云会回 401；
 * 配置、jar、js/py 源文件、ext、直播订阅等所有走默认客户端的拉取统一在此处理。
 */
public final class UrlAuth {

    private UrlAuth() {
    }

    public static final Interceptor INTERCEPTOR = new Interceptor() {
        @Override
        public Response intercept(Chain chain) throws IOException {
            Request request = chain.request();
            HttpUrl url = request.url();
            String user = url.username();
            if (!user.isEmpty() && request.header("Authorization") == null) {
                String pass = url.password();
                try { user = URLDecoder.decode(user, "UTF-8"); } catch (Exception ignored) {}
                try { pass = URLDecoder.decode(pass, "UTF-8"); } catch (Exception ignored) {}
                request = request.newBuilder()
                        .header("Authorization", Credentials.basic(user, pass))
                        .build();
            }
            return chain.proceed(request);
        }
    };

    /** 错误/日志展示用：隐藏 URL 里的账号密码。 */
    public static String mask(String url) {
        if (url == null) return "";
        return url.replaceAll("(?i)(https?://)[^/@\\s]+@", "$1***@");
    }
}
