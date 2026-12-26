package com.github.tvbox.osc.mobile

import android.graphics.Color
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import com.github.tvbox.osc.mobile.bootstrap.StartupFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.plugins.BuiltinMobileUiPlugin
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.base.MediaInfoProvider
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import com.github.tvbox.osc.util.AppManager
import com.google.gson.JsonObject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * spider 的弹幕自动匹配（wexautodanmu）通过本地代理的 /media 接口反向查询
 * 壳子当前播放的片名/集数。
 * 不实现 MediaInfoProvider、不注册 AppManager，接口的弹幕匹配就拿不到
 * 上下文、永远返回空。
 */
class MainActivity : ComponentActivity(), MediaInfoProvider, me.jessyan.autosize.internal.CancelAdapt {

    private var uiPlugin: BuiltinMobileUiPlugin? = null
    private var registeredWithAppManager = false

    private val saveReport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val failure = ReleaseIntegrity.startupFailure
        if (uri != null && failure != null) exportStartupReport(failure, uri)
    }

    private fun exportStartupReport(failure: StartupFailure, destination: Uri?) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val report = failure.report(this@MainActivity)
                    if (destination != null) {
                        val out = contentResolver.openOutputStream(destination, "wt") ?: error("无法打开目标文件")
                        out.bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                        null
                    } else {
                        val dir = File(cacheDir, "diagnostics_share")
                        check(dir.isDirectory || dir.mkdirs()) { "无法创建报告目录" }
                        File(dir, failure.filename).apply { writeText(report) }
                    }
                }
                if (file == null) Toast.makeText(this@MainActivity, "诊断报告已保存", Toast.LENGTH_SHORT).show()
                else {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("诊断报告", uri) }
                    startActivity(Intent.createChooser(send, "发送启动诊断报告"))
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) { Toast.makeText(this@MainActivity, "导出失败：${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun showStartupFailure(failure: StartupFailure) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; setTextIsSelectable(true); column.addView(this) }
        fun action(title: String, click: () -> Unit) = Button(this).apply { text = title; setOnClickListener { click() }; column.addView(this) }
        label(failure.message, 21f)
        label("失败阶段：${failure.stage}\n${failure.error.javaClass.simpleName}：${failure.reason.take(600)}", 16f)
        label("请把诊断报告发给开发者，里面包含设备、插件版本和完整异常堆栈。", 14f)
        action("分享诊断报告") { exportStartupReport(failure, null) }
        action("保存报告到文件") { saveReport.launch(failure.filename) }
        val scroll = ScrollView(this).apply { addView(column) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        setContentView(scroll)
    }

    private fun showCrashLog(log: String) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; setTextIsSelectable(true); column.addView(this) }
        fun action(title: String, click: () -> Unit) = Button(this).apply { text = title; setOnClickListener { click() }; column.addView(this) }
        label("上次启动崩溃", 21f)
        label("复制下面的日志发给开发者，然后点继续进入。", 14f)
        action("复制崩溃日志") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("崩溃日志", log))
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        }
        action("清除并继续进入") {
            com.github.tvbox.osc.mobile.bootstrap.CrashLog.clear(this)
            recreate()
        }
        label(log.take(6000), 12f)
        setContentView(ScrollView(this).apply { addView(column) })
    }

    companion object {
        data class PushRequest(val id: Long, val content: String)

        private val pushSequence = AtomicLong()
        private val _pendingPush = MutableStateFlow<PushRequest?>(null)
        val pendingPush = _pendingPush.asStateFlow()

        /** 保留最新推送，等界面回到前台且接口初始化完成再消费。 */
        fun enqueuePush(content: String?) {
            val value = content?.trim().orEmpty()
            if (value.isNotEmpty()) _pendingPush.value = PushRequest(pushSequence.incrementAndGet(), value)
        }

        fun consumePush(request: PushRequest) {
            _pendingPush.compareAndSet(request, null)
        }

        private val _externalScriptUris = MutableSharedFlow<List<Uri>>(
            replay = 1,
            extraBufferCapacity = 8,
        )
        val externalScriptUris = _externalScriptUris.asSharedFlow()
    }

    /** Compose 的虚拟详情页承接 TV 独立 DetailActivity 的 finish 语义。 */
    internal var onSpiderFinish: (() -> Boolean)? = null

    /**
     * 主题字号倍率写进资源配置，弹窗/底部面板等独立窗口也能吃到。
     *
     * 密度：core 带进来的 AutoSize（TV 端屏幕适配用）会把「当前屏宽」硬换算成 360dp，横屏启动或
     * 转屏后回到前台时整屏只剩 360dp 宽、控件放大好几倍。移动端实现
     * [me.jessyan.autosize.internal.CancelAdapt] 退出 AutoSize，密度改由 Compose 根节点按短边计算
     * （见 KoreplayTheme 的 adaptiveDensity），转屏、折叠屏展开都实时跟随。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        if (ReleaseIntegrity.failure != null) return
        val factor = BuiltinMobileUiPlugin().fontScale()
        if (factor != 1f) {
            applyOverrideConfiguration(
                Configuration().apply { fontScale = newBase.resources.configuration.fontScale * factor },
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        ReleaseIntegrity.startupFailure?.let {
            showStartupFailure(it)
            return
        }
        com.github.tvbox.osc.mobile.bootstrap.CrashLog.previous(this)?.let { log ->
            showCrashLog(log)
            return
        }
        // Every cold launch checks the user-configured source; foreground resumes are throttled.
        com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.init(this)
        if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG && intent?.getBooleanExtra("debug_skip_star_startup", false) == true) {
            com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession()
        }
        val importsScript = publishExternalScriptIntent(intent)
        if (savedInstanceState == null && !importsScript) publishExternalPushIntent(intent)
        // Compose installs its own callbacks after this one. This callback is the
        // fallback for a back press at the root screen, where finishing is valid.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishFromUserBack()
            }
        })
        // /media 等本地代理回调靠 AppManager.currentActivity() 找到宿主 Activity
        AppManager.getInstance().addActivity(this)
        registeredWithAppManager = true
        // 界面为本体内置，直接挂载；挂载失败显形报错，不静默白屏
        uiPlugin = runCatching { BuiltinMobileUiPlugin().also { it.mount(this) } }
            .onFailure { error ->
                android.util.Log.e("MainActivity", "ui mount failed", error)
                setContentView(TextView(this).apply {
                    text = "界面加载失败：${error.javaClass.simpleName}：${error.message}"
                    textSize = 16f
                    setPadding(48, 96, 48, 48)
                })
            }
            .getOrNull()
        // 冷启动时被回调链接拉起（授权期间 App 被系统回收），扩展加载完再分发
        if (savedInstanceState == null) dispatchDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (dispatchDeepLink(intent)) return
        val importsScript = publishExternalScriptIntent(intent)
        if (!importsScript) publishExternalPushIntent(intent)
    }

    /** 已验证的 HTTPS 授权链接先转为内部路由，再交给登记了该 host 的扩展。 */
    private fun dispatchDeepLink(intent: Intent?): Boolean {
        val raw = intent?.dataString ?: return false
        if (intent.action != Intent.ACTION_VIEW) return false
        val route = com.github.tvbox.osc.mobile.security.OAuthCallbackLinks.route(
            raw, com.github.tvbox.osc.mobile.extension.deepLinkScheme(this),
        ) ?: return false
        val uri = Uri.parse(route)
        val handled = runCatching { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.dispatchDeepLink(uri) }
            .getOrDefault(false)
        if (!handled) android.util.Log.w("MainActivity", "no handler for deep link host=${uri.host}")
        return true
    }

    private fun publishExternalPushIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.substringBefore(';') == "text/plain") {
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                        ?.takeIf { it.isNotBlank() }
                        ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    enqueuePush(text)
                }
            }
            Intent.ACTION_VIEW -> {
                if (intent.data?.scheme.equals("push", ignoreCase = true)) enqueuePush(intent.dataString)
            }
            com.github.tvbox.osc.event.Actions.PUSH -> enqueuePush(intent.getStringExtra("url"))
        }
    }

    /**
     * 外部应用打开/分享文件（微信、QQ 收到的 py/js 等）：content URI 路径不带
     * 扩展名、MIME 常是 application/octet-stream，不能按路径后缀过滤，否则
     * 文件根本进不来。只要是 content/file 文件型 intent 就交给导入器按
     * 显示文件名分流（py/js 进单文件导入，json/txt/zip 进常规接口）。
     * 纯文本分享（无文件 URI）仍走推送，不在这里拦截。
     */
    private fun publishExternalScriptIntent(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_SEND &&
            intent.action != Intent.ACTION_SEND_MULTIPLE
        ) return false
        val uris = ArrayList<Uri>()
        fun consider(uri: Uri?) {
            if (uri != null && (uri.scheme == "content" || uri.scheme == "file")) uris += uri
        }
        consider(intent.data)
        consider(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach(::consider)
        val clipData: ClipData? = intent.clipData
        if (clipData != null) {
            for (index in 0 until clipData.itemCount) consider(clipData.getItemAt(index).uri)
        }
        if (uris.isNotEmpty()) _externalScriptUris.tryEmit(uris.distinct())
        return uris.isNotEmpty()
    }

    /** 自动画中画（Android 12 以下）：回桌面、切应用时进入小窗 */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        uiPlugin?.onUserLeave(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        uiPlugin?.onPictureInPicture(isInPictureInPictureMode)
    }

    override fun onDestroy() {
        onSpiderFinish = null
        uiPlugin?.unmount(this)
        uiPlugin = null
        if (registeredWithAppManager) AppManager.getInstance().finishActivity(this)
        super.onDestroy()
    }

    /** 配置类 spider 会先关闭详情宿主，再在首页显示弹窗。 */
    override fun finish() {
        if (ReleaseIntegrity.startupFailure != null) {
            super.finish()
            return
        }
        runOnUiThread {
            if (onSpiderFinish?.invoke() == true) {
                android.util.Log.i("MobileVodClick", "finish=consumed-by-virtual-detail")
            } else {
                // 唯一 Activity 不能像 TV 的独立 DetailActivity 那样直接销毁。
                android.util.Log.w("MainActivity", "Blocked unexpected finish() call without virtual detail")
            }
        }
    }

    internal fun finishFromUserBack() {
        super.finish()
    }

    override fun getMediaInfo(): JsonObject = runCatching {
        val info = JsonObject()
        val vodInfo = App.getInstance().vodInfo
        info.addProperty("state", 3)
        info.addProperty("title", vodInfo?.name.orEmpty())
        val series = vodInfo?.seriesMap?.get(vodInfo.playFlag)
            ?.firstOrNull { it.selected }
            ?: vodInfo?.seriesMap?.values?.firstOrNull()?.firstOrNull()
        info.addProperty("artist", series?.name.orEmpty())
        info.addProperty("artwork", vodInfo?.pic.orEmpty())
        info
    }.getOrDefault(JsonObject())
}
