package com.github.tvbox.osc.mobile.ui.settings

/**
 * 设置搜索索引（SYMPL 本地版）：只收 SYMPL 现有设置项。
 * 上游 catalog 含 TMDB 配置、AI 字幕、插件市场、自定义站源、导航高级玻璃等
 * 已被 SYMPL 减法删掉的项，整份不能搬——搜出来会跳空。
 * anchor 须与子页 SettingsRow / SettingsGroupTitle 的标题原文一致，定位靠它。
 */
internal data class SettingsSearchLink(
    val title: String,
    val keywords: String = "",
    val anchor: String? = title,
)

private fun links(vararg titles: String) = titles.map(::SettingsSearchLink)

private fun at(title: String, anchor: String, keywords: String = "") =
    SettingsSearchLink(title, keywords, anchor)

/** 键为设置首页入口标题，值为该子页内的可搜条目 */
internal val settingsSearchLinks: Map<String, List<SettingsSearchLink>> = mapOf(
    "接口配置" to listOf(
        at("新增接口", "接口配置", "添加接口 在线接口 本地包 压缩包 扫描文件夹 单文件导入"),
        at("Node.js 缓存设置", "接口配置", "Node 缓存 清空缓存"),
    ),
    "直播配置" to listOf(
        at("添加直播源", "直播配置", "直播源 M3U TXT 订阅"),
        at("节目单 EPG", "直播配置", "直播预告 电视节目单"),
        at("台标", "直播配置", "频道图标 logo"),
        at("直播请求 UA", "直播配置", "User-Agent"),
    ),
    "解析配置" to listOf(
        at("添加解析", "解析配置", "壳子解析 解析接口 ext click"),
        at("解析调用优先级", "解析配置", "壳子优先 接口优先 只用壳子"),
    ),
    "短剧源归类" to links("短剧", "自动归类", "手动归类"),
    "播放设置" to listOf(
        SettingsSearchLink("Exo 渲染方式", "SurfaceView TextureView"),
        SettingsSearchLink("点播默认内核", "播放器 IJK EXO Media3 MPV 内核"),
        SettingsSearchLink("IJK 解码方式", "硬解 软解"),
        SettingsSearchLink("EXO 视频解码", "硬解 软解"),
        SettingsSearchLink("Dolby Vision 输出", "杜比视界 HDR"),
        SettingsSearchLink("FFmpeg 音频解码优先", "AC3 EAC3 DTS 音轨没声音"),
        SettingsSearchLink("缓冲策略", "缓冲 预加载"),
        SettingsSearchLink("默认画面比例", "缩放 拉伸 裁剪"),
        SettingsSearchLink("自动画中画", "PIP 悬浮小窗"),
        SettingsSearchLink("小窗控制按钮"),
        SettingsSearchLink("小窗隐藏弹幕"),
        SettingsSearchLink("后台播放", "锁屏 退到后台 通知栏"),
        SettingsSearchLink("与其他应用互斥", "来电暂停"),
        SettingsSearchLink("耳机断开时暂停", "蓝牙断开"),
        SettingsSearchLink("自动播放", "进详情直接开播"),
        SettingsSearchLink("显示播放背景", "封面垫底"),
        SettingsSearchLink("播放失败自动换源", "自动换源 换线路 续播 播放失败"),
        SettingsSearchLink("自动换源等待时间", "换源等待 起播缓冲 仅报错时换源"),
        SettingsSearchLink("站源健康排序", "健康分 成功率 延迟 搜索排序"),
        at("清除站源健康数据", "站源健康排序", "清除健康数据 重置健康分"),
        SettingsSearchLink("自动播放下一集"),
        SettingsSearchLink("下一集预加载"),
        SettingsSearchLink("下一集预缓存"),
        SettingsSearchLink("预缓存网络"),
        SettingsSearchLink("预缓存量"),
        SettingsSearchLink("无缝衔播"),
        SettingsSearchLink("记忆播放进度", "续播"),
        SettingsSearchLink("记忆播放倍速"),
        SettingsSearchLink("起播自动全屏"),
        SettingsSearchLink("默认全屏方向", "横屏 竖屏"),
        SettingsSearchLink("移动网络提醒", "流量提醒"),
        SettingsSearchLink("弹幕提示"),
        SettingsSearchLink("逐帧弹幕引擎", "弹幕引擎 高刷"),
        SettingsSearchLink("集号匹配规则", "集名 正则 弹幕匹配 自定义规则 预制规则 自动兜底"),
        SettingsSearchLink("双击画面", "双击暂停 快进"),
        SettingsSearchLink("快进快退步长", "快进秒数 快退秒数"),
        SettingsSearchLink("长按倍速", "长按加速 播放速度"),
        SettingsSearchLink("左右滑动调节进度", "滑动手势"),
        SettingsSearchLink("上下滑动调节亮度和音量", "滑动手势 亮度 音量"),
    ),
    "弹幕外观" to listOf(
        SettingsSearchLink("弹幕开关"),
        SettingsSearchLink("随机", "随机颜色"),
        SettingsSearchLink("渐变彩色", "彩色弹幕"),
        SettingsSearchLink("弹幕速度"),
        SettingsSearchLink("弹幕大小", "字号"),
        SettingsSearchLink("弹幕行数"),
        SettingsSearchLink("弹幕透明度"),
        SettingsSearchLink("弹幕描边"),
        SettingsSearchLink("内置弹幕", "自动匹配"),
        SettingsSearchLink("自定义弹幕"),
        SettingsSearchLink("自定义弹幕 API", "弹幕接口 弹幕地址"),
    ),
    "主题与外观" to listOf(
        at("外观模式", "外观模式", "深色模式 暗黑模式 夜间模式 浅色模式 跟随系统"),
        SettingsSearchLink("深色底色"),
        at("强调色", "强调色", "主题颜色"),
        SettingsSearchLink("自定义强调色"),
        SettingsSearchLink("最近自定义"),
        SettingsSearchLink("字体大小", "字号 全局字号 缩放"),
        SettingsSearchLink("卡片圆角"),
        SettingsSearchLink("界面风格", "经典 现代"),
        at("主题预设", "主题预设", "霓虹影院 熔金剧场 青柠汽水 深海电光 樱桃可乐 落日橙子"),
        at("恢复默认外观", "恢复默认", "恢复默认"),
    ),
    "底部导航栏" to listOf(
        SettingsSearchLink("快速套用", "导航样式 经典磨砂 液态玻璃 简洁通栏 紧凑悬浮"),
        SettingsSearchLink("首页推送入口", "推送"),
        SettingsSearchLink("顶部按钮"),
        SettingsSearchLink("边缘悬浮"),
        SettingsSearchLink("重置悬浮位置"),
        SettingsSearchLink("导航项目", "添加历史 收藏 排序 隐藏 拖动 启动页面"),
        SettingsSearchLink("显示文字", "图标 文字"),
        SettingsSearchLink("图标大小"),
    ),
    "壁纸背景" to listOf(
        SettingsSearchLink("启用壁纸背景"),
        at("壁纸来源", "壁纸来源", "本地图片 网络图片 渐变色"),
        SettingsSearchLink("本地文件", "本地图片 选择图片"),
        SettingsSearchLink("图片地址", "网络图片"),
        SettingsSearchLink("壁纸不透明度"),
        SettingsSearchLink("模糊程度", "模糊"),
    ),
    "备份与同步" to listOf(
        SettingsSearchLink("备份到本机文件", "导出备份"),
        SettingsSearchLink("从本机文件恢复", "导入备份"),
        SettingsSearchLink("WebDAV 备份与同步", "WebDAV 坚果云 同步"),
    ),
)

/** 设置首页入口：分组、标题、关键词、打开动作。子页条目从 [settingsSearchLinks] 展开。 */
internal fun buildSettingsSearchEntries(
    extensionEntries: List<com.github.tvbox.osc.mobile.extension.SettingsEntry>,
    jump: (anchor: String?, open: () -> Unit) -> Unit,
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit,
    onParseConfig: () -> Unit,
    onShortDramaSources: () -> Unit,
    onPlaybackSetting: () -> Unit,
    onDanmakuStyleSetting: () -> Unit,
    onThemeSetting: () -> Unit,
    onNavigationSetting: () -> Unit,
    onWallpaperSetting: () -> Unit,
    onBackupSync: () -> Unit,
    onExtensionEntry: (com.github.tvbox.osc.mobile.extension.SettingsEntry) -> Unit,
    onCheckUpdate: () -> Unit,
    onUpdateRoute: () -> Unit,
    onChangelog: () -> Unit,
    onDisclaimer: () -> Unit,
    onAbout: () -> Unit,
    onClearCache: () -> Unit,
): List<SettingsSearchResult> {
    data class Entry(val group: String, val title: String, val keywords: String, val open: () -> Unit)
    val entries = listOf(
        Entry("内容源", "接口配置", "接口 在线接口 本地包 扫描文件夹 单文件导入 压缩包", onEditApi),
        Entry("内容源", "直播配置", "直播源 EPG 台标", onLiveConfig),
        Entry("内容源", "解析配置", "解析 壳子解析", onParseConfig),
        Entry("内容源", "短剧源归类", "短剧 归类", onShortDramaSources),
        Entry("播放", "播放设置", "内核 解码 画中画 后台播放 手势", onPlaybackSetting),
        Entry("播放", "弹幕外观", "弹幕 样式 来源", onDanmakuStyleSetting),
        Entry("个性化", "主题与外观", "主题 外观 深色 浅色 强调色 字体", onThemeSetting),
        Entry("个性化", "底部导航栏", "导航 底栏 图标", onNavigationSetting),
        Entry("个性化", "壁纸背景", "壁纸 背景", onWallpaperSetting),
        Entry("服务与存储", "备份与同步", "备份 恢复 WebDAV", onBackupSync),
        Entry("服务与存储", "存储与缓存", "缓存 清理 清除缓存 存储空间", onClearCache),
        Entry("其他", "检查更新", "更新 版本 升级", onCheckUpdate),
        Entry("其他", "更新线路", "镜像 直连 更新源", onUpdateRoute),
        Entry("其他", "更新日志", "版本 日志", onChangelog),
        Entry("其他", "免责声明", "", onDisclaimer),
        Entry("其他", "关于 SYMPL", "关于 版本", onAbout),
    )
    val results = mutableListOf<SettingsSearchResult>()
    entries.forEach { entry ->
        results += SettingsSearchResult(
            title = entry.title,
            path = entry.group,
            keywords = entry.keywords,
        ) { jump(null, entry.open) }
        settingsSearchLinks[entry.title].orEmpty().forEach { link ->
            results += SettingsSearchResult(
                title = link.title,
                path = "${entry.group} › ${entry.title}",
                keywords = link.keywords,
            ) { jump(link.anchor, entry.open) }
        }
    }
    extensionEntries.forEach { entry ->
        results += SettingsSearchResult(
            title = entry.title,
            path = entry.group,
            icon = entry.icon,
            iconColor = entry.iconColor,
        ) { jump(null) { onExtensionEntry(entry) } }
    }
    return results
}
