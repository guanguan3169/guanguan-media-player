package com.github.tvbox.osc.mobile.bootstrap

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.tvbox.osc.mobile.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 启动崩溃显形：未捕获异常落盘，下次启动 MainActivity 显示可复制的崩溃页，打破闪退循环。 */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "startup-crash.log")

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                file(context).writeText(buildString {
                    appendLine("Koreplay 启动崩溃")
                    appendLine("时间 " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()))
                    appendLine("应用 " + BuildConfig.APPLICATION_ID + " " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                    appendLine("设备 " + Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                    appendLine("进程64位 " + Process.is64Bit() + " 线程 " + thread.name)
                    appendLine()
                    append(error.stackTraceToString())
                })
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun previous(context: Context): String? = runCatching {
        file(context).takeIf { it.isFile && it.length() > 0 }?.readText()
    }.getOrNull()

    fun clear(context: Context) { runCatching { file(context).delete() } }
}
