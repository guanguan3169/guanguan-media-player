package com.github.tvbox.osc.mobile.ui.settings

/**
 * 旧「壳子弹幕（作者非公开版）」地址已停用（personal.34 弹幕设置简化）：
 * 不再展示、不再使用，旧数据留在 Hawk 里不读。保留空壳让播放器搜索面板的旧分支自然关闭。
 */
object DanmakuServiceConfig {
    var danmakuShellBase: String
        get() = ""
        set(@Suppress("UNUSED_PARAMETER") value) {}

    val danmakuShellAvailable: Boolean get() = false
}
