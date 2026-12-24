package com.github.tvbox.osc.mobile.ext.webpages

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URLDecoder

private data class WebPageItem(val title: String, val url: String)

private object WebPageStore {
    private const val PREF = "webpages_personal"
    private const val KEY = "pages"
    fun load(context: Context): List<WebPageItem> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        return raw.lineSequence().filter { it.isNotBlank() }.mapNotNull {
            val p = it.split("\t", limit = 2)
            if (p.size == 2) WebPageItem(p[0], p[1]) else null
        }.toList()
    }
    fun save(context: Context, pages: List<WebPageItem>) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, pages.joinToString("\n") { "${it.title.replace("\t"," ")}\t${it.url}" }).apply()
    }
}

private fun normalizeUrl(raw: String): String {
    val v = raw.trim()
    return when {
        v.startsWith("http://") || v.startsWith("https://") -> v
        v.contains("://") -> v
        v.contains('.') && !v.contains(' ') -> "https://$v"
        else -> "https://www.baidu.com/s?wd=" + java.net.URLEncoder.encode(v, "UTF-8")
    }
}

private fun titleOf(url: String): String = runCatching {
    Uri.parse(url).host ?: url
}.getOrDefault(url)

private fun openExternal(context: Context, url: String): Boolean {
    return try {
        val intent = if (url.startsWith("intent://")) {
            Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        // intent:// 带 fallback 时尝试浏览器兜底
        val fallback = runCatching {
            val i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            i.getStringExtra("browser_fallback_url")
        }.getOrNull()
        if (!fallback.isNullOrBlank()) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallback)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onSuccess { return true }
        }
        Toast.makeText(context, "未安装能打开此链接的应用", Toast.LENGTH_SHORT).show()
        false
    } catch (e: Exception) {
        Toast.makeText(context, "无法打开此链接", Toast.LENGTH_SHORT).show()
        false
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPagesScreen(bottomPadding: Dp) {
    val context = LocalContext.current
    var pages by remember { mutableStateOf(WebPageStore.load(context)) }
    var current by remember { mutableStateOf<WebPageItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    var showSwitcher by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageTitle by remember { mutableStateOf("") }

    fun persist(list: List<WebPageItem>) { pages = list; WebPageStore.save(context, list) }
    fun open(page: WebPageItem) {
        val url = normalizeUrl(page.url)
        if (!url.startsWith("http://") && !url.startsWith("https://")) { openExternal(context, url); return }
        current = page.copy(url = url); pageTitle = page.title; fullscreen = false
        webView?.loadUrl(url)
    }

    Column(Modifier.fillMaxSize().padding(bottom = if (fullscreen) 0.dp else bottomPadding)) {
        if (!fullscreen) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Language, null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(12.dp))
                Box {
                    Row(
                        Modifier.combinedClickable(onClick = { showSwitcher = true }, onLongClick = {}),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            current?.title?.ifBlank { "网页" } ?: "网页",
                            fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                        Icon(Icons.Rounded.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = showSwitcher, onDismissRequest = { showSwitcher = false }) {
                        DropdownMenuItem(text = { Text("网页列表") }, onClick = {
                            showSwitcher = false; current = null
                        }, leadingIcon = { Icon(Icons.Rounded.List, null) })
                        pages.forEach { p ->
                            DropdownMenuItem(text = { Text(p.title, maxLines = 1) }, onClick = {
                                showSwitcher = false; open(p)
                            })
                        }
                        DropdownMenuItem(text = { Text("添加网页") }, onClick = {
                            showSwitcher = false; editIndex = null; showAdd = true
                        }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
                    }
                }
                Spacer(Modifier.weight(1f))
                if (current != null) {
                    IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "后退")
                    }
                    IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "前进")
                    }
                }
                IconButton(onClick = { webView?.reload() }) { Icon(Icons.Rounded.Refresh, "刷新") }
                IconButton(onClick = { fullscreen = true }) { Icon(Icons.Rounded.Fullscreen, "全屏") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }

        val cur = current
        if (cur == null) {
            if (pages.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(96.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Language, null, Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("添加第一个网页", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text("支持单个链接，也可以每行粘贴一个。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                    Spacer(Modifier.height(28.dp))
                    Button(
                        onClick = { editIndex = null; showAdd = true },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.height(52.dp).widthIn(min = 200.dp),
                    ) {
                        Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp))
                        Text("添加网页", fontSize = 16.sp)
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(pages) { index, page ->
                        Card(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { open(page) },
                                onLongClick = { menuIndex = index },
                            ),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Language, null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(page.title, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(page.url, fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Box {
                                    IconButton(onClick = { menuIndex = index }) {
                                        Icon(Icons.Rounded.MoreVert, "更多")
                                    }
                                    DropdownMenu(expanded = menuIndex == index,
                                        onDismissRequest = { menuIndex = null }) {
                                        DropdownMenuItem(text = { Text("打开") }, onClick = {
                                            menuIndex = null; open(page)
                                        })
                                        DropdownMenuItem(text = { Text("编辑") }, onClick = {
                                            menuIndex = null; editIndex = index; showAdd = true
                                        })
                                        DropdownMenuItem(text = { Text("删除") }, onClick = {
                                            menuIndex = null
                                            persist(pages.filterIndexed { i, _ -> i != index })
                                        })
                                    }
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { editIndex = null; showAdd = true },
                            Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("添加网页") }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) pageTitle = title
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?, request: WebResourceRequest?,
                                ): Boolean {
                                    val url = request?.url?.toString() ?: return false
                                    if (url.startsWith("http://") || url.startsWith("https://") ||
                                        url.startsWith("about:") || url.startsWith("data:")) return false
                                    openExternal(ctx, url)
                                    return true
                                }
                                @Deprecated("deprecated")
                                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                    if (url.isNullOrBlank()) return false
                                    if (url.startsWith("http://") || url.startsWith("https://")) return false
                                    openExternal(ctx, url)
                                    return true
                                }
                            }
                            webView = this
                            loadUrl(cur.url)
                        }
                    },
                    update = { view ->
                        if (webView !== view) webView = view
                    },
                )
                if (fullscreen) {
                    IconButton(
                        onClick = { fullscreen = false },
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)),
                    ) { Icon(Icons.Rounded.FullscreenExit, "退出全屏") }
                }
            }
        }
    }

    if (showAdd) {
        val editing = editIndex?.let { pages.getOrNull(it) }
        var title by remember(showAdd, editIndex) { mutableStateOf(editing?.title ?: "") }
        var links by remember(showAdd, editIndex) { mutableStateOf(editing?.url ?: "") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(if (editing == null) "添加网页" else "编辑网页") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("名称（可空）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(links, { links = it },
                        label = { Text("链接，多个每行一个") },
                        placeholder = { Text("https://example.com") },
                        minLines = if (editing == null) 3 else 1,
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = links.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    if (urls.isEmpty()) { showAdd = false; return@TextButton }
                    if (editing != null && editIndex != null) {
                        val url = normalizeUrl(urls.first())
                        persist(pages.mapIndexed { i, p ->
                            if (i == editIndex) WebPageItem(title.ifBlank { titleOf(url) }, url) else p
                        })
                    } else {
                        val added = urls.map { raw ->
                            val url = normalizeUrl(raw)
                            WebPageItem(
                                if (urls.size == 1) title.ifBlank { titleOf(url) } else titleOf(url), url)
                        }
                        persist(pages + added)
                    }
                    showAdd = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } },
        )
    }
}
