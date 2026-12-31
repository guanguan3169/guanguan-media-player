package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.apitest.LineTestResult
import com.github.tvbox.osc.mobile.data.apitest.SiteTestResult
import com.github.tvbox.osc.mobile.data.apitest.TestStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 接口测试 UI（SYMPL 1.15）：状态小牌、汇总行、深测结果页。 */

internal fun testColor(status: TestStatus): Color = when (status) {
    TestStatus.OK -> Color(0xFF2E9E5B)
    TestStatus.SLOW -> Color(0xFFD9930D)
    TestStatus.FAIL -> Color(0xFFD64545)
    TestStatus.RUNNING -> Color(0xFF3E7CB1)
    TestStatus.UNTESTED -> Color(0xFF9A9A9A)
}

internal fun formatTestTime(at: Long): String =
    if (at <= 0) "" else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))

/** 行内状态小牌：放名称/地址列下方，不挤拖动手柄和 ⋮ 菜单。点它进深测。 */
@Composable
internal fun ApiTestBadge(result: LineTestResult?, category: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val status = result?.status ?: TestStatus.UNTESTED
    val color = testColor(status)
    val text = when {
        result == null || status == TestStatus.UNTESTED ->
            if (category == 2) "未测" else "未测 · 点此深测"
        else -> result.badge
    }
    Row(
        Modifier
            .padding(top = 5.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status == TestStatus.RUNNING) {
            CircularProgressIndicator(Modifier.size(11.dp), color = color, strokeWidth = 1.6.dp)
            Spacer(Modifier.width(5.dp))
        } else {
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(color))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text, fontSize = 11.5.sp, color = scheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 230.dp),
        )
    }
}

/** tab 下汇总行：已测 x/y、正常/慢/失败、最快哪个、上次时间。 */
@Composable
internal fun ApiTestSummary(lines: List<ApiLine>, results: Map<String, LineTestResult>) {
    val scheme = MaterialTheme.colorScheme
    val mine = lines.mapNotNull { results[it.url] }
    if (mine.isEmpty()) return
    val tested = mine.count { it.status != TestStatus.UNTESTED && it.status != TestStatus.RUNNING }
    if (tested == 0 && mine.none { it.status == TestStatus.RUNNING }) return
    val ok = mine.count { it.status == TestStatus.OK }
    val slow = mine.count { it.status == TestStatus.SLOW }
    val fail = mine.count { it.status == TestStatus.FAIL }
    val fastest = lines.mapNotNull { line ->
        results[line.url]?.takeIf { it.elapsedMs >= 0 && it.status != TestStatus.FAIL }
            ?.let { line.name to it.elapsedMs }
    }.minByOrNull { it.second }
    val lastAt = mine.maxOfOrNull { it.finishedAt } ?: 0
    val parts = buildList {
        add("已测 $tested/${lines.size}")
        add("正常 $ok")
        if (slow > 0) add("慢 $slow")
        if (fail > 0) add("失败 $fail")
        fastest?.let { add("最快 ${it.first} ${"%.1f".format(it.second / 1000.0)}s") }
        if (lastAt > 0) add(formatTestTime(lastAt))
    }
    Text(
        parts.joinToString(" · "),
        fontSize = 12.sp, color = scheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
    )
}

/**
 * 深测结果页：进度边测边出、可中途退出结果保留；失败置顶、慢次之、正常在后；
 * 筛选全部/只看失败/只看慢 + 搜站名；点站看详细原因并可切到这个站；重测失败。
 */
@Composable
internal fun ApiDeepTestPage(
    line: ApiLine,
    result: LineTestResult?,
    testing: Boolean,
    onBack: () -> Unit,
    onRetestFailed: () -> Unit,
    onSwitchSite: (SiteTestResult) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var filter by remember { mutableStateOf(0) } // 0 全部 1 只看失败 2 只看慢
    var query by remember { mutableStateOf("") }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    val sites = result?.sites.orEmpty()
    val done = sites.count { it.status != TestStatus.UNTESTED && it.status != TestStatus.RUNNING }
    val ok = sites.count { it.status == TestStatus.OK }
    val slow = sites.count { it.status == TestStatus.SLOW }
    val fail = sites.count { it.status == TestStatus.FAIL }
    val order = mapOf(
        TestStatus.FAIL to 0, TestStatus.SLOW to 1, TestStatus.RUNNING to 2,
        TestStatus.UNTESTED to 3, TestStatus.OK to 4,
    )
    val visible = sites
        .filter {
            when (filter) {
                1 -> it.status == TestStatus.FAIL
                2 -> it.status == TestStatus.SLOW
                else -> true
            }
        }
        .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        .sortedWith(compareBy({ order[it.status] ?: 9 }, { it.elapsedMs }))

    Column(Modifier.fillMaxSize().background(scheme.surface)) {
        SettingsTopBar(title = "深测 · ${line.name}", onBack = onBack) {
            if (fail > 0 && !testing) {
                TextButton(onClick = onRetestFailed) { Text("重测失败") }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (sites.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { if (sites.isEmpty()) 0f else done.toFloat() / sites.size },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.height(7.dp))
            }
            Text(
                buildString {
                    if (sites.isEmpty()) {
                        append(result?.reason?.ifBlank { "还没测，点右上角测试或稍等" } ?: "还没测")
                    } else {
                        append("已测 $done/${sites.size} · 正常 $ok")
                        if (slow > 0) append(" · 慢 $slow")
                        if (fail > 0) append(" · 失败 $fail")
                        if (testing) append(" · 测试中…")
                        result?.finishedAt?.takeIf { it > 0 && !testing }
                            ?.let { append(" · ${formatTestTime(it)}") }
                    }
                },
                fontSize = 12.5.sp, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("全部", "只看失败", "只看慢").forEachIndexed { index, label ->
                    val selected = filter == index
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainer)
                            .clickable { filter = index }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text(
                            label, fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("搜站名", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(visible, key = { it.key }) { site ->
                SiteTestRow(
                    site = site,
                    expanded = expandedKey == site.key,
                    onClick = { expandedKey = if (expandedKey == site.key) null else site.key },
                    onSwitch = { onSwitchSite(site) },
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SiteTestRow(
    site: SiteTestResult,
    expanded: Boolean,
    onClick: () -> Unit,
    onSwitch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val color = testColor(site.status)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (site.status == TestStatus.RUNNING) {
                CircularProgressIndicator(Modifier.size(13.dp), color = color, strokeWidth = 1.8.dp)
            } else {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                site.name, fontSize = 14.sp, color = scheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(site.typeLabel, fontSize = 10.5.sp, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                when (site.status) {
                    TestStatus.UNTESTED -> "未测"
                    TestStatus.RUNNING -> "测试中"
                    // 行内只放短原因（括号前），完整原因在展开详情里，免得被截断成「…（homeConte…」
                    TestStatus.FAIL -> site.reason.substringBefore("（").substringBefore("(")
                        .ifBlank { "失败" }
                    else -> "%.1fs".format(site.elapsedMs / 1000.0) +
                        if (site.status == TestStatus.SLOW) " 慢" else ""
                },
                fontSize = 12.sp,
                color = if (site.status == TestStatus.FAIL) color else scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(
                buildString {
                    append("状态：")
                    append(
                        when (site.status) {
                            TestStatus.OK -> "正常"
                            TestStatus.SLOW -> "慢（超过 5 秒）"
                            TestStatus.FAIL -> "失败"
                            TestStatus.RUNNING -> "测试中"
                            TestStatus.UNTESTED -> "未测"
                        },
                    )
                    if (site.elapsedMs >= 0) append(" · 耗时 ${"%.1f".format(site.elapsedMs / 1000.0)} 秒")
                    if (site.reason.isNotBlank()) append("\n原因：${site.reason}")
                    if (site.detail.isNotBlank()) {
                        append(if (site.status == TestStatus.FAIL) "\n详情：${site.detail}" else "\n首页：${site.detail}")
                    }
                },
                fontSize = 12.5.sp, color = scheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onSwitch) { Text("切到这个站") }
            }
        }
    }
}
