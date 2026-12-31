package com.github.tvbox.osc.mobile.ui.player

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.subtitle.SubtitleLoadSuccessResult
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SubtitleSearchSection(session: PlayerSession, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val version = session.subtitleMediaVersion
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf(session.title.substringBefore(" · ").trim()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(SubtitlePage(emptyList(), 1)) }
    var page by remember { mutableStateOf(1) }
    var files by remember { mutableStateOf<List<SubtitleEntry>>(emptyList()) }
    var filePage by remember { mutableStateOf(1) }

    fun runTask(block: suspend () -> Unit) {
        if (loading) return
        loading = true
        message = ""
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SubtitleProblem) {
                message = e.reason
            } catch (_: Exception) {
                message = "读取失败，请检查网络或文件后重试"
            } finally {
                loading = false
            }
        }
    }

    fun search(word: String, number: Int) = runTask {
        val found = withContext(Dispatchers.IO) { SubtitleImport.search(word, number) }
        query = word
        page = number
        files = emptyList()
        results = found
        if (found.items.isEmpty()) message = "没有搜到字幕，请换个关键词"
    }

    fun attach(read: suspend () -> SubtitleLoadSuccessResult) = runTask {
        var pending: SubtitleLoadSuccessResult? = null
        try {
            val result = withContext(Dispatchers.IO) { read().also { pending = it } }
            if (session.subtitleMediaVersion != version) return@runTask
            session.applyImportedSubtitle(result.fileName, result)
            pending = null
            Toast.makeText(context, "已加载字幕：${result.fileName}", Toast.LENGTH_SHORT).show()
            onDismiss()
        } finally {
            pending?.let { File(it.subtitlePath).delete() }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attach { SubtitleImport.local(context, uri) }
    }
    PanelSection("添加字幕")
    PanelRow(title = "加载本地字幕", detail = "SRT / ASS / SSA / VTT") {
        if (!loading) try {
            picker.launch(arrayOf("*/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            message = "未找到系统文件选择器"
        }
    }
    PanelRow(title = "搜索字幕", detail = if (expanded) "收起" else "展开") {
        expanded = !expanded
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        if (expanded) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    enabled = !loading,
                    singleLine = true,
                    placeholder = { Text("输入片名") },
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Button(onClick = { search(keyword.trim(), 1) }, enabled = !loading && keyword.isNotBlank()) {
                    Text("搜索")
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        if (message.isNotEmpty()) Text(message, Modifier.padding(vertical = 8.dp))
        if (expanded && files.isNotEmpty()) {
            PanelRow(title = "返回字幕包列表") {
                if (!loading) {
                    files = emptyList()
                    message = ""
                }
            }
            SubtitlePager(filePage, (files.size + 14) / 15, loading) { filePage = it }
            files.drop((filePage - 1) * 15).take(15).forEach { file ->
                PanelRow(title = file.name) { attach { SubtitleImport.download(context, file) } }
                PanelDivider()
            }
        } else if (expanded) {
            SubtitlePager(page, results.total, loading) { search(query, it) }
            results.items.forEach { entry ->
                PanelRow(title = entry.name) {
                    runTask {
                        files = withContext(Dispatchers.IO) { SubtitleImport.files(entry) }
                        filePage = 1
                        if (files.isEmpty()) message = "这个字幕包里没有支持的字幕文件"
                    }
                }
                PanelDivider()
            }
        }
    }
}

@Composable
private fun SubtitlePager(page: Int, total: Int, busy: Boolean, select: (Int) -> Unit) {
    if (total <= 1) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { select(page - 1) }, enabled = !busy && page > 1) { Text("上一页") }
        Text("$page / $total")
        TextButton(onClick = { select(page + 1) }, enabled = !busy && page < total) { Text("下一页") }
    }
}
