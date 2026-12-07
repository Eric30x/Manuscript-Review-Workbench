package com.newsreview.workbench.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.components.ArticleRow
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.FilterChips
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * 稿件列表（Figma v3 · P2「稿件列表 390」）。
 *
 * 版本只有一个入口，所以这一页同时是"待办清单"和"我的稿件库"：
 *  顶部 待我处理 / 我发起的 / 全部 三个范围 tab → 下面是状态筛选 chips → 再下面才是清单。
 * 一行的第二行永远回答"为什么它在我这儿"（等谁、第几轮、谁提交的），
 * 右侧上方是日期、下方是状态胶囊 —— 扫一眼就知道该先点哪一份。
 *
 * 新建 / 导入 Word 收在这一页右上角：v3 把"新建稿件"做成独立页（P13），
 * 但这一版先把入口挂在这里，保证 Word 里的图、表、超链接能导进来看。
 */

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private val SCOPE_TITLES = listOf("待我处理", "我发起的", "全部")
private val STATUS_FILTERS = listOf("全部", "进行中", "已退回", "已签发", "草稿")

/**
 * 范围档与状态筛选的下标口径（首页三张计数卡按这个跳进来，所以放在包级而不是藏在函数里）。
 * 待我处理 0 / 我发起的 1 / 全部 2；状态：全部 0 / 进行中 1 / 已退回 2 / 已签发 3 / 草稿 4。
 */
const val TODO_SCOPE_TODO = 0
const val TODO_SCOPE_MINE = 1
const val TODO_SCOPE_ALL = 2
const val TODO_STATUS_ALL = 0
const val TODO_STATUS_SIGNED = 3

@Composable
fun TodoScreen(
    vm: WorkbenchViewModel,
    initialScope: Int = TODO_SCOPE_TODO,
    initialStatus: Int = TODO_STATUS_ALL,
    onOpenArticle: (String) -> Unit,
    onOpenEdit: (String) -> Unit = onOpenArticle
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // 进来时按路由参数落档：从首页"我发起的"点进来，就停在"我发起的"，不会再跳回"待我处理"。
    var scope by remember(initialScope) { mutableIntStateOf(initialScope.coerceIn(0, SCOPE_TITLES.lastIndex)) }
    var statusFilter by remember(initialStatus) {
        mutableIntStateOf(initialStatus.coerceIn(0, STATUS_FILTERS.lastIndex))
    }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var createOpen by remember { mutableStateOf(false) }

    // 三个范围：待我处理 = 需要有人动手的（审核中 + 已退回）；我发起的 = 名下草稿与已签发；全部 = 一份不落。
    val pending = state.articles
        .filter { it.status == ArticleStatus.IN_REVIEW || it.status == ArticleStatus.RETURNED }
        .sortedByDescending { it.updatedAt }
    val mine = state.articles
        .filter { it.status == ArticleStatus.DRAFT || it.status == ArticleStatus.SIGNED }
        .sortedByDescending { it.updatedAt }
    val scoped = when (scope) {
        0 -> pending
        1 -> mine
        else -> state.articles.sortedByDescending { it.updatedAt }
    }
    val counts = listOf(pending.size, mine.size, state.articles.size)
    val rows = scoped
        .filter { matchesStatus(it, statusFilter) }
        .filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }

    val pickDocx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // 解析在后台线程跑，成功后直接进详情页看结果（图片 / 表格 / 超链接都在正文里）。
            vm.importDocx(uri) { id -> if (id != null) onOpenArticle(id) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ListHeader(
            searching = searching,
            query = query,
            onQuery = { query = it },
            onToggleSearch = {
                searching = !searching
                if (!searching) query = ""
            },
            onCreate = { createOpen = true }
        )
        // 换范围档时把状态筛选退回「全部」：从首页「已完成」跳进来带着「已签发」，
        // 再点「待我处理」会只剩一张空清单 —— 那是两套筛选打架，不是真没活干。
        ScopeTabs(
            tabs = SCOPE_TITLES,
            counts = counts,
            selected = scope,
            onSelect = { picked ->
                if (picked != scope) {
                    scope = picked
                    statusFilter = TODO_STATUS_ALL
                }
            }
        )
        Spacer(Modifier.height(AppSpacing.md))
        FilterChips(
            options = STATUS_FILTERS,
            selected = statusFilter,
            onSelect = { statusFilter = it },
            contentPadding = PaddingValues(horizontal = AppSpacing.lg)
        )
        Spacer(Modifier.height(AppSpacing.sm))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.xs,
                bottom = AppSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            if (rows.isEmpty()) {
                item { EmptyHint(emptyHint(scope, statusFilter, query)) }
            } else {
                items(rows, key = { it.id }) { article ->
                    ArticleRow(
                        article = article,
                        onClick = { onOpenArticle(article.id) },
                        dateLabel = dayLabel(article.updatedAt)
                    )
                }
            }
        }
    }

    if (createOpen) {
        CreateSheet(
            busy = state.busy,
            onDismiss = { createOpen = false },
            onBlank = {
                createOpen = false
                onOpenEdit(vm.createBlankArticle())
            },
            onSample = {
                createOpen = false
                vm.importSampleDocx()?.let(onOpenArticle)
            },
            onPickFile = {
                createOpen = false
                pickDocx.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/octet-stream"
                    )
                )
            }
        )
    }
}

// ------------------------------------------------------------------ 页头

@Composable
private fun ListHeader(
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onCreate: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = AppSpacing.lg)
    ) {
        Spacer(Modifier.height(AppSpacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(todayLabel(), style = AppType.cardLabel, color = AppColors.InkFaint)
                Spacer(Modifier.height(6.dp))
                Text("稿件", style = AppType.page, color = AppColors.Ink)
            }
            HeaderIcon(Icons.Outlined.Search, "搜索稿件", onToggleSearch)
            Spacer(Modifier.width(AppSpacing.xs))
            HeaderIcon(Icons.Outlined.Add, "新建或导入稿件", onCreate)
        }
        if (searching) {
            Spacer(Modifier.height(AppSpacing.md))
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("按标题找稿件") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppRadius.btn)
            )
        }
        Spacer(Modifier.height(AppSpacing.md))
    }
}

/** 页头图标：40dp 的圆形可点区，跟工作台的铃铛同一套手感。 */
@Composable
private fun HeaderIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Icon(
        imageVector = icon,
        contentDescription = label,
        tint = AppColors.Ink,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(9.dp)
    )
}

// ------------------------------------------------------------------ 范围 tab

/**
 * 三个范围 tab：选中项主色 + 3dp 下划线，下面接着一条全宽 hairline。
 * 用 IntrinsicSize.Max 让下划线只跟文字一样宽，而不是把整行等分。
 */
@Composable
private fun ScopeTabs(
    tabs: List<String>,
    counts: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            tabs.forEachIndexed { index, label ->
                val active = index == selected
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelect(index) },
                    horizontalAlignment = Alignment.Start
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = label,
                            style = if (active) AppType.section else AppType.rowTitle,
                            color = if (active) AppColors.Primary else AppColors.InkSoft
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = (counts.getOrNull(index) ?: 0).toString(),
                            style = AppType.meta,
                            color = if (active) AppColors.Primary else AppColors.InkFaint
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(if (active) AppColors.Primary else Color.Transparent)
                    )
                }
            }
        }
        Hairline()
    }
}

// ------------------------------------------------------------------ 新建 / 导入

@Composable
private fun CreateSheet(
    busy: Boolean,
    onDismiss: () -> Unit,
    onBlank: () -> Unit,
    onSample: () -> Unit,
    onPickFile: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建稿件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Text(
                    "从空白写，或把已经写好的 Word 稿件导进来。导入会保留字体、图片、超链接与表格。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
                Spacer(Modifier.height(AppSpacing.sm))
                CreateOption("从空白开始写", "建好草稿直接进编辑页", busy, onBlank)
                CreateOption("导入样例 Word", "内置样例，演示时不用带文件", busy, onSample)
                CreateOption("选一份 .docx", "从手机里的文件导入", busy, onPickFile)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )
}

@Composable
private fun CreateOption(title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.inner))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.md)
    ) {
        Text(title, style = AppType.rowTitle, color = if (enabled) AppColors.Ink else AppColors.InkFaint)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = AppType.meta, color = AppColors.InkFaint)
    }
}

// ------------------------------------------------------------------ 小工具

private fun matchesStatus(article: Article, filter: Int): Boolean = when (filter) {
    1 -> article.status == ArticleStatus.IN_REVIEW
    2 -> article.status == ArticleStatus.RETURNED
    3 -> article.status == ArticleStatus.SIGNED
    4 -> article.status == ArticleStatus.DRAFT
    else -> true
}

private fun emptyHint(scope: Int, statusFilter: Int, query: String): String = when {
    query.isNotBlank() -> "没有标题里带“${query.trim()}”的稿件。"
    statusFilter != 0 -> "这个筛选下暂时没有稿件，换成“全部”看看。"
    scope == 1 -> "还没有你自己发起的稿件。右上角可以新建或导入。"
    else -> "当前没有需要你处理的稿件。"
}

private fun dayLabel(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DAY_FORMAT)

/** 2026-12-06 周三。 */
private fun todayLabel(): String {
    val now = java.time.LocalDate.now()
    val week = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[now.dayOfWeek.value - 1]
    return "${now.year}-%02d-%02d".format(now.monthValue, now.dayOfMonth) + " " + week
}
