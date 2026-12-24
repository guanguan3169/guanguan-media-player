package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailerSource
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailers
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper
import xyz.doikki.videoplayer.exo.ImdbTrailerMediaCache

internal fun usesTrailerMediaCache(): Boolean =
    Hawk.get<Int>(HawkConfig.PLAY_TYPE, 2) != 1

internal val ImdbTrailerSource.cacheOnly: Boolean get() = mimeType == ImdbTrailerMediaCache.OFFLINE_MP4_FORMAT

/** Resume the last manually watched clip, including partial caches, then prefer complete local clips. */
internal suspend fun List<ImdbTrailer>.preferredForPreview(context: Context): ImdbTrailer? = withContext(Dispatchers.IO) {
    val watched = firstOrNull()?.titleId?.let(TmdbStore::lastWatchedTrailer)
    firstOrNull { it.videoId == watched }?.let { return@withContext it }
    if (usesTrailerMediaCache()) {
        try {
            firstOrNull { ImdbTrailerMediaCache.completeSources(context, it.videoId).isNotEmpty() }
                ?.let { return@withContext it }
        } catch (failure: IllegalStateException) {
            Log.w("ImdbTrailerCache", "Unable to select cached trailer", failure)
        }
    }
    firstOrNull()
}

@Composable
internal fun rememberPreviewTrailer(trailers: List<ImdbTrailer>, enabled: Boolean): ImdbTrailer? {
    val context = LocalContext.current
    val allowed = enabled && TmdbStore.trailerAutoplayEnabled
    val clip by produceState<ImdbTrailer?>(null, context, trailers, allowed) {
        value = if (allowed) trailers.preferredForPreview(context) else null
    }
    return clip.takeIf { allowed }
}

internal suspend fun ImdbTrailer.playableSources(
    context: Context,
    allowCached: Boolean = true,
): List<ImdbTrailerSource> = withContext(Dispatchers.IO) {
    if (allowCached && !isDouban && usesTrailerMediaCache()) {
        val cached = try {
            ImdbTrailerMediaCache.completeSources(context, videoId)
        } catch (failure: IllegalStateException) {
            Log.w("ImdbTrailerCache", "Unable to open trailer cache", failure)
            emptyList()
        }
        if (cached.isNotEmpty()) return@withContext cached.map { url ->
            // PlayerSession can switch engines in-place. Keep its URL ordinary HTTPS; the
            // cache-only hint travels in TVBox-Format, which IJK strips before opening it.
            ImdbTrailerSource(url.substringBefore('#'), ImdbTrailerMediaCache.OFFLINE_MP4_FORMAT, null)
        }
    }
    ImdbTrailers.sources(this@playableSources).filter { it.url.isNotBlank() }
}

// The Exo source factory consumes this format hint. IJK removes it from its header map.
internal fun ImdbTrailerSource.playerHeaders(): MutableMap<String, String> = mutableMapOf<String, String>().apply {
    headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
    if (mimeType.isNotBlank()) put(ExoMediaSourceHelper.HEADER_FORMAT, mimeType)
}
