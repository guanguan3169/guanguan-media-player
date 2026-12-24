package com.github.tvbox.osc.mobile.ui.tmdb

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.R
import java.io.IOException
import java.io.InputStream

/** 豆瓣官方翠绿圆角「豆」字徽标，尺寸与 IMDb / Trakt / TMDB 评分图标完全对齐。 */
@Composable
internal fun DoubanLogoBadge(size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF00B51D)),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = "豆",
            style = TextStyle(
                color = Color.White,
                fontSize = (size.value * 0.64f).sp,
                lineHeight = (size.value * 0.72f).sp,
                fontWeight = FontWeight.ExtraBold,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun rememberRatingMarks(): ImageBitmap? {
    val application = LocalContext.current.applicationContext
    val resources = application.resources
    val applicationAssets = application.assets
    return remember(resources, applicationAssets) {
        loadRatingMarks { resources.openRawResource(R.drawable.tmdb_rating_marks) }
            ?: loadRatingMarks { applicationAssets.open("tmdb-rating-marks.png") }
    }
}

/** Rating artwork is optional; missing or invalid assets must not interrupt composition. */
internal fun loadRatingMarks(open: () -> InputStream): ImageBitmap? = try {
    open().use { input ->
        BitmapFactory.decodeStream(input)?.let { bitmap ->
            if (bitmap.height > 0 && bitmap.width.toLong() >= bitmap.height.toLong() * 6) {
                bitmap.asImageBitmap()
            } else {
                bitmap.recycle()
                null
            }
        }
    }
} catch (_: IOException) {
    null
} catch (_: RuntimeException) {
    null
}
