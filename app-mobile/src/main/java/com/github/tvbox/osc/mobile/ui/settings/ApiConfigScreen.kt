package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.ApiStatus
import kotlin.math.roundToInt
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore
import com.github.tvbox.osc.mobile.data.apitest.ApiTestController
import com.github.tvbox.osc.mobile.data.apitest.LineTestResult
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import com.github.tvbox.osc.mobile.ui.component.rememberReorderableLazyListState
import com.github.tvbox.osc.mobile.ui.component.reorderDragHandle
import com.github.tvbox.osc.mobile.ui.local.LocalConfig
import com.github.tvbox.osc.mobile.ui.local.LocalConfigImporter
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField

/** 接口配置页，对应 T4ApiConfigPage */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ApiConfigScreen(
    onBack: () -> Unit,
    onApplied: () -> Unit,
    vm: ApiConfigViewModel = viewModel(),
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as Activity
    val clipboard = LocalClipboardManager.current
    var cacheSettings by remember { mutableStateOf<ApiLine?>(null) }
    var clearingCache by remember { mutableStateOf<ApiLine?>(null) }
    val lines by vm.lines.collectAsStateWithLifecycle()
    val activeUrl by vm.activeUrl.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<ApiLine?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ApiLine?>(null) }
    var failMessage by remember { mutableStateOf<String?>(null) }
    var failedUrl by remember { mutableStateOf<String?>(null) }
    val nodeState by com.github.tvbox.osc.mobile.node.NodeJsSpiderService.state
        .collectAsStateWithLifecycle()

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var configTab by remember { mutableIntStateOf(0) }
    val testResults by ApiTestController.results.collectAsStateWithLifecycle()
    val testingTab by ApiTestController.testingTab.collectAsStateWithLifecycle()
    val deepTestingUrl by ApiTestController.deepUrl.collectAsStateWithLifecycle()
    var deepLine by remember { mutableStateOf<ApiLine?>(null) }
    var importBusy by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var pendingZip by remember { mutableStateOf<LocalConfigImporter.ImportedPackage?>(null) }
    var pendingPickTab by remember { mutableStateOf<Int?>(null) }
    var showStoragePermission by remember { mutableStateOf(false) }
    val importScope = rememberCoroutineScope()
    val localImporter = remember(context) { LocalConfigImporter(context) }

    fun saveImported(name: String, api: String, message: String) {
        vm.save(null, name, api, activity, true) {
            onApplied()
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    fun runImport(action: suspend () -> Unit) {
        if (importBusy) return
        importBusy = true
        importError = null
        importScope.launch {
            try { action() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { importError = e.message ?: "导入失败，请换个文件重试" }
            finally { importBusy = false }
        }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runImport {
            val result = localImporter.importZip(uri)
            if (result.candidates.size == 1) {
                val cfg = localImporter.validateSelection(result.candidates.single())
                withContext(Dispatchers.Main) { saveImported(cfg.name, cfg.api, "压缩包接口已导入并切换") }
            } else {
                withContext(Dispatchers.Main) { pendingZip = result }
            }
        }
    }
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runImport {
            val result = localImporter.importScriptTree(uri)
            withContext(Dispatchers.Main) {
                saveImported(
                    result.config.name, result.config.api,
                    "扫描完成：${result.total} 个文件源已生成接口" +
                        if (result.skipped > 0) "，跳过 ${result.skipped} 个空文件/php 文件" else "",
                )
            }
        }
    }
    val singleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runImport {
            val result = localImporter.importSingleScript(uri)
            withContext(Dispatchers.Main) {
                saveImported(result.config.name, result.config.api, "单文件源已导入并切换")
            }
        }
    }

    // 原版授权跳转（personal.29 删自定义合集时连带丢失，SYMPL 1.2 恢复）：
    // 选取本地文件前未授权先弹说明，点去授权跳系统页，授权回来继续选取。
    fun launchPick(tab: Int) {
        if (importBusy) return
        when (tab) {
            1 -> scanLauncher.launch(null)
            2 -> singleLauncher.launch(arrayOf("*/*"))
        }
    }
    fun requestPick(tab: Int) {
        if (importBusy) return
        if (LocalConfig.hasStoragePermission(context)) {
            launchPick(tab)
        } else {
            pendingPickTab = tab
            showStoragePermission = true
        }
    }
    val storageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        showStoragePermission = false
        val tab = pendingPickTab.also { pendingPickTab = null }
        if (tab != null && LocalConfig.hasStoragePermission(context)) {
            launchPick(tab)
        } else if (tab != null) {
            Toast.makeText(context, "未开启文件访问权限，无法读取本地文件", Toast.LENGTH_SHORT).show()
        }
    }
    val storagePermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        showStoragePermission = false
        val tab = pendingPickTab.also { pendingPickTab = null }
        if (tab != null && LocalConfig.hasStoragePermission(context)) {
            launchPick(tab)
        } else if (tab != null) {
            Toast.makeText(context, "未开启存储权限，无法读取本地文件", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        vm.refresh()
    }

    LaunchedEffect(status) {
        val current = status
        if (current is ApiStatus.Fail) {
            failMessage = current.message
            vm.clearStatus()
        } else if (current is ApiStatus.Ok && current.message.isNotBlank()) {
            Toast.makeText(context, current.message, Toast.LENGTH_SHORT).show()
            vm.clearStatus()
        }
    }

    // 横屏/平板：让开挖孔，整页限宽居中
    Column(Modifier.fillMaxSize().adaptivePage()) {
        SettingsTopBar(title = "接口配置", onBack = onBack) {
            // 测试小牌（1.15）：只测当前 tab，测试中变停止可取消
            val testing = testingTab != null || deepTestingUrl != null
            Box(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(if (testing) scheme.errorContainer else scheme.primaryContainer)
                    .clickable {
                        if (testing) {
                            ApiTestController.stop()
                        } else {
                            val tabLinesNow = lines.filter {
                                it.category == configTab && !LocalScriptSourceStore.isAggregate(it.url)
                            }
                            if (tabLinesNow.isNotEmpty()) {
                                ApiTestController.testTab(configTab, tabLinesNow, activeUrl)
                            } else {
                                Toast.makeText(context, "当前分类没有接口可测", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text(
                    if (testing) "停止" else "测试",
                    fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                    color = if (testing) scheme.onErrorContainer else scheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(2.dp))
            // 加号统一入口：常规弹添加框，扫描/单文件直接去设备目录选，不弹窗
            SettingsTopIcon(Icons.Rounded.Add, "新增接口") {
                when (configTab) {
                    1 -> requestPick(1)
                    2 -> requestPick(2)
                    else -> {
                        editing = null
                        showEdit = true
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainer)
                .padding(4.dp),
        ) {
            listOf("常规接口源", "扫描文件夹", "单文件导入").forEachIndexed { index, label ->
                val selected = configTab == index
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (selected) scheme.primaryContainer else Color.Transparent)
                        .clickable { configTab = index }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        }

        val tabLines = lines.filter { it.category == configTab && !LocalScriptSourceStore.isAggregate(it.url) }
        ApiTestSummary(tabLines, testResults)
        if (tabLines.isEmpty()) {
            SettingsEmpty(
                icon = Icons.Outlined.Api,
                title = when (configTab) {
                    1 -> "暂无扫描接口"
                    2 -> "暂无单文件接口"
                    else -> "暂无接口配置"
                },
                detail = when (configTab) {
                    1 -> "点右上角 + 选一个装满 py/js 文件源的文件夹，递归扫描后整体变成一个接口"
                    2 -> "点右上角 + 选单个 py/js 文件源，直接导入成一个站点接口"
                    else -> "支持 T4 接口链接、Node.js 接口和本地 py/js 站源"
                },
                action = if (configTab == 0) "添加接口" else null,
                onAction = {
                    editing = null
                    showEdit = true
                },
                modifier = Modifier.padding(top = 60.dp),
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                SettingsIntro(
                    when (configTab) {
                        1 -> "扫描文件夹生成的接口都在这里。点一下切换，右上角 + 选文件夹扫描新增。"
                        2 -> "单文件导入的接口都在这里。点一下切换，右上角 + 选单个 py/js 文件新增。"
                        else -> "点一下切换为当前接口，按住右侧手柄拖动排序，更多操作在 ⋮ 菜单里。"
                    },
                )
                Spacer(Modifier.height(12.dp))
                tabLines.forEachIndexed { index, line ->
                    val current = line.url == activeUrl
                    ApiConfigCard(
                        line = line,
                        current = current,
                        onSelect = {
                            failedUrl = line.url
                            vm.apply(line, activity) {
                                onApplied()
                                Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onEdit = {
                            editing = line
                            showEdit = true
                        },
                        onCopy = {
                            clipboard.setText(AnnotatedString(line.displayUrl))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { deleting = line },
                        onNodeCacheSettings = { cacheSettings = line },
                        testResult = testResults[line.url],
                        onTestBadge = {
                            deepLine = line
                            if (deepTestingUrl == null && testingTab == null) {
                                ApiTestController.deepTest(line, activeUrl)
                            }
                        },
                        modifier = Modifier
                            .zIndex(if (index == draggingIndex) 1f else 0f)
                            .graphicsLayer {
                                if (index == draggingIndex) translationY = dragDelta
                            }
                            .onSizeChanged { if (index == 0) cardHeight = it.height },
                        dragHandle = {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = "拖动排序",
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .size(22.dp)
                                    .pointerInput(line.raw) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingIndex = index
                                                dragDelta = 0f
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragDelta += amount.y
                                            },
                                            onDragEnd = {
                                                val steps = if (cardHeight > 0) {
                                                    (dragDelta / cardHeight).roundToInt()
                                                } else {
                                                    0
                                                }
                                                val target = (index + steps).coerceIn(0, tabLines.lastIndex)
                                                draggingIndex = -1
                                                dragDelta = 0f
                                                val fromGlobal = lines.indexOf(tabLines[index])
                                                val toGlobal = lines.indexOf(tabLines[target])
                                                if (fromGlobal >= 0 && toGlobal >= 0) vm.move(fromGlobal, toGlobal)
                                            },
                                            onDragCancel = {
                                                draggingIndex = -1
                                                dragDelta = 0f
                                            },
                                        )
                                    },
                            )
                        },
                    )
                }
            }
        }
    }

    if (showEdit) {
        ApiEditDialog(
            original = editing,
            isActive = editing?.url == activeUrl,
            onDismiss = { showEdit = false },
            onConfirm = { name, url, useThis ->
                val target = editing
                showEdit = false
                failedUrl = url
                vm.save(target, name, url, activity, useThis) {
                    onApplied()
                    Toast.makeText(
                        context,
                        if (target == null) "已添加接口" else "已更新接口",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    if (showStoragePermission) {
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = {
                    showStoragePermission = false
                    pendingPickTab = null
                },
                containerColor = scheme.surface,
                title = { Text("需要存储权限", color = scheme.onSurface) },
                text = {
                    Text(
                        "直读原文件需要访问手机存储。源文件继续从原路径读取，请在系统设置中允许文件访问。授权后会自动继续选取。",
                        color = scheme.onSurfaceVariant,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                storageSettingsLauncher.launch(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }.recoverCatching {
                                storageSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }.onFailure {
                                showStoragePermission = false
                                pendingPickTab = null
                                Toast.makeText(context, "无法打开权限设置页，请在系统设置中开启文件访问权限", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            storagePermissionsLauncher.launch(
                                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                            )
                        }
                    }) { Text("去授权") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showStoragePermission = false
                        pendingPickTab = null
                    }) { Text("取消") }
                },
            )
        }
    }

    pendingZip?.let { imported ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = {
                    pendingZip = null
                    importScope.launch(Dispatchers.IO) { runCatching { localImporter.discard(imported.root) } }
                },
                containerColor = scheme.surface,
                title = { Text("选择压缩包里的配置", color = scheme.onSurface) },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        imported.candidates.forEach { cfg ->
                            TextButton(
                                onClick = {
                                    pendingZip = null
                                    runImport {
                                        val valid = localImporter.validateSelection(cfg)
                                        withContext(Dispatchers.Main) {
                                            saveImported(valid.name, valid.api, "压缩包接口已导入并切换")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(cfg.relativePath) }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = {
                        pendingZip = null
                        importScope.launch(Dispatchers.IO) { runCatching { localImporter.discard(imported.root) } }
                    }) { Text("取消") }
                },
            )
        }
    }

    importError?.let { message ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { importError = null },
                containerColor = scheme.surface,
                title = { Text("导入失败", color = scheme.onSurface) },
                text = { Text(message, color = scheme.onSurfaceVariant) },
                confirmButton = {
                    Row {
                        if (message.contains("所有文件访问权限") || message.contains("存储权限")) {
                            TextButton(onClick = {
                                importError = null
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                                }.recoverCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                }
                            }) { Text("去授权") }
                        }
                        TextButton(onClick = { importError = null }) { Text("知道了") }
                    }
                },
            )
        }
    }

    deleting?.let { line ->
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = scheme.surface,
            title = { Text("删除接口", color = scheme.onSurface) },
            text = { Text("确定要删除接口\"${line.name}\"吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        vm.remove(line, activity) {
                            onApplied()
                            Toast.makeText(context, "已删除接口", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("删除", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
        }
    }

    cacheSettings?.let { line ->
        val duration = NodeJsApiStore.cacheDurationMinutes(line.url)
        var pending by remember(line.url) { mutableIntStateOf(duration) }
        val options = remember {
            listOf(
                0 to "不缓存",
                5 to "5 分钟",
                15 to "15 分钟",
                30 to "30 分钟",
                60 to "1 小时",
                360 to "6 小时",
                1440 to "1 天",
            )
        }
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        val sheetColor = if (scheme.background.luminance() < 0.5f) scheme.surface else Color.White
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val maxSheetHeight = com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.5f, 0.78f) - 64.dp
        ModalBottomSheet(
            onDismissRequest = { cacheSettings = null },
            sheetState = sheetState,
            containerColor = sheetColor,
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Text(
                        "Node.js 缓存",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "启动时复用 index.js 与远程 MD5 校验结果",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                ) {
                    SettingsChoices(
                        options = options,
                        selected = pending,
                        onSelect = { pending = it },
                        columns = 4,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        nodeCacheHint(pending),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            cacheSettings = null
                            clearingCache = line
                        },
                    ) {
                        Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp), tint = scheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("清空缓存", fontSize = 13.sp, color = scheme.error)
                    }
                    Spacer(Modifier.weight(1f))
                    SettingsPrimaryButton(
                        text = "完成",
                        onClick = {
                            NodeJsApiStore.setCacheDurationMinutes(line.url, pending)
                            cacheSettings = null
                            Toast.makeText(context, "Node.js 缓存设置已保存", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.width(120.dp),
                    )
                }
            }
        }
        }
    }
    clearingCache?.let { line ->
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { clearingCache = null },
            title = { Text("清空 Node.js 缓存？") },
            text = { Text("将删除当前接口缓存目录内的全部文件，包括接口自行保存的 JSON 数据。此操作不可恢复。") },
            confirmButton = { TextButton(onClick = {
                clearingCache = null
                vm.clearNodeCache(line, activity, onFailed = {
                    Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                }) {
                    Toast.makeText(context, "已清空当前接口缓存", Toast.LENGTH_SHORT).show()
                }
            }) { Text("清空", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { clearingCache = null }) { Text("取消") } },
        )
        }
    }
    if (status is ApiStatus.Loading) {
        val loading = status as ApiStatus.Loading
        val nodeStep = nodeState.step
        val stepText = if (
            (nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Preparing ||
                nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Starting) &&
            nodeStep.isNotBlank()
        ) nodeStep else loading.step
        com.github.tvbox.osc.mobile.ui.node.NodeLoadingDialog(stepText)
    }

    failMessage?.let { message ->
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = {
                    failMessage = null
                    vm.refresh()
                },
                containerColor = scheme.surface,
                title = { Text("切换失败", color = scheme.onSurface) },
                text = {
                    Column(
                        Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(message, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = lines.firstOrNull { it.url == (failedUrl ?: activeUrl) }
                            failMessage = null
                            if (target != null) {
                                vm.apply(target, activity, force = true) {
                                    onApplied()
                                    Toast.makeText(context, "已切换到\"${target.name}\"", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        Text("重试", color = scheme.primary)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        failMessage = null
                        vm.refresh()
                    }) { Text("关闭") }
                },
            )
        }
    }
    // 深测页是盖在接口配置页上的整页浮层（不是独立导航目的地）：手势/返回键
    // 必须先关深测回接口配置页（tab 与滚动位置都在原页保留、测试不中断），
    // 再返回才由导航栈回设置页。没这行时系统返回直接 pop 掉整个接口配置页。
    BackHandler(enabled = deepLine != null) { deepLine = null }
    deepLine?.let { line ->
        Box(Modifier.fillMaxSize().background(scheme.surface)) {
            ApiDeepTestPage(
                line = line,
                result = testResults[line.url],
                testing = deepTestingUrl == line.url || testingTab != null,
                onBack = { deepLine = null },
                onRetestFailed = { ApiTestController.deepTest(line, activeUrl, onlyFailed = true) },
                onSwitchSite = { site ->
                    fun goSite() {
                        val bean = ApiConfig.get().sourceBeanList.firstOrNull { it.key == site.key }
                        if (bean != null) {
                            ApiConfig.get().setSourceBean(bean)
                            Hawk.put(HawkConfig.HOME_API, site.key)
                        }
                        deepLine = null
                        onApplied()
                        Toast.makeText(context, "已切到站源\"${site.name}\"", Toast.LENGTH_SHORT).show()
                    }
                    if (line.url == activeUrl) {
                        goSite()
                    } else {
                        vm.apply(line, activity) { goSite() }
                    }
                },
            )
        }
    }
}

@Composable
private fun ApiConfigCard(
    line: ApiLine,
    current: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onNodeCacheSettings: () -> Unit,
    testResult: LineTestResult? = null,
    onTestBadge: () -> Unit = {},
    modifier: Modifier = Modifier,
    dragHandle: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val aggregate = LocalScriptSourceStore.isAggregate(line.url)
    SettingsSurface(
        selected = current,
        onClick = onSelect,
        modifier = modifier.padding(bottom = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconTile(
                icon = when {
                    aggregate -> Icons.Rounded.Code
                    line.isNode -> Icons.Rounded.Hub
                    else -> Icons.Rounded.Link
                },
                color = when {
                    aggregate -> SettingsTint.Purple
                    line.isNode -> SettingsTint.Green
                    else -> SettingsTint.Blue
                },
                size = 38.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = line.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (current) {
                        Spacer(Modifier.width(8.dp))
                        SettingsBadge("当前使用")
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        aggregate -> "本地 py/js 与自定义站源"
                        line.isNode -> "Node.js 接口 · " + line.displayUrl
                        else -> line.displayUrl
                    },
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                ApiTestBadge(testResult, line.category, onTestBadge)
            }
            Box(Modifier.padding(horizontal = 4.dp)) { dragHandle() }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多操作", tint = scheme.onSurfaceVariant)
                }
                BaseThemeOverlay {
                    val scheme = MaterialTheme.colorScheme
                    DropdownMenu(
                        expanded = menu,
                        onDismissRequest = { menu = false },
                        containerColor = scheme.surfaceContainerHigh,
                    ) {
                        if (line.isNode) DropdownMenuItem(
                            text = { Text("Node.js 缓存设置", color = scheme.onSurface) },
                            leadingIcon = { Icon(Icons.Rounded.Cached, null, tint = scheme.onSurfaceVariant) },
                            onClick = { menu = false; onNodeCacheSettings() },
                        )
                        DropdownMenuItem(
                            text = { Text("深测站源", color = scheme.onSurface) },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, tint = scheme.onSurfaceVariant) },
                            onClick = { menu = false; onTestBadge() },
                        )
                        DropdownMenuItem(
                            text = { Text("编辑", color = scheme.onSurface) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = scheme.onSurfaceVariant) },
                            onClick = { menu = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text("复制链接", color = scheme.onSurface) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = scheme.onSurfaceVariant) },
                            onClick = { menu = false; onCopy() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = scheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = scheme.error) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

private fun nodeCacheHint(minutes: Int): String = when (minutes) {
    0 -> "每次启动都会检查远程 MD5，最稳，但启动稍慢。"
    5 -> "5 分钟内复用本地缓存，重启较快。"
    15 -> "推荐：启动快，15 分钟后重新校验远程 MD5。"
    30 -> "30 分钟内复用本地缓存，兼顾启动速度和更新。"
    60 -> "1 小时内复用，启动很快，接口更新最多延迟 1 小时。"
    360 -> "6 小时内复用，启动最快，接口更新可能延迟。"
    else -> "1 天内复用，启动最快，接口更新可能延迟 1 天。"
}

