package com.github.tvbox.osc.mobile.ui.settings

import com.orhanobut.hawk.Hawk

/** 免责声明条款：首启同意页与设置页弹窗共用一份文案 */
object Disclaimer {

    /** 条款版本，改文案后递增会让老用户重新确认 */
    const val VERSION = 1

    const val TITLE = "免责声明"

    const val LEAD = "SYMPL 仅为本地播放客户端，不提供任何音视频内容。"

    val clauses: List<Pair<String, String>> = listOf(
        "不提供内容" to "本应用是播放器与数据解析工具，不制作、不托管、不索引、不推荐、不分发任何音视频内容；安装包内不包含影视资源、内容源地址或破解组件。",
        "内容来源" to "播放内容全部来自用户自行添加的第三方接口。接口由第三方独立运营，本应用作者与其不存在隶属、合作或代理关系，不对其内容与合法性作任何保证。",
        "使用责任" to "用户应确保所配置的接口与所观看的内容符合所在地法律法规，并自行承担由此产生的全部责任。请勿用于观看、下载或传播未经授权的作品。",
        "不规避技术措施" to "本应用不包含破解、去除 DRM、绕过付费墙或规避版权保护措施的功能。",
        "担保与责任限制" to "软件按现状提供，不作任何明示或默示担保。因使用或无法使用本软件造成的任何直接或间接损失，作者与贡献者不承担责任。",
        "权利人通知" to "如权利人认为本应用侵犯其合法权益，请通过项目仓库的 Issue 说明具体内容与权利依据，核实后我们会及时处理。",
    )

    const val FOOTER = "继续使用即表示你已阅读、理解并接受上述条款。"

    private const val KEY_VERSION = "disclaimerAcceptedVersion"

    fun isAccepted(): Boolean = Hawk.get(KEY_VERSION, 0) >= VERSION

    fun accept() = Hawk.put(KEY_VERSION, VERSION)
}
