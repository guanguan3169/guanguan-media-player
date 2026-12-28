package com.github.tvbox.osc.mobile.ui.player

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.dlna.CastDevice
import com.github.tvbox.osc.dlna.DLNACastManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 投屏面板：视频信息卡 + 设备列表（DLNA 自动发现 + 局域网 Koreplay 推送）+ 搜索中/未发现态。
 * 设备一栏点一下即投，正在投屏的设备置顶并给出断开。
 */
@Composable
internal fun CastSheet(session: PlayerSession) {
    CastSheetContent(
        title = session.title,
        videoProvider = { session.castVideo() },
    )
}

/**
 * 通用投屏面板：标题 + 取视频回调（点设备时才取，避免无谓构造）。
 * 直播和点播共用，[videoProvider] 返回 null 时提示无播放地址。
 */
@Composable
internal fun CastSheetContent(
    title: String,
    videoProvider: () -> com.github.tvbox.osc.dlna.CastVideo?,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val deviceMap = remember { LinkedHashMap<String, CastDevice>() }

    var devices by remember { mutableStateOf<List<CastDevice>>(emptyList()) }
    var searching by remember { mutableStateOf(true) }
    var casting by remember { mutableStateOf<CastDevice?>(null) }
    var casted by remember { mutableStateOf<CastDevice?>(null) }

    fun publish() {
        devices = deviceMap.values.toList()
        if (devices.isNotEmpty()) searching = false
    }

    fun startSearch() {
        searching = true
        deviceMap.clear()
        devices = emptyList()
        DLNACastManager.get().setDeviceListener {
            for (device in DLNACastManager.get().devices) {
                deviceMap["${device.type}:${device.id}"] = device
            }
            publish()
        }
        DLNACastManager.get().init(context)
        scope.launch {
            delay(15_000)
            searching = false
        }
    }

    DisposableEffect(Unit) {
        startSearch()
        onDispose {
            DLNACastManager.get().setDeviceListener(null)
            DLNACastManager.get().release(context)
        }
    }

    fun castDone(ok: Boolean, msg: String, device: CastDevice) {
        casting = null
        if (ok) {
            casted = device
            Toast.makeText(context, "投屏成功", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, msg.ifBlank { "投屏失败" }, Toast.LENGTH_SHORT).show()
        }
    }

    fun castToDevice(device: CastDevice) {
        val video = videoProvider()
        if (video == null) {
            Toast.makeText(context, "暂无播放地址，无法投屏", Toast.LENGTH_SHORT).show()
            return
        }
        if (casting != null) return
        casting = device
        DLNACastManager.get().cast(device, video) { ok, msg ->
            mainHandler.post { castDone(ok, msg, device) }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        // 视频信息卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "选择与本机连接同一网络的电视或投屏设备",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // 正在投屏的设备
        casted?.let { device ->
            Spacer(Modifier.padding(top = 10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.CastConnected,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("正在投屏到 ${device.name}", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (device.type == CastDevice.TYPE_TVBOX) "SYMPL" else "DLNA",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (device.type == CastDevice.TYPE_DLNA) {
                    TextButton(onClick = {
                        DLNACastManager.get().stop(device) { ok, _ ->
                            mainHandler.post {
                                Toast.makeText(
                                    context,
                                    if (ok) "已断开投屏" else "断开失败",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                if (ok) casted = null
                            }
                        }
                    }) {
                        Text("断开", fontSize = 13.sp)
                    }
                }
            }
        }

        Spacer(Modifier.padding(top = 10.dp))

        // 设备列表
        devices.forEach { device ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { castToDevice(device) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val busy = casting == device
                Icon(
                    Icons.Rounded.Cast,
                    contentDescription = null,
                    tint = if (busy) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(device.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (device.type == CastDevice.TYPE_TVBOX) "SYMPL · 点击投屏" else "DLNA · 点击投屏",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (busy) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                }
            }
        }

        if (searching) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text("正在搜索投屏设备…", fontSize = 13.sp, color = scheme.onSurfaceVariant)
            }
        } else if (devices.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("未发现投屏设备", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                TextButton(onClick = { startSearch() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("刷新", fontSize = 13.sp)
                }
            }
        }
    }
}
