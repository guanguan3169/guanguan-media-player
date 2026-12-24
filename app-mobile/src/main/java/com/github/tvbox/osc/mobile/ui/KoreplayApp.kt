package com.github.tvbox.osc.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.settings.Disclaimer
import com.github.tvbox.osc.mobile.ui.settings.DisclaimerGate
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconApplier
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.isDark

/** 主题外壳：沉浸页声明栈顶优先，无声明跟随深浅模式 */
@Composable
fun KoreplayApp(onDecline: () -> Unit = {}) {
    val config by ThemeState.config.collectAsStateWithLifecycle()
    val dark = config.isDark()
    val context = LocalContext.current
    val window = (context as? ComponentActivity)?.window
    val systemBarController = remember(window) {
        window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }
    SystemBarIconApplier(defaultLightIcons = dark) { lightStatusIcons, lightNavigationIcons ->
        systemBarController?.let { controller ->
            val darkStatusIcons = !lightStatusIcons
            val darkNavigationIcons = !lightNavigationIcons
            if (controller.isAppearanceLightStatusBars != darkStatusIcons) {
                controller.isAppearanceLightStatusBars = darkStatusIcons
            }
            if (controller.isAppearanceLightNavigationBars != darkNavigationIcons) {
                controller.isAppearanceLightNavigationBars = darkNavigationIcons
            }
        }
    }

    KoreplayTheme(config) {
        var accepted by remember { mutableStateOf(Disclaimer.isAccepted()) }
        if (accepted) {
            MobileRoot()
        } else {
            DisclaimerGate(
                onAccept = {
                    Disclaimer.accept()
                    accepted = true
                },
                onDecline = onDecline,
            )
        }
    }
}
