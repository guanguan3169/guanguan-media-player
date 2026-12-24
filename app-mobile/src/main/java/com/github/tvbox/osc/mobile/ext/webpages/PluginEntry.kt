package com.github.tvbox.osc.mobile.ext.webpages

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab

/** 个人版自写网页扩展：底栏「网页」tab，替代无法内置的官方密封插件包。 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "webpages.browser",
                label = "网页",
                icon = Icons.Outlined.Language,
                activeIcon = Icons.Outlined.Language,
                order = 50,
            ) { bottomPadding ->
                WebPagesScreen(bottomPadding = bottomPadding)
            },
        )
    }
}
