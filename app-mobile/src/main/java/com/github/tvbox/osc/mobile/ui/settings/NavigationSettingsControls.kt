package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.component.ColorPickerDialog
import com.github.tvbox.osc.mobile.ui.theme.*
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlin.math.roundToInt

internal fun changeNav(transform: (NavigationConfig) -> NavigationConfig) =
    ThemeState.updateNavigation { transform(it).copy(enabled = true) }

internal fun previewNav(transform: (NavigationConfig) -> NavigationConfig) =
    ThemeState.previewNavigation(transform(ThemeState.config.value.navigation).copy(enabled = true))

@Composable
internal fun <T> NavChoices(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    hint: String? = null,
    divider: Boolean = false,
) {
    SettingsBlock(title = title, hint = hint, divider = divider) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale
            val columns = when {
                options.size <= 2 -> options.size.coerceAtLeast(1)
                options.size == 4 || maxWidth < 300.dp || fontScale > 1.25f -> 2
                else -> 3
            }
            SettingsChoices(options = options, selected = selected, onSelect = onSelect,
                modifier = Modifier.fillMaxWidth(), columns = columns)
        }
    }
}

@Composable
internal fun NavRange(
    title: String,
    value: Float,
    default: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    unit: String = "%",
    integer: Boolean = false,
    hint: String? = null,
    divider: Boolean = true,
    onChange: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var editing by remember { mutableStateOf(false) }
    val formatted = when {
        integer -> value.roundToInt().toString() + " " + unit
        unit == "%" -> "%.2f".format(java.util.Locale.ROOT, value * 100).trimEnd('0').trimEnd('.') + "%"
        else -> "%.2f".format(java.util.Locale.ROOT, value).trimEnd('0').trimEnd('.') + " " + unit
    }
    SettingsBlock(divider = divider, modifier = Modifier.settingsSearchAnchor(title)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 15.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.semantics { contentDescription = "精确输入" + title }) {
                Text(formatted, color = settingsAccent(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = { onChange(default); ThemeState.persistNavigation() },
                enabled = kotlin.math.abs(value - default) > 0.0001f,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = scheme.onSurfaceVariant.copy(alpha = .65f),
                    disabledContentColor = scheme.onSurfaceVariant.copy(alpha = .22f),
                ), modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = "恢复" + title, modifier = Modifier.size(16.dp))
            }
        }
        if (hint != null) {
            Text(hint, fontSize = 12.sp, lineHeight = 16.sp, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp))
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { onChange(if (integer) it.roundToInt().toFloat() else it) },
            onValueChangeFinished = { ThemeState.persistNavigation() },
            valueRange = range,
            modifier = Modifier.semantics { contentDescription = title }
                .testTag(when (title) {
                    "折射强度" -> "navGlass-refraction"
                    "通透度" -> "navGlass-transmission"
                    "磨砂程度" -> "navGlass-frost"
                    else -> "navRange-" + title
                }),
        )
    }
    if (editing) {
        val multiplier = if (unit == "%" && !integer) 100f else 1f
        val shownRange = range.start * multiplier..range.endInclusive * multiplier
        var input by remember { mutableStateOf(
            if (integer) value.roundToInt().toString()
            else "%.2f".format(java.util.Locale.ROOT, value * multiplier).trimEnd('0').trimEnd('.'),
        ) }
        var error by remember { mutableStateOf(false) }
        fun submit() {
            val parsed = input.trim().replace(',', '.').toFloatOrNull()
            if (parsed == null || !parsed.isFinite() || parsed !in shownRange ||
                (integer && parsed != parsed.roundToInt().toFloat())) {
                error = true
                return
            }
            onChange(parsed / multiplier)
            ThemeState.persistNavigation()
            editing = false
        }
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { editing = false },
                title = { Text(title) },
                text = {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it.take(16); error = false },
                        singleLine = true, isError = error, label = { Text("数值（" + unit + "）") },
                        supportingText = { Text(
                            (if (error) "请输入范围内的" + (if (integer) "整数：" else "数值：") else "可用范围：") +
                                shownRange.start.toString().removeSuffix(".0") + "–" +
                                shownRange.endInclusive.toString().removeSuffix(".0") + " " + unit,
                        ) },
                        keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth().testTag("navNumericInput"),
                    )
                },
                confirmButton = { TextButton(onClick = { submit() }) { Text("应用") } },
                dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
            )
        }
    }
}

@Composable
internal fun NavIntRange(
    title: String, value: Int, default: Int, range: IntRange, unit: String = "dp",
    hint: String? = null, divider: Boolean = true, onChange: (Int) -> Unit,
) = NavRange(title, value.toFloat(), default.toFloat(), range.first.toFloat()..range.last.toFloat(),
    unit = unit, integer = true, hint = hint, divider = divider, onChange = { onChange(it.roundToInt()) })

@Composable
internal fun NavSection(
    title: String, subtitle: String? = null, onReset: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsGroup(title = title, action = if (onReset == null) null else "重置",
        onAction = { onReset?.invoke() }, footer = subtitle, content = content)
}

@Composable
internal fun NavNotice(text: String) {
    SettingsFootnote(text)
}

@Composable
internal fun NavColorRow(title: String, color: Int?, fallback: Color, divider: Boolean = true, onChange: (Int?) -> Unit) {
    var picker by remember { mutableStateOf(false) }
    SettingsRow(title = title, subtitle = if (color == null) "自动 · 跟随当前配色" else color.toHexColor(),
        divider = divider, onClick = { picker = true }, trailing = {
            if (color != null) IconButton(onClick = { onChange(null) },
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .65f)),
                modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.RestartAlt, "恢复" + title, modifier = Modifier.size(16.dp))
            }
            Box(Modifier.size(28.dp).clip(CircleShape).background(color?.let(::Color) ?: fallback)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        })
    if (picker) ColorPickerDialog(
        initial = color ?: fallback.toArgb(), title = title,
        onDismiss = { picker = false },
        onConfirm = { onChange(it); picker = false },
    )
}

@Composable
internal fun NavEmpty(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.fillMaxWidth().padding(16.dp))
}
