package com.github.tvbox.osc.mobile.security

import android.content.Context
import com.github.tvbox.osc.mobile.bootstrap.StartupFailure
import com.github.tvbox.osc.mobile.BuildConfig

/**
 * 全内置个人版：插件验包/密封/能力校验已全部拆除，界面/播放器/运行时均为本体功能。
 * 本类只保留启动失败记录，供 MainActivity 的诊断报告页使用。
 */
object ReleaseIntegrity {
    @Volatile internal var startupFailure: StartupFailure? = null
        private set
    val failure: String? get() = startupFailure?.message

    fun initialize(application: Context): Boolean = true

    fun releaseVersion(): String = BuildConfig.VERSION_NAME

    internal fun recordFailure(stage: String, message: String, error: Throwable) {
        android.util.Log.e("ReleaseIntegrity", stage, error)
        startupFailure = StartupFailure(stage, message, error)
    }
}
