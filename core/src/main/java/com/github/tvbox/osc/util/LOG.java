package com.github.tvbox.osc.util;

import android.util.Log;

/**
 * @author pj567
 * @date :2020/12/18
 * @description:
 */
public class LOG {
    private static String TAG = "Koreplay-runtime";
    private static final int MAX_LOG_LENGTH = 3000;

    public static void e(String msg) {
        Log.e(TAG, "" + msg);
        DiagnosticLogger.appendRuntime("E", String.valueOf(msg));
    }

    public static void i(String msg) {
        Log.i(TAG, "" + msg);
        DiagnosticLogger.appendRuntime("I", String.valueOf(msg));
    }

    public static void longI(String prefix, String msg) {
        longLog(Log.INFO, prefix, msg);
    }

    public static void longE(String prefix, String msg) {
        longLog(Log.ERROR, prefix, msg);
    }

    /**
     * 输出可通过 logcat 统一检索的调试链路。长内容会自动分段，适合接口原文。
     */
    public static void trace(String flow, String sourceKey, String sourceName, String phase, String detail) {
        StringBuilder prefix = new StringBuilder("Koreplay-debug/");
        if (flow != null) prefix.append(flow);
        prefix.append(" [");
        if (sourceName != null) prefix.append(sourceName);
        prefix.append("|");
        if (sourceKey != null) prefix.append(sourceKey);
        prefix.append("] ");
        if (phase != null) prefix.append(phase).append(" ");
        String body = detail == null ? "null" : (detail.length() > 2000 ? detail.substring(0, 2000) + "...[截断 " + detail.length() + "]" : detail);
        longI(prefix.toString(), body);
        // 开启「记录详细运行日志」时，同一条调试链路也落一份到本机文件，方便普通用户排查爬虫源问题
        DiagnosticLogger.appendRuntime(flow, prefix + body);
    }

    private static void longLog(int priority, String prefix, String msg) {
        String text = msg == null ? "null" : msg;
        String title = prefix == null ? "" : prefix;
        int length = text.length();
        if (length <= MAX_LOG_LENGTH) {
            Log.println(priority, TAG, title + text);
            return;
        }
        int count = (length + MAX_LOG_LENGTH - 1) / MAX_LOG_LENGTH;
        for (int i = 0; i < count; i++) {
            int start = i * MAX_LOG_LENGTH;
            int end = Math.min(start + MAX_LOG_LENGTH, length);
            Log.println(priority, TAG, title + "[" + (i + 1) + "/" + count + "] " + text.substring(start, end));
        }
    }
}
