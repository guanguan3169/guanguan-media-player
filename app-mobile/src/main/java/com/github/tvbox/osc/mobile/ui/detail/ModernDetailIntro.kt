package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailTmdbInfo
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.modern.ModernPoster
import com.github.tvbox.osc.mobile.ui.modern.SkeletonBox
import com.github.tvbox.osc.mobile.ui.modern.modernClick
import com.github.tvbox.osc.mobile.ui.modern.modernPalette
import com.github.tvbox.osc.mobile.ui.modern.rememberShimmerBrush
import com.github.tvbox.osc.mobile.ui.theme.detailTitleFontSize

private val PosterW = 100.dp
private val PosterH = 142.dp

/**
 * 现代简介头：带投影的海报 + 片名（有 TMDB logo 用 logo）+ 元信息胶囊 + 备注 + 简介摘要 + 站源。
 * 普通、壁纸、沉浸三种背景共用一套，颜色全部取 [modernPalette]；点信息区展开详情面板（与经典相同）。
 */
@Composable
internal fun ModernIntroCard(
    info: DetailInfo,
    tmdb: DetailTmdbInfo?,
    loading: Boolean,
    onToggle: () -> Unit,
    onShowPoster: () -> Unit,
    onOpenLink: (VodLinkSpan) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = modernPalette()
    val overImage = palette.glass && palette.dark
    val shade = if (overImage) TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 10f)) else TextStyle.Default
    val poster = tmdb?.posterPath?.takeIf { it.isNotEmpty() }?.let { TmdbApi.getImageUrl(it, "w500") }?.ifEmpty { null }
        ?: info.pic.ifEmpty { null }
    val logo = tmdb?.displayLogoPath?.takeIf { it.isNotEmpty() }?.let { TmdbApi.getImageUrl(it, "original") }.orEmpty()
    val remarks = stripHtml(info.remarks)
    val summaryLines = if (remarks.isNotEmpty()) 2 else 3

    // 左缘与下面「线路」「选集」同一条 16 的页面边距
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .size(PosterW, PosterH)
                .shadow(10.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
                .clip(shape)
                .border(0.6.dp, palette.separator, shape)
                .modernClick(pressed = 0.96f, onClick = onShowPoster),
        ) {
            ModernPoster(poster, info.name, Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(14.dp))
        // 不定高：大字号下内容自然撑开，不会被裁；最少与海报等高
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = PosterH)
                .testTag("detailIntroInfo")
                .modernClick(pressed = 0.985f, onClick = onToggle),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (logo.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(logo),
                        contentDescription = info.name,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f).height(34.dp),
                    )
                } else {
                    Text(
                        info.name,
                        color = palette.label,
                        fontSize = detailTitleFontSize(19),
                        lineHeight = detailTitleFontSize(19) * (24f / 19f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = shade,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                DoubanRatingBadge(info.name, info.year, Modifier.padding(start = 8.dp))
            }
            Row(
                Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val rating = tmdb?.rating?.takeIf { it > 0 }
                if (rating != null) MetaChip("★ %.1f".format(rating), highlight = true)
                val year = tmdb?.year?.takeIf { it.isNotBlank() } ?: info.year.takeIf { it > 0 }?.toString()
                year?.let { MetaChip(it) }
                info.area.takeIf { it.isNotBlank() }?.let { MetaChip(it) }
                (tmdb?.genres?.takeIf { it.isNotBlank() } ?: info.type.takeIf { it.isNotBlank() })
                    ?.split('/', ',', '，', '·')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(2)
                    ?.forEach { MetaChip(it) }
            }
            if (remarks.isNotEmpty()) {
                Text(
                    remarks,
                    color = palette.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = shade,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (loading) {
                val brush = rememberShimmerBrush()
                listOf(1f, 0.92f, 0.6f).take(summaryLines).forEach { fraction ->
                    SkeletonBox(Modifier.padding(top = 3.dp, bottom = 3.dp).fillMaxWidth(fraction).height(10.dp), brush, RoundedCornerShape(4.dp))
                }
            } else {
                val overview = tmdb?.overview?.takeIf { it.isNotBlank() }?.trim() ?: stripHtml(info.content).ifBlank { "暂无简介" }
                VodLinkText(
                    text = overview,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = palette.secondary,
                    maxLines = summaryLines,
                    overflow = TextOverflow.Ellipsis,
                    style = shade,
                    onOpenLink = onOpenLink,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (info.sourceName.isNotBlank()) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(palette.accent))
                    Text(
                        info.sourceName,
                        color = palette.secondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = shade,
                        modifier = Modifier.weight(1f).padding(start = 5.dp, end = 8.dp),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text("详情", color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = shade)
                Icon(ModernIcons.ChevronRight, contentDescription = null, tint = palette.accent, modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
private fun MetaChip(text: String, highlight: Boolean = false) {
    val palette = modernPalette()
    Text(
        text,
        color = if (highlight) Color(0xFFFF9F0A) else palette.label.copy(alpha = 0.82f),
        fontSize = 11.5.sp,
        fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) Color(0xFFFF9F0A).copy(alpha = 0.16f) else palette.fill)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}
