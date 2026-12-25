package com.github.tvbox.osc.mobile.ui.local

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal data class LegacyLocalConfigPicker(
    val launch: (LocalConfigTarget) -> Unit,
    val busy: Boolean,
)

internal data class LinkedLocalConfig(val file: File, val api: String, val relativePath: String)
private data class LocalConfigLinkError(val target: LocalConfigTarget, val message: String)

/** Original-path linking has no imported package, source registration, or persisted SAF grant. */
@Composable
internal fun rememberLegacyLocalConfigPicker(
    onPicked: (api: String, name: String) -> Unit,
    onImportCopy: (LocalConfigTarget) -> Unit,
    onZipDocument: (Uri) -> Unit = {},
): LegacyLocalConfigPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picked by rememberUpdatedState(onPicked)
    val importCopy by rememberUpdatedState(onImportCopy)
    var busy by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<LinkedLocalConfig>?>(null) }
    var error by remember { mutableStateOf<LocalConfigLinkError?>(null) }
    var permissionTarget by rememberSaveable { mutableStateOf<LocalConfigTarget?>(null) }
    var permissionError by rememberSaveable { mutableStateOf<String?>(null) }

    suspend fun accept(config: LinkedLocalConfig) = withContext(Dispatchers.Main.immediate) {
        candidates = null
        picked(config.api, config.file.nameWithoutExtension)
        Toast.makeText(context, "已关联原文件，继续使用原文件及其配套资源", Toast.LENGTH_LONG).show()
    }

    fun read(target: LocalConfigTarget, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                if (!LocalConfig.hasStoragePermission(context)) {
                    throw IOException("存储权限已关闭，请重新授权后选择原文件，或改用“导入副本”。")
                }
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = LocalConfigLinkError(target, failure.message ?: "文件不可读，请重新选择。")
            } finally {
                busy = false
            }
        }
    }

    fun isZipDocument(uri: Uri): Boolean {
        val display = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull().orEmpty()
        if (display.endsWith(".zip", true)) return true
        val path = runCatching { LocalConfig.fromContentUri(context, uri) }.getOrNull().orEmpty()
        return path.endsWith(".zip", true)
    }

    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && isZipDocument(uri)) {
            // 压缩包不能关联原文件直读，必须走解包导入，否则 clan 服务只会给 zip 本体
            onZipDocument(uri)
        } else if (uri != null) read(LocalConfigTarget.FILE) {
            val config = withContext(Dispatchers.IO) {
                val path = LocalConfig.fromContentUri(context, uri)
                    ?: throw IOException("读不到这个文件的真实路径，请从手机存储里选择原文件，或改用“导入副本”。")
                linkedLocalConfig(File(path))
            }
            accept(config)
        }
    }
    val folders = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) read(LocalConfigTarget.FOLDER) {
            val found = withContext(Dispatchers.IO) {
                val directory = LocalConfig.fromTreeUri(context, uri)
                    ?: throw IOException("读不到这个文件夹的真实路径，请从手机存储里选择原目录，或改用“导入副本”。")
                linkedLocalConfigs(directory)
            }
            if (found.size == 1) {
                val config = found.single()
                val selected = withContext(Dispatchers.IO) { linkedLocalConfig(config.file, config.relativePath) }
                accept(selected)
            } else candidates = found
        }
    }


    fun launchPicker(target: LocalConfigTarget) {
        error = null
        try {
            if (target == LocalConfigTarget.FOLDER) folders.launch(null) else documents.launch(arrayOf("*/*"))
        } catch (failure: ActivityNotFoundException) {
            error = LocalConfigLinkError(target, if (target == LocalConfigTarget.FOLDER) "未找到系统文件夹选择器。" else "未找到系统文件选择器。")
        } catch (failure: Exception) {
            error = LocalConfigLinkError(target, failure.message ?: "无法打开系统选择器，请重新选择。")
        }
    }

    fun finishPermissionRequest() {
        val target = permissionTarget ?: return
        if (LocalConfig.hasStoragePermission(context)) {
            permissionTarget = null
            permissionError = null
            launchPicker(target)
        } else {
            permissionError = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                "尚未开启所有文件访问权限。关联原文件需要直接读取原路径及其配套资源，请授权后重试。"
            } else {
                "尚未获得存储权限。请允许访问手机存储后重试。"
            }
        }
    }

    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishPermissionRequest()
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        finishPermissionRequest()
    }

    permissionTarget?.let {
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { permissionTarget = null; permissionError = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("需要存储权限") },
                text = {
                    Text(permissionError ?: "关联原文件需要访问手机存储。配置及其引用的 spider.jar、.py 等资源继续从原路径读取，请在系统设置中允许文件访问。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        permissionError = null
                        if (LocalConfig.hasStoragePermission(context)) {
                            finishPermissionRequest()
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                            }.recoverCatching {
                                settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }.onFailure {
                                permissionError = "无法打开权限页面，请到系统设置中为此应用开启所有文件访问权限。"
                            }
                        } else {
                            runCatching {
                                permissions.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                            }.onFailure {
                                permissionError = "无法请求存储权限，请到系统设置中为此应用开启存储权限。"
                            }
                        }
                    }) { Text("去授权") }
                },
                dismissButton = { TextButton(onClick = { permissionTarget = null; permissionError = null }) { Text("取消") } },
            )
        }
    }

    candidates?.let { configs ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { if (!busy) candidates = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("选择配置文件") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        Text("请选择当前文件夹中的配置，配置和配套资源继续使用原目录。")
                        configs.forEach { config ->
                            TextButton(
                                onClick = {
                                    read(LocalConfigTarget.FOLDER) {
                                        val selected = withContext(Dispatchers.IO) { linkedLocalConfig(config.file, config.relativePath) }
                                        accept(selected)
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(config.relativePath) }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { candidates = null }, enabled = !busy) { Text("取消") } },
            )
        }
    }

    error?.let { failure ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { error = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("无法关联原文件") },
                text = { Text(failure.message) },
                confirmButton = {
                    TextButton(onClick = {
                        error = null
                        candidates = null
                        importCopy(failure.target)
                    }) { Text("改用导入副本") }
                },
                dismissButton = { TextButton(onClick = { error = null }) { Text("取消") } },
            )
        }
    }

    return LegacyLocalConfigPicker(
        launch = { target ->
            if (!busy) {
                error = null
                permissionError = null
                if (LocalConfig.hasStoragePermission(context)) launchPicker(target) else permissionTarget = target
            }
        },
        busy = busy,
    )
}

/** Only inspect original files; never validate/rewrite references or touch importer-owned data. */
internal fun linkedLocalConfig(file: File, relativePath: String = file.name): LinkedLocalConfig {
    val config = linkedLocalConfigCandidate(file, relativePath)
    if (LocalConfig.isNodeEntry(config.file.name)) NodeJsApiStore.validateLocalPackage(config.file)
    return config
}

/** Listing a folder must not reject unrelated entries because one Node package is incomplete. */
private fun linkedLocalConfigCandidate(file: File, relativePath: String = file.name): LinkedLocalConfig {
    if (!file.isFile || !file.canRead()) throw IOException("原文件不存在或无法读取，请重新选择。")
    // The interface dispatcher uses the checksum entry; index.js is its implementation.
    val entry = if (file.name.equals("index.js", ignoreCase = true)) File(file.parentFile, "index.js.md5") else file
    val api = LocalConfig.toApi(entry)
        ?: throw IOException("这个原文件不在手机存储目录中，请从手机存储里选择，或改用“导入副本”。")
    return LinkedLocalConfig(entry, api, if (entry == file) relativePath else entry.name)
}

internal suspend fun linkedLocalConfigs(directory: File): List<LinkedLocalConfig> {
    val root = directory.canonicalFile
    val storage = LocalConfig.storageRoot.canonicalPath.trimEnd('/')
    if (root.path != storage && !root.path.startsWith("$storage/")) {
        throw IOException("这个原目录不在手机存储目录中，请从手机存储里选择，或改用“导入副本”。")
    }
    val configs = mutableListOf<LinkedLocalConfig>()
    val children = root.listFiles() ?: throw IOException("无法读取目录 ${root.name}，请检查存储权限后重试。")
    if (children.size > 10_000) throw IOException("文件夹内容过多，请选择更具体的配置文件夹，或直接关联配置文件。")
    for (child in children) {
        currentCoroutineContext().ensureActive()
        if (child.isFile && LocalConfig.isConfigEntry(child.name)) {
            if (child.canonicalFile.parentFile != root) continue
            configs += linkedLocalConfigCandidate(child, child.name)
            if (configs.size > 512) throw IOException("配置文件过多，请选择更具体的文件夹，或直接关联配置文件。")
        }
    }
    if (configs.isEmpty()) throw IOException("所选文件夹当前层没有可选配置，请选择配置入口所在的文件夹。")
    return configs.sortedBy { it.relativePath }
}
