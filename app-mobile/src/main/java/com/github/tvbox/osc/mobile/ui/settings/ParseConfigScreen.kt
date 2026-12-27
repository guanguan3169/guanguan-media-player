package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.github.tvbox.osc.mobile.data.parse.ParsePriority
import com.github.tvbox.osc.mobile.data.parse.ShellParseStore
import com.github.tvbox.osc.mobile.data.parse.ShellParser
import com.github.tvbox.osc.mobile.ui.component.rememberReorderableLazyListState
import com.github.tvbox.osc.mobile.ui.component.reorderDragHandle

/**
 * 设置 → 解析配置（personal.34）：壳子自带解析，官方源（爱优腾等）需要解析时按顺序自动调用。
 * 与接口配置里的 parses 合并成一个队列，先后由调用优先级决定。
 */
@Composable
fun ParseConfigScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var parsers by remember { mutableStateOf(ShellParseStore.load()) }
    var priority by remember { mutableStateOf(ShellParseStore.priority) }
    var editing by remember { mutableStateOf<ShellParser?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ShellParser?>(null) }

    fun commit(next: List<ShellParser>) {
        parsers = next
        ShellParseStore.save(next)
    }

    SettingsListPage(
        title = "解析配置",
        onBack = onBack,
        actions = {
            SettingsTopIcon(Icons.Rounded.Add, "添加解析") { adding = true }
        },
    ) {
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(
            listState = listState,
            items = parsers,
            keyOf = { it.id },
            onCommit = { commit(it) },
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "intro") {
                SettingsIntro("壳子自带的解析，官方源需要解析时按下面顺序挨个试，失败自动换下一个；播放器里也能手动选。按住右侧手柄拖动排序，关掉的不参与自动调用。")
            }
            item(key = "priority") {
                SettingsGroup(
                    "调用优先级",
                    footer = "接口里自带解析时与壳子解析合并成一个队列，按这里选的先后调用。",
                ) {
                    SettingsBlock(divider = false) {
                        SettingsChoices(
                            options = ParsePriority.entries.map { it to it.label },
                            selected = priority,
                            onSelect = {
                                priority = it
                                ShellParseStore.priority = it
                            },
                            columns = 1,
                        )
                    }
                }
            }
            item(key = "list-title") {
                SettingsGroupTitle("壳子解析（${parsers.count { it.enabled }} 条启用）", action = "添加解析", onAction = { adding = true })
            }
            if (parsers.isEmpty()) {
                item(key = "empty") {
                    SettingsSurface {
                        SettingsBlock(divider = false) {
                            Text(
                                "还没有壳子解析。点右上角加号添加，地址填解析接口前缀（如 https://example.com/?url=），播放官方源时会自动把页面地址拼在后面调用。",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            items(reorderState.workingItems, key = { it.id }) { parser ->
                val dragging = reorderState.isDragging(parser.id)
                SettingsSurface(
                    modifier = Modifier
                        .then(if (!dragging) Modifier.animateItem() else Modifier)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            if (dragging) {
                                translationY = reorderState.dragOffsetY
                                shadowElevation = 10f
                            }
                        },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    parser.name,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                SettingsBadge(if (parser.type == 1) "JSON" else "网页")
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                parser.url,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = parser.enabled,
                            onCheckedChange = { checked ->
                                commit(parsers.map { if (it.id == parser.id) it.copy(enabled = checked) else it })
                            },
                            colors = settingsSwitchColors(),
                        )
                        IconButton(onClick = { editing = parser }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "编辑解析", modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { deleting = parser }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "删除解析", modifier = Modifier.size(19.dp))
                        }
                        Box(
                            Modifier
                                .padding(horizontal = 6.dp)
                                .reorderDragHandle(reorderState, parser.id),
                        ) {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = "拖动排序",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(28.dp)) }
        }
    }

    if (adding || editing != null) {
        val initial = editing
        ParseEditDialog(
            initial = initial,
            onDismiss = { adding = false; editing = null },
            onSave = { name, url, type, ext, click ->
                if (initial == null) {
                    commit(parsers + ShellParseStore.create(name, url, type, ext, click))
                    Toast.makeText(context, "已添加解析「$name」", Toast.LENGTH_SHORT).show()
                } else {
                    commit(parsers.map { if (it.id == initial.id) it.copy(name = name, url = url, type = type, ext = ext, click = click) else it })
                }
                adding = false
                editing = null
            },
        )
    }

    deleting?.let { parser ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除解析") },
            text = { Text("确定删除「${parser.name}」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    commit(parsers.filter { it.id != parser.id })
                    deleting = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ParseEditDialog(
    initial: ShellParser?,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, type: Int, ext: String, click: String) -> Unit,
) {
    val context = LocalContext.current
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember(initial?.id) { mutableStateOf(initial?.url.orEmpty()) }
    var type by remember(initial?.id) { mutableStateOf(initial?.type ?: 0) }
    var ext by remember(initial?.id) { mutableStateOf(initial?.ext.orEmpty()) }
    var click by remember(initial?.id) { mutableStateOf(initial?.click.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加解析" else "编辑解析") },
        text = {
            Column {
                SettingsTextField(value = name, onValueChange = { name = it }, placeholder = "解析名字")
                Spacer(Modifier.height(10.dp))
                SettingsTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = "解析地址，如 https://example.com/?url=",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(12.dp))
                SettingsChoices(
                    options = listOf(0 to "网页解析", 1 to "JSON 解析"),
                    selected = type,
                    onSelect = { type = it },
                )
                Spacer(Modifier.height(10.dp))
                SettingsTextField(value = ext, onValueChange = { ext = it }, placeholder = "ext（可选，和接口里一样填，如 {\"header\":{\"User-Agent\":\"...\"}}）")
                Spacer(Modifier.height(10.dp))
                SettingsTextField(value = click, onValueChange = { click = it }, placeholder = "click（可选，和接口里一样填）")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanUrl = url.trim()
                if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                    Toast.makeText(context, "解析地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
                    return@TextButton
                }
                onSave(name.trim().ifBlank { "解析" }, cleanUrl, type, ext.trim(), click.trim())
            }) { Text(if (initial == null) "添加" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
