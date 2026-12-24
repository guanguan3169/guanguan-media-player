package com.github.tvbox.osc.mobile.ext.webpages

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPagesScreen(bottomPadding: Dp) {
    var address by remember { mutableStateOf("https://www.baidu.com") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun load(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val url = when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.contains('.') && !value.contains(' ') -> "https://$value"
            else -> "https://www.baidu.com/s?wd=" + java.net.URLEncoder.encode(value, "UTF-8")
        }
        address = url
        webView?.loadUrl(url)
    }

    Column(Modifier.fillMaxSize().padding(bottom = bottomPadding)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) { Text("后退") }
            TextButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) { Text("前进") }
            TextButton(onClick = { webView?.reload() }) { Text("刷新") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("网址或搜索") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { load(address) }),
            )
            Button(onClick = { load(address) }, modifier = Modifier.padding(start = 8.dp)) { Text("打开") }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(top = 6.dp),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) address = url
                        }
                    }
                    webChromeClient = WebChromeClient()
                    webView = this
                    loadUrl(address)
                }
            },
        )
    }
}
