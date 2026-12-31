package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.delay

internal data class SettingsSearchResult(
    val title: String,
    val path: String,
    val keywords: String = "",
    val icon: ImageVector? = null,
    val iconColor: Color = SettingsTint.Blue,
    val open: () -> Unit,
)

internal class SettingsSearchLocation(val anchor: String?, val section: String? = null)

internal val LocalSettingsSearchLocation = compositionLocalOf<SettingsSearchLocation?> { null }

internal const val SettingsSearchLabel = "搜索设置"
private val queryWhitespace = Regex("[\\s\\p{Z}]+")
private val SearchCapsuleShape = RoundedCornerShape(24.dp)

internal fun searchSettings(query: String, results: List<SettingsSearchResult>): List<SettingsSearchResult> {
    val terms = normalizeSettingText(query).split(queryWhitespace).filter { it.isNotEmpty() }
    if (terms.isEmpty()) return emptyList()
    val phrase = terms.joinToString("")
    return results.mapNotNull { result ->
        val title = compactSettingText(result.title)
        val keywords = compactSettingText(result.keywords)
        val path = compactSettingText(result.path)
        if (terms.any { it !in title && it !in keywords && it !in path }) return@mapNotNull null
        val rank = when {
            title == phrase -> 0
            title.startsWith(phrase) -> 1
            phrase in title -> 2
            terms.all { it in title || it in keywords } -> 3
            else -> 4
        }
        result to rank
    }.sortedBy { it.second }.map { it.first }
}

private fun normalizeSettingText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

private fun compactSettingText(text: String): String = normalizeSettingText(text).replace(queryWhitespace, "")

/** 计算搜索词在原文本中的命中字符区间（兼容大小写与全半角 NFKC）。 */
internal fun findSearchHighlightRanges(text: String, query: String): List<IntRange> {
    val terms = normalizeSettingText(query).split(queryWhitespace).filter { it.isNotEmpty() }
    if (text.isEmpty() || terms.isEmpty()) return emptyList()
    val normChars = StringBuilder(text.length)
    val origIndex = ArrayList<Int>(text.length)
    for (i in text.indices) {
        val piece = normalizeSettingText(text[i].toString())
        for (c in piece) {
            normChars.append(c)
            origIndex.add(i)
        }
    }
    val normalized = normChars.toString()
    val raw = mutableListOf<IntRange>()
    for (term in terms) {
        var pos = normalized.indexOf(term)
        while (pos >= 0) {
            val start = origIndex[pos]
            val end = origIndex[pos + term.length - 1]
            raw.add(start..end)
            pos = normalized.indexOf(term, pos + term.length)
        }
    }
    if (raw.isEmpty()) return emptyList()
    raw.sortBy { it.first }
    val merged = mutableListOf<IntRange>()
    for (range in raw) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else {
            merged.add(range)
        }
    }
    return merged
}

private fun highlightedSearchText(text: String, query: String, accent: Color): AnnotatedString {
    val ranges = findSearchHighlightRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (range in ranges) {
            addStyle(
                SpanStyle(color = accent, fontWeight = FontWeight.SemiBold),
                range.first,
                range.last + 1,
            )
        }
    }
}

@Composable
internal fun SettingsSearchHeader(
    query: String?,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val expanded = query != null
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // 只有点击入口时才主动聚焦，从搜索结果页返回时不重新弹出键盘。
    var focusOnOpen by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val idleBorder = settingsBorder().takeIf { it.alpha > 0f } ?: scheme.outlineVariant.copy(alpha = 0.45f)

    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
            .heightIn(min = 56.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val fieldWidth = 480.dp
        val titleSize = 30.sp
        val titleWidth = with(LocalDensity.current) { titleSize.toDp() * 2 } + 24.dp
        val showBoth = maxWidth >= fieldWidth + titleWidth
        AnimatedVisibility(
            visible = !expanded || showBoth,
            modifier = Modifier.align(Alignment.CenterStart),
            enter = fadeIn(tween(140, delayMillis = 70)),
            exit = fadeOut(tween(90)),
        ) {
            Text(
                "设置",
                fontSize = titleSize,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        AnimatedContent(
            targetState = expanded,
            contentAlignment = Alignment.CenterEnd,
            transitionSpec = {
                (fadeIn(tween(150)) togetherWith fadeOut(tween(90)))
                    .using(SizeTransform { _, _ -> tween(200) })
            },
            label = "settingsSearch",
        ) { open ->
            if (!open) {
                Box(
                    Modifier
                        .size(48.dp)
                        .semantics { contentDescription = SettingsSearchLabel }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                        ) {
                            focusOnOpen = true
                            onQueryChange("")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainer)
                            .border(1.dp, idleBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = scheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            } else {
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                val borderColor by animateColorAsState(
                    if (focused) accent.copy(alpha = 0.65f) else idleBorder,
                    tween(160),
                    label = "settingsSearchBorder",
                )
                val text = query.orEmpty()
                BasicTextField(
                    value = text,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    interactionSource = interaction,
                    textStyle = TextStyle(color = scheme.onSurface, fontSize = 15.sp),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        },
                    ),
                    modifier = Modifier
                        .widthIn(max = if (showBoth) fieldWidth else maxWidth)
                        .fillMaxWidth()
                        .height(48.dp)
                        .focusRequester(focusRequester)
                        .semantics { contentDescription = SettingsSearchLabel },
                    decorationBox = { inner ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(SearchCapsuleShape)
                                .background(scheme.surfaceContainer)
                                .border(1.dp, borderColor, SearchCapsuleShape)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "收起设置搜索",
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Box(
                                Modifier.weight(1f).padding(start = 2.dp, end = 4.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (text.isEmpty()) {
                                    Text(
                                        SettingsSearchLabel,
                                        fontSize = 14.5.sp,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                }
                                inner()
                            }
                            if (text.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        onQueryChange("")
                                        focusRequester.requestFocus()
                                    },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "清空设置搜索",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                Spacer(Modifier.width(10.dp))
                            }
                        }
                    },
                )
                LaunchedEffect(Unit) {
                    if (focusOnOpen) {
                        focusRequester.requestFocus()
                        focusOnOpen = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSearchResults(
    query: String,
    entries: List<SettingsSearchResult>,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    onScrolledChange: (Boolean) -> Unit = {},
) {
    val results = remember(query, entries) { searchSettings(query, entries) }
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    LaunchedEffect(scrolled) { onScrolledChange(scrolled) }
    LaunchedEffect(query) { listState.scrollToItem(0) }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding),
    ) {
        if (results.isEmpty()) {
            item(key = "empty") {
                SettingsEmpty(Icons.Rounded.Search, title = "没有找到相关设置", detail = "试试其他关键词")
            }
        } else {
            item(key = "count") {
                Text(
                    "找到 ${results.size} 项相关设置",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
        itemsIndexed(results) { index, result ->
            SettingsSearchResultRow(
                result = result,
                query = query,
                accent = accent,
                first = index == 0,
                last = index == results.lastIndex,
                onClick = {
                    focusManager.clearFocus()
                    keyboard?.hide()
                    result.open()
                },
            )
        }
    }
}

@Composable
private fun SettingsSearchResultRow(
    result: SettingsSearchResult,
    query: String,
    accent: Color,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val titleText = remember(result.title, query, accent) { highlightedSearchText(result.title, query, accent) }
    val pathText = remember(result.path, query, accent) { highlightedSearchText(result.path, query, accent) }
    Row(
        Modifier
            .fillMaxWidth()
            .settingsGroupItem(first = first, last = last)
            .clickable(onClick = onClick)
            .padding(start = if (result.icon != null) 14.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (result.icon != null) {
            SettingsIconTile(result.icon, result.iconColor)
            Spacer(Modifier.width(14.dp))
        }
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 62.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        titleText,
                        fontSize = 15.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        pathText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (!last) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }
    }
}

@Composable
internal fun Modifier.settingsSearchAnchor(title: String?, fallbackFor: Set<String> = emptySet()): Modifier {
    val location = LocalSettingsSearchLocation.current
    val anchor = location?.anchor ?: return this
    if (anchor != title && anchor !in fallbackFor) return this
    val requester = remember(location) { BringIntoViewRequester() }
    var placed by remember(location) { mutableStateOf(false) }
    var highlighted by remember(location) { mutableStateOf(true) }
    LaunchedEffect(location, placed) {
        if (placed) {
            requester.bringIntoView()
            delay(1600)
            highlighted = false
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = tween(durationMillis = if (highlighted) 220 else 450),
        label = "settingsSearchHighlight",
    )
    val accent = settingsAccent()
    val shape = RoundedCornerShape(14.dp)
    return this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { placed = true }
        .background(accent.copy(alpha = 0.13f * progress), shape)
        .border(1.dp, accent.copy(alpha = 0.36f * progress), shape)
}
