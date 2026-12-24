package com.github.tvbox.osc.mobile.cache

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.StatFs
import com.github.tvbox.osc.mobile.data.HomeSnapshotStore
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbMatcher
import com.github.tvbox.osc.mobile.tmdb.TmdbResponseCache
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwTmdbArtStore
import com.github.tvbox.osc.mobile.ui.player.NextEpisodePrecacheBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import xyz.doikki.videoplayer.exo.ImdbTrailerMediaCache

/** 存储页里的一类缓存。受保护的是用户数据，不进「全部清理」，只在对应页面里管理 */
enum class CacheKind(val protected: Boolean = false) {
    Image, Tmdb, Home, Spider, Network, Temp,
    NodeData(protected = true),
    Wallpaper(protected = true),
}

/**
 * [bytes] 当前占用；[items] 条目数（-1 表示数不清，比如目录里混着各种文件）；
 * [reclaimable] 智能清理能放心删的部分（过期资料、下载残留），删了不影响任何正在用的内容。
 */
class CacheCategory(val kind: CacheKind, val bytes: Long, val items: Int, val reclaimable: Long)

class CacheReport(
    val categories: List<CacheCategory>,
    val deviceFree: Long,
    val deviceTotal: Long,
    /** 图片缓存这次进程实际生效的上限 */
    val imageMaxBytes: Long,
    val scannedAt: Long,
) {
    val total: Long get() = categories.sumOf { it.bytes }
    val clearable: Long get() = categories.filter { !it.kind.protected }.sumOf { it.bytes }
    val protectedBytes: Long get() = categories.filter { it.kind.protected }.sumOf { it.bytes }
    val reclaimable: Long get() = categories.sumOf { it.reclaimable }
    fun of(kind: CacheKind): CacheCategory? = categories.firstOrNull { it.kind == kind }
}

/** 清理结果：[reloadHome] 为真时爬虫包没了，首页要按接口重新加载 */
class CleanResult(val freed: Long, val reloadHome: Boolean)

/**
 * 所有缓存的总账：哪个目录归哪一类、怎么清、每天的自动维护。
 * 只在后台线程做文件操作；内存里的缓存（爬虫实例、Coil 内存层）在清的时候顺手放掉。
 */
object CacheCenter {

    private const val DAY = 24L * 60 * 60 * 1000
    private const val SNAPSHOT_STALE_MS = 14 * DAY

    private val spiderCacheDirs = setOf("jar", "py", "catvod_jsapi", "jsfile")
    private val networkCacheDirs = setOf("dohcache", "WebView", "org.chromium.android_webview")
    private const val COIL_DIR = "coil3_disk_cache"
    /** 主题缩略图：会重新生成，但生成要时间，智能清理不动它 */
    private const val THUMBS_DIR = "rfw_thumbs"

    @Volatile private var installed = false

    /** 界面起来时调一次：内存吃紧时放掉缓存的内存层；轮播素材提前读进内存 */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                // 系统开始回收后台进程（BACKGROUND=40）：内存层随时能从磁盘重建，先让出来
                if (level >= 40) {
                    TmdbResponseCache.dropMemory()
                    NextEpisodePrecacheBridge.evictAllUnused(app)
                }
            }
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                TmdbResponseCache.dropMemory()
                NextEpisodePrecacheBridge.evictAllUnused(app)
            }
        })
        RfwTmdbArtStore.prewarm()
    }

    suspend fun scan(context: Context): CacheReport = withContext(Dispatchers.IO) {
        val cacheDir = context.cacheDir
        val filesDir = context.filesDir
        var spider = 0L
        var network = 0L
        var temp = 0L
        var tempReclaimable = 0L
        var tempItems = 0
        cacheDir.listFiles().orEmpty().forEach { file ->
            when {
                file.name == COIL_DIR -> Unit
                file.name == NextEpisodePrecacheBridge.DIRECTORY -> {
                    val (preloadBytes, preloadItems) = NextEpisodePrecacheBridge.usage(context)
                    temp += preloadBytes
                    tempItems += preloadItems.coerceAtLeast(if (preloadBytes > 0L) 1 else 0)
                    tempReclaimable += preloadBytes
                }
                file.name in spiderCacheDirs -> spider += sizeOf(file)
                file.name in networkCacheDirs -> network += sizeOf(file)
                else -> {
                    val size = sizeOf(file)
                    temp += size
                    tempItems++
                    if (file.name != THUMBS_DIR) tempReclaimable += size
                }
            }
        }
        context.externalCacheDir?.listFiles().orEmpty().forEach { file ->
            if (file.name.startsWith("qjscache_")) {
                spider += sizeOf(file)
            } else {
                val size = sizeOf(file)
                temp += size
                tempItems++
                tempReclaimable += size
            }
        }
        spider += sizeOf(File(filesDir, "csp"))

        val loader = runCatching { coil3.SingletonImageLoader.get(context) }.getOrNull()
        val disk = loader?.diskCache
        val imageBytes = runCatching { disk?.size }.getOrNull() ?: sizeOf(File(cacheDir, COIL_DIR))
        val imageItems = runCatching {
            File(cacheDir, COIL_DIR).listFiles { f -> f.name.endsWith(".1") }?.size
        }.getOrNull() ?: -1

        val tmdb = TmdbResponseCache.usage()
        val (trailerBytes, trailerItems) = trailerMediaUsage(context)
        val artFile = KpCacheDirs.tmdbArt(context)
        val (homeBytes, homeItems, homeStale) = HomeSnapshotStore.usage(SNAPSHOT_STALE_MS)

        val stat = runCatching { StatFs(filesDir.absolutePath) }.getOrNull()
        CacheReport(
            categories = listOf(
                CacheCategory(CacheKind.Image, imageBytes, imageItems, 0L),
                CacheCategory(
                    CacheKind.Tmdb, tmdb.bytes + artFile.length() + trailerBytes,
                    tmdb.files + RfwTmdbArtStore.count() + trailerItems, tmdb.expiredBytes,
                ),
                CacheCategory(CacheKind.Home, homeBytes, homeItems, homeStale),
                CacheCategory(CacheKind.Spider, spider, -1, 0L),
                CacheCategory(CacheKind.Network, network, -1, 0L),
                CacheCategory(CacheKind.Temp, temp, tempItems, tempReclaimable),
                CacheCategory(CacheKind.NodeData, sizeOf(File(filesDir, "nodejs_cache")), -1, 0L),
                CacheCategory(CacheKind.Wallpaper, sizeOf(File(filesDir, "wallpaper_cache")), -1, 0L),
            ),
            deviceFree = stat?.availableBytes ?: 0L,
            deviceTotal = stat?.totalBytes ?: 0L,
            imageMaxBytes = runCatching { disk?.maxSize }.getOrNull() ?: 0L,
            scannedAt = System.currentTimeMillis(),
        )
    }

    /**
     * 清理指定类别；受保护的类别会被忽略。
     * [includeMatches] 连 TMDB 匹配记录一起清（清了以后列表要重新刮削）。
     */
    suspend fun clear(context: Context, kinds: Set<CacheKind>, includeMatches: Boolean = false): CleanResult {
        val wanted = kinds.filterNot { it.protected }.toSet()
        var reload = false
        val freed = withContext(Dispatchers.IO) {
            var freed = 0L
            for (kind in wanted) {
                freed += when (kind) {
                    CacheKind.Image -> clearImages(context)
                    CacheKind.Tmdb -> {
                        val before = TmdbResponseCache.usage().bytes + KpCacheDirs.tmdbArt(context).length()
                        TmdbResponseCache.clear()
                        RfwTmdbArtStore.clear()
                        TmdbMatcher.clearCache()
                        if (includeMatches) {
                            TmdbStore.clearSavedMatches()
                            TmdbAutoScraper.reset()
                        }
                        before + clearTrailerMedia(context)
                    }
                    CacheKind.Home -> {
                        val before = HomeSnapshotStore.usage(0L).first
                        HomeSnapshotStore.clear()
                        before
                    }
                    CacheKind.Spider -> {
                        reload = true
                        val before = spiderBytes(context)
                        com.github.tvbox.osc.util.FileUtils.clearSpiderCacheFiles()
                        deleteChildren(File(context.cacheDir, "jsfile"))
                        (before - spiderBytes(context)).coerceAtLeast(0L)
                    }
                    CacheKind.Network -> {
                        var bytes = deleteChildren(File(context.cacheDir, "dohcache"))
                        // WebView 正在用的数据库不碰，只删 HTTP 缓存和编译缓存
                        listOf("WebView/Default/HTTP Cache", "WebView/Default/Code Cache", "org.chromium.android_webview")
                            .forEach { bytes += deleteChildren(File(context.cacheDir, it)) }
                        bytes
                    }
                    CacheKind.Temp -> clearTemp(context, keepThumbs = false)
                    CacheKind.NodeData, CacheKind.Wallpaper -> 0L
                }
            }
            freed
        }
        if (reload) {
            // 光删文件不够：内存里的 spider 和已编译的包还活着
            runCatching { com.github.tvbox.osc.api.ApiConfig.get().clearSpiderCache() }
            runCatching { com.github.tvbox.osc.viewmodel.SourceViewModel.clearRuntimeCache() }
        }
        return CleanResult(freed, reload)
    }

    /** 智能清理：过期的 TMDB 资料、两周没用的首页快照、下载和备份残留。正在用的内容一律不动 */
    suspend fun smartClean(context: Context): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        freed += runCatching { TmdbResponseCache.trim() }.getOrDefault(0L)
        freed += runCatching { HomeSnapshotStore.trim(SNAPSHOT_STALE_MS) }.getOrDefault(0L)
        freed += runCatching { clearTemp(context, keepThumbs = true) }.getOrDefault(0L)
        freed
    }

    /** 每天最多一次，悄悄做智能清理 */
    suspend fun maintainIfDue(context: Context) {
        if (!CachePrefs.autoMaintain) return
        val now = System.currentTimeMillis()
        if (now - CachePrefs.lastMaintainAt in 0 until DAY) return
        CachePrefs.lastMaintainAt = now
        val freed = runCatching { smartClean(context) }.getOrDefault(0L)
        android.util.Log.i("CacheCenter", "daily maintenance freed ${freed shr 10} KB")
    }

    private fun trailerMediaUsage(context: Context): Pair<Long, Int> {
        val usage = ImdbTrailerMediaCache.usage(context)
        return usage.bytes to usage.items
    }

    private fun clearTrailerMedia(context: Context): Long = ImdbTrailerMediaCache.clear(context)

    private fun clearImages(context: Context): Long {
        val loader = runCatching { coil3.SingletonImageLoader.get(context) }.getOrNull()
        runCatching { loader?.memoryCache?.clear() }
        val disk = loader?.diskCache
        if (disk == null) return deleteChildren(File(context.cacheDir, COIL_DIR))
        val before = runCatching { disk.size }.getOrDefault(0L)
        runCatching { disk.clear() }
        return before
    }

    private fun clearTemp(context: Context, keepThumbs: Boolean): Long {
        var freed = 0L
        context.cacheDir.listFiles().orEmpty().forEach { file ->
            val name = file.name
            if (name == COIL_DIR || name in spiderCacheDirs || name in networkCacheDirs) return@forEach
            if (name == NextEpisodePrecacheBridge.DIRECTORY) {
                freed += NextEpisodePrecacheBridge.clear(context)
                return@forEach
            }
            if (keepThumbs && name == THUMBS_DIR) return@forEach
            freed += deleteTree(file)
        }
        context.externalCacheDir?.listFiles().orEmpty().forEach { file ->
            if (!file.name.startsWith("qjscache_")) freed += deleteTree(file)
        }
        return freed
    }

    private fun spiderBytes(context: Context): Long {
        var bytes = sizeOf(File(context.filesDir, "csp"))
        spiderCacheDirs.forEach { bytes += sizeOf(File(context.cacheDir, it)) }
        context.externalCacheDir?.listFiles { f -> f.name.startsWith("qjscache_") }?.forEach { bytes += sizeOf(it) }
        return bytes
    }

    private fun sizeOf(file: File): Long = when {
        !file.exists() -> 0L
        file.isFile -> file.length()
        else -> runCatching { file.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
    }

    private fun deleteChildren(dir: File): Long {
        var freed = 0L
        dir.listFiles()?.forEach { freed += deleteTree(it) }
        return freed
    }

    private fun deleteTree(file: File): Long {
        val size = sizeOf(file)
        return if (file.deleteRecursively()) size else size - sizeOf(file)
    }
}
