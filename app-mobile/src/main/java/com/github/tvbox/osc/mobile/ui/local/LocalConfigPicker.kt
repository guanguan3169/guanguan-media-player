package com.github.tvbox.osc.mobile.ui.local

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.util.LocalConfigSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class LocalConfigTarget { FILE, FOLDER }

data class LocalConfigActions(
    val choose: () -> Unit,
    val busy: Boolean,
    val mode: LocalConfigImporter.Mode,
    val onModeChange: (LocalConfigImporter.Mode) -> Unit,
    val onSaved: (api: String) -> Unit,
)

/** Linking keeps the original filesystem path; importing owns a managed SAF copy. */
@Composable
fun rememberLocalConfigActions(title: String, onPicked: (api: String, name: String) -> Unit): LocalConfigActions {
    val context = LocalContext.current
    val importer = remember(context) { LocalConfigImporter(context) }
    val scope = rememberCoroutineScope()
    val cleanupJob = remember { SupervisorJob() }
    val cleanup = remember { CoroutineScope(cleanupJob + Dispatchers.IO) }
    val picked by rememberUpdatedState(onPicked)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Exception?>(null) }
    var pending by remember { mutableStateOf<LocalConfigImporter.ImportedPackage?>(null) }
    var selectedMode by rememberSaveable { mutableStateOf(LocalConfigImporter.Mode.LINK) }
    var sourcePermissionRetained by remember { mutableStateOf(false) }
    val unsaved = remember { mutableMapOf<String, File>() }

    DisposableEffect(importer) {
        onDispose {
            val abandoned = (unsaved.values + listOfNotNull(pending?.root)).distinct()
            cleanup.launch {
                abandoned.forEach { runCatching { importer.discard(it) } }
            }
            // Let every queued discard finish before completing the cleanup scope.
            cleanupJob.complete()
        }
    }

    suspend fun accept(config: LocalConfigImporter.Config) = withContext(Dispatchers.Main.immediate) {
        pending = null
        config.packageRoot?.let { unsaved[config.api] = it }
        picked(config.api, config.name)
        val message = when {
            config.linked -> "已关联原文件，修改后可长按首页刷新"
            !sourcePermissionRetained -> "已导入，系统未保留授权；更新时需重新选择"
            else -> "已导入配置副本，长按首页刷新可从原文件更新"
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun launchImport(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure }
            finally { busy = false }
        }
    }

    fun retainPermission(uri: Uri) {
        sourcePermissionRetained = try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun handleZip(uri: Uri) {
        val result = importer.importZip(uri)
        pending = result
        if (result.candidates.size == 1) accept(importer.validateSelection(result.candidates.single()))
    }

    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) launchImport {
            retainPermission(uri)
            val display = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull().orEmpty()
            if (display.endsWith(".zip", true)) {
                handleZip(uri)
            } else {
                accept(importer.importFile(uri, LocalConfigImporter.Mode.COPY))
            }
        }
    }
    val folders = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) launchImport {
            retainPermission(uri)
            val result = importer.importTree(uri, LocalConfigImporter.Mode.COPY)
            pending = result
            if (result.candidates.size == 1) accept(importer.validateSelection(result.candidates.single()))
        }
    }

    fun launchPicker(target: LocalConfigTarget) {
        error = null
        try {
            if (target == LocalConfigTarget.FOLDER) folders.launch(null) else documents.launch(arrayOf("*/*"))
        } catch (failure: ActivityNotFoundException) {
            error = IllegalStateException(if (target == LocalConfigTarget.FOLDER) "未找到系统文件夹选择器" else "未找到系统文件选择器", failure)
        }
    }

    val linkedPicker = rememberLegacyLocalConfigPicker(
        onPicked = { api, name -> picked(api, name) },
        onImportCopy = { target ->
            selectedMode = LocalConfigImporter.Mode.COPY
            launchPicker(target)
        },
        onZipDocument = { uri ->
            launchImport {
                retainPermission(uri)
                handleZip(uri)
            }
        },
    )
    val reading = busy || linkedPicker.busy

    fun choose(target: LocalConfigTarget) {
        if (reading) return
        error = null
        if (selectedMode == LocalConfigImporter.Mode.LINK) linkedPicker.launch(target) else launchPicker(target)
    }

    if (reading) SettingsFormDialog(
        icon = Icons.Rounded.FolderOpen, iconColor = SettingsTint.Blue,
        title = "正在读取配置…", subtitle = title,
        confirmText = "处理中", confirmEnabled = false, loading = true,
        dismissText = null, onConfirm = {}, onDismiss = {},
    ) { Text("正在读取配置文件及配套资源，请稍候。") }

    pending?.let { imported ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = {
                    pending = null
                    cleanup.launch { runCatching { importer.discard(imported.root) } }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("选择配置文件") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        Text("请选择当前文件夹中的配置；子文件夹中的配套资源会一并保留。")
                        imported.candidates.forEach { config ->
                            TextButton(onClick = { launchImport { accept(importer.validateSelection(config)) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Text(config.relativePath)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = {
                        pending = null
                        cleanup.launch { runCatching { importer.discard(imported.root) } }
                    }) { Text("取消") }
                },
            )
        }
    }

    error?.let { failure ->
        val needsFolder = failure is LocalConfigImporter.NeedDirectoryException
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { error = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text(if (needsFolder) "请选择完整配置文件夹" else "无法读取配置") },
                text = { Text(failure.message ?: "文件不可读，请重新选择") },
                confirmButton = {
                    TextButton(onClick = {
                        when {
                            needsFolder -> launchPicker(LocalConfigTarget.FOLDER)
                            else -> error = null
                        }
                    }) {
                        Text(if (needsFolder) "选择配置文件夹" else "知道了")
                    }
                },
                dismissButton = if (needsFolder) ({ TextButton(onClick = { error = null }) { Text("取消") } }) else null,
            )
        }
    }

    return LocalConfigActions(
        choose = { choose(LocalConfigTarget.FILE) },
        busy = reading,
        mode = selectedMode,
        onModeChange = { if (!reading) selectedMode = it },
        onSaved = { api ->
            // The user can edit the entry path after picking a package. Keep every draft
            // reference to that same package, including equivalent clan/file/loopback URLs.
            val savedRoot = runCatching { LocalConfigSources.find(context, api)?.root?.canonicalFile }.getOrNull()
            unsaved.entries.removeAll { (pickedApi, root) ->
                pickedApi == api || (savedRoot != null && runCatching { root.canonicalFile == savedRoot }.getOrDefault(false))
            }
        },
    )
}
