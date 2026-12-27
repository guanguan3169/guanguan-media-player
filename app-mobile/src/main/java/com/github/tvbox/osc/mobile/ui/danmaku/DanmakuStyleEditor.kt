package com.github.tvbox.osc.mobile.ui.danmaku

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.component.ColorPickerDialog
import com.github.tvbox.osc.player.danmu.DanmuStyle
import com.github.tvbox.osc.util.DanmuHelper
import kotlinx.coroutines.launch

/** 一套可一键替换的随机色池 */
private data class PoolPreset(val name: String, val colors: IntArray)

private val PoolPresets = listOf(
    PoolPreset("柔和", DanmuStyle.DEFAULT_COLORS),
    PoolPreset("霓虹", intArrayOf(0xFFFF4D9D.toInt(), 0xFFFF8A3D.toInt(), 0xFFFFE14D.toInt(), 0xFF5CFF8F.toInt(), 0xFF3DE0FF.toInt(), 0xFF8C7BFF.toInt(), 0xFFFF5CF0.toInt())),
    PoolPreset("经典", intArrayOf(0xFFFFFFFF.toInt(), 0xFF70F3FF.toInt(), 0xFF44CEF6.toInt(), 0xFF00E079.toInt(), 0xFFBCE672.toInt(), 0xFFFFF143.toInt(), 0xFFFFA631.toInt(), 0xFFFF4E20.toInt(), 0xFFFF2D51.toInt(), 0xFFFF0097.toInt(), 0xFFB0A4E3.toInt())),
    PoolPreset("莫兰迪", intArrayOf(0xFFE3D5CA.toInt(), 0xFFD5BDAF.toInt(), 0xFFC9ADA7.toInt(), 0xFFB5C99A.toInt(), 0xFFA3C4BC.toInt(), 0xFF9FB4C7.toInt(), 0xFFB8B8D1.toInt())),
)

private const val MAX_POOL = 16
private const val MAX_GRADIENTS = 12
private const val MAX_STOPS = 4

/**
 * 弹幕外观的界面状态：读写 DanmuHelper，每次写完调用 [onChanged]（播放器里用来即时重画弹幕）。
 */
@Stable
class DanmakuStyleState(private val onChanged: () -> Unit) {
    var colorMode by mutableStateOf(DanmuStyle.current().colorMode)
        private set
    var keepCustomColor by mutableStateOf(DanmuHelper.keepCustomColor())
        private set
    var colors by mutableStateOf(DanmuHelper.getColorPool().toList())
        private set
    var gradients by mutableStateOf(DanmuHelper.getGradientPool().map { it.toList() })
        private set
    var gradientDirection by mutableStateOf(DanmuHelper.getGradientDirection())
        private set
    var font by mutableStateOf(DanmuHelper.getFont())
        private set
    var bold by mutableStateOf(DanmuHelper.isBold())
        private set
    var strokeStyle by mutableStateOf(DanmuHelper.getStrokeStyle())
        private set

    fun selectMode(mode: Int) {
        DanmuHelper.setRandomColor(mode == DanmuStyle.COLOR_RANDOM)
        DanmuHelper.setGradientColor(mode == DanmuStyle.COLOR_GRADIENT)
        colorMode = mode
        onChanged()
    }

    fun updateKeepCustom(value: Boolean) {
        DanmuHelper.setKeepCustomColor(value)
        keepCustomColor = value
        onChanged()
    }

    fun updateColors(next: List<Int>) {
        DanmuHelper.setColorPool(next.toIntArray())
        colors = DanmuHelper.getColorPool().toList()
        onChanged()
    }

    fun updateGradients(next: List<List<Int>>) {
        DanmuHelper.setGradientPool(next.map { it.toIntArray() }.toTypedArray())
        gradients = DanmuHelper.getGradientPool().map { it.toList() }
        onChanged()
    }

    fun updateDirection(value: Int) {
        DanmuHelper.setGradientDirection(value)
        gradientDirection = value
        onChanged()
    }

    fun updateFont(key: String) {
        DanmuHelper.setFont(key)
        font = key
        onChanged()
    }

    fun updateBold(value: Boolean) {
        DanmuHelper.setBold(value)
        bold = value
        onChanged()
    }

    fun updateStrokeStyle(value: Int) {
        DanmuHelper.setStrokeStyle(value)
        strokeStyle = value
        onChanged()
    }

    fun reset() {
        DanmuHelper.resetStyle()
        colorMode = DanmuStyle.COLOR_ORIGINAL
        keepCustomColor = false
        colors = DanmuHelper.getColorPool().toList()
        gradients = DanmuHelper.getGradientPool().map { it.toList() }
        gradientDirection = DanmuStyle.GRADIENT_HORIZONTAL
        font = DanmuStyle.FONT_DEFAULT
        bold = false
        strokeStyle = DanmuStyle.STROKE_OUTLINE
        onChanged()
    }
}

@Composable
fun rememberDanmakuStyleState(onChanged: () -> Unit = {}): DanmakuStyleState =
    remember { DanmakuStyleState(onChanged) }

fun colorModeLabel(mode: Int): String = when (mode) {
    DanmuStyle.COLOR_RANDOM -> "随机色"
    DanmuStyle.COLOR_GRADIENT -> "渐变色"
    else -> "原色"
}

/** 原色 / 随机色 / 渐变色 三选一 */
@Composable
fun DanmakuColorModeRow(state: DanmakuStyleState, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(DanmuStyle.COLOR_ORIGINAL, DanmuStyle.COLOR_RANDOM, DanmuStyle.COLOR_GRADIENT).forEach { mode ->
            ModeCell(
                label = colorModeLabel(mode),
                selected = state.colorMode == mode,
                swatch = when (mode) {
                    DanmuStyle.COLOR_RANDOM -> Brush.sweepGradient(state.colors.take(6).map { Color(it) } + Color(state.colors.first()))
                    DanmuStyle.COLOR_GRADIENT -> Brush.linearGradient(state.gradients.first().map { Color(it) }.let { if (it.size < 2) it + it else it })
                    else -> Brush.linearGradient(listOf(Color.White, Color.White))
                },
                modifier = Modifier.weight(1f),
            ) {
                if (state.colorMode != mode) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                state.selectMode(mode)
            }
        }
    }
}

@Composable
private fun ModeCell(label: String, selected: Boolean, swatch: Brush, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = com.github.tvbox.osc.mobile.ui.settings.settingsAccent()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else com.github.tvbox.osc.mobile.ui.settings.settingsIdleFill())
            .border(1.dp, if (selected) accent.copy(alpha = 0.6f) else scheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(swatch)
                .border(0.8.dp, Color.Black.copy(alpha = 0.25f), CircleShape),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 实时预览：深色画面上按当前配色/字体/描边画几条示例弹幕，
 * 配色规则与播放器一致（同一套种子 → 同一条弹幕颜色不变）。
 */
@Composable
fun DanmakuStylePreview(state: DanmakuStyleState, stroke: Float = DanmuHelper.getStroke().toFloat(), modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val typeface = remember(state.font, state.bold) {
        DanmuStyle.loadTypeface(state.font, state.bold) ?: Typeface.DEFAULT
    }
    val samples = remember {
        listOf(
            Triple("前方高能预警！！！", 0xFFFFFFFF.toInt(), 0.04f),
            Triple("这段配乐太好听了", 0xFFFFFFFF.toInt(), 0.42f),
            Triple("UP 主更新辛苦了", 0xFFFE0302.toInt(), 0.16f),
            Triple("哈哈哈哈哈哈", 0xFFFFFFFF.toInt(), 0.56f),
            Triple("名场面打卡 ✓", 0xFFFFFFFF.toInt(), 0.1f),
            Triple("弹幕护体", 0xFF00CD00.toInt(), 0.62f),
        )
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(124.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3A55), Color(0xFF1A1F2B), Color(0xFF3B2B3F)))),
    ) {
        val canvas = drawContext.canvas.nativeCanvas
        val textSize = with(density) { 16.sp.toPx() }
        val lineHeight = textSize * 1.55f
        paint.typeface = typeface
        paint.textSize = textSize
        samples.forEachIndexed { index, (text, original, xFraction) ->
            val x = size.width * xFraction
            val y = lineHeight * (index / 2 + 1) - (lineHeight - textSize) / 2 + 4f
            val width = paint.measureText(text)
            val seed = DanmuStyle.seedOf(index, text)
            val recolor = state.recolors(original)
            val fill: Int
            var gradient: IntArray? = null
            when {
                !recolor -> fill = original
                state.colorMode == DanmuStyle.COLOR_GRADIENT -> {
                    gradient = state.gradients[seed % state.gradients.size].toIntArray()
                    fill = gradient.mixColor()
                }
                else -> fill = state.colors[seed % state.colors.size]
            }
            val outline = if (DanmuStyle.isLight(fill)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            if (stroke > 0 && state.strokeStyle == DanmuStyle.STROKE_OUTLINE) {
                paint.shader = null
                paint.clearShadowLayer()
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = stroke * density.density * 0.75f
                paint.color = outline
                canvas.drawText(text, x, y, paint)
            }
            paint.style = Paint.Style.FILL
            if (stroke > 0 && state.strokeStyle == DanmuStyle.STROKE_SHADOW) {
                paint.setShadowLayer(stroke + 1.5f, 0f, 0f, outline)
            } else {
                paint.clearShadowLayer()
            }
            paint.color = if (gradient != null) android.graphics.Color.WHITE else fill
            paint.shader = gradient?.let {
                val stops = if (it.size >= 2) it else intArrayOf(it[0], it[0])
                if (state.gradientDirection == DanmuStyle.GRADIENT_VERTICAL) {
                    android.graphics.LinearGradient(x, y + paint.ascent(), x, y + paint.descent(), stops, null, android.graphics.Shader.TileMode.CLAMP)
                } else {
                    android.graphics.LinearGradient(x, y, x + width, y, stops, null, android.graphics.Shader.TileMode.CLAMP)
                }
            }
            canvas.drawText(text, x, y, paint)
            paint.shader = null
        }
        paint.clearShadowLayer()
    }
}

private fun DanmakuStyleState.recolors(original: Int): Boolean {
    if (colorMode == DanmuStyle.COLOR_ORIGINAL) return false
    return !keepCustomColor || (original and 0xFFFFFF) == 0xFFFFFF
}

private fun IntArray.mixColor(): Int {
    var r = 0; var g = 0; var b = 0
    forEach { r += android.graphics.Color.red(it); g += android.graphics.Color.green(it); b += android.graphics.Color.blue(it) }
    val n = size.coerceAtLeast(1)
    return android.graphics.Color.rgb(r / n, g / n, b / n)
}

/** 设置页入口副标题 */
fun danmakuStyleSubtitle(): String = when {
    DanmuHelper.useGradientColor() -> "渐变彩色"
    DanmuHelper.useRandomColor() -> "随机"
    else -> "白色"
}
