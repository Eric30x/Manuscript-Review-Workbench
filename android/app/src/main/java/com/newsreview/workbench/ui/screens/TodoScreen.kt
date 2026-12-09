package com.newsreview.workbench.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.components.ArticleRow
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.FilterChips
import com.newsreview.workbench.ui.components.NewManuscriptSheet
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
private val SCOPE_TITLES = listOf("待我处理", "我参与的", "全部")
private val STATUS_FILTERS = listOf("全部", "审核中", "已退回", "已签发", "草稿")

const val TODO_SCOPE_TODO = 0
const val TODO_SCOPE_MINE = 1
const val TODO_SCOPE_ALL = 2
const val TODO_STATUS_ALL = 0
const val TODO_STATUS_SIGNED = 3

/**
 * 稿件库与全局检索筛选：
 * - 按当前角色精准划定「待我处理 / 我参与的 / 全部」
 * - 实时搜索（标题 + 摘要 + 处理人）+ 状态筛选 + 排序（最近更新 / AI 风险优先）
 * - 右上角醒目「新建」按钮直达创作底栏
 */
@Composable
fun TodoScreen(
    vm: WorkbenchViewModel,
    initialScope: Int = TODO_SCOPE_TODO,
    initialStatus: Int = TODO_STATUS_ALL,
    initialSortByRisk: Boolean = false,
    onOpenArticle: (String) -> Unit,
    onOpenEdit: (String) -> Unit = onOpenArticle
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val role = state.role ?: Role.WRITER
    val isWriter = role == Role.WRITER

    var scope by remember(initialScope) { mutableIntStateOf(initialScope.coerceIn(0, SCOPE_TITLES.lastIndex)) }
    var statusFilter by remember(initialStatus) { mutableIntStateOf(initialStatus.coerceIn(0, STATUS_FILTERS.lastIndex)) }
    var query by remember { mutableStateOf("") }
    var sortByRisk by remember(initialSortByRisk) { mutableStateOf(initialSortByRisk) }
    var createOpen by remember { mutableStateOf(false) }

    val pending = state.pendingForMe
    val mine = state.mineOrParticipated
    val all = state.articles.sortedByDescending { it.updatedAt }
    val scoped = when (scope) {
        0 -> pending
        1 -> mine
        else -> all
    }
    val counts = listOf(pending.size, mine.size, all.size)

    val rows = scoped
        .filter { matchesStatus(it, statusFilter) }
        .filter { a ->
            val q = query.trim()
            q.isBlank() ||
                a.title.contains(q, ignoreCase = true) ||
                a.displayExcerpt.contains(q, ignoreCase = true) ||
                (a.handlerName?.contains(q, ignoreCase = true) == true)
        }
        .let { list ->
            if (sortByRisk) list.sortedWith(
                compareByDescending<Article> { it.highFindingCount }
                    .thenByDescending { it.openFindingCount }
                    .thenByDescending { it.updatedAt }
            ) else list
        }

    val pickDocx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importDocx(uri) { id -> if (id != null) onOpenArticle(id) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        // 顶栏 + 醒目新建按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("稿件库", style = AppType.page, color = AppColors.Ink)
                Text("${state.userName} · ${state.userTitle}", style = AppType.ledger, color = AppColors.InkFaint)
            }
            FilledTonalButton(
                onClick = { sortByRisk = !sortByRisk },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(AppRadius.chip),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (sortByRisk) AppColors.AiBg else AppColors.CardBg,
                    contentColor = if (sortByRisk) AppColors.Ai else AppColors.InkSoft
                )
            ) {
                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (sortByRisk) "风险优先" else "时间排序", style = AppType.pill)
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { createOpen = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(AppRadius.chip),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary, contentColor = Color.White)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(3.dp))
                Text("新建", style = AppType.pill)
            }
        }

        // 全局搜索框
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("检索标题、正文摘要或当前审稿人…", style = AppType.meta) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = AppColors.InkFaint, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg),
            shape = RoundedCornerShape(AppRadius.btn),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppColors.CardBg,
                unfocusedContainerColor = AppColors.CardBg,
                unfocusedBorderColor = AppColors.Line
            )
        )

        Spacer(Modifier.height(AppSpacing.md))

        // 范围切换栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            SCOPE_TITLES.forEachIndexed { idx, label ->
                val active = idx == scope
                Surface(
                    onClick = {
                        if (idx != scope) {
                            scope = idx
                            statusFilter = TODO_STATUS_ALL
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = if (active) AppColors.CardBg else Color.Transparent,
                    border = if (active) BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.35f)) else null
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$label ${counts[idx]}",
                            style = AppType.pill,
                            color = if (active) AppColors.Primary else AppColors.InkSoft,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(AppSpacing.sm))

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
                bottom = 104.dp
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            if (rows.isEmpty()) {
                item {
                    EmptyHint(
                        if (query.isNotBlank()) "未找到包含「$query」的稿件，换个关键词试试。"
                        else "当前筛选下暂无稿件。"
                    )
                }
            } else {
                items(rows, key = { it.id }) { article ->
                    ArticleRow(
                        article = article,
                        currentRole = role,
                        currentUserName = state.userName,
                        dateLabel = formatDay(article.updatedAt),
                        onClick = { onOpenArticle(article.id) }
                    )
                }
            }
        }
    }

    if (createOpen) {
        NewManuscriptSheet(
            connected = state.connected,
            onCreateBlank = {
                createOpen = false
                val startCreate = {
                    val id = vm.createBlankArticle()
                    onOpenEdit(id)
                }
                if (isWriter) startCreate() else vm.switchRole(Role.WRITER) { startCreate() }
            },
            onImportDocx = {
                createOpen = false
                if (isWriter) {
                    pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                } else {
                    vm.switchRole(Role.WRITER) {
                        pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                    }
                }
            },
            onImportSample = {
                createOpen = false
                val doImport = { vm.importSampleDocx { id -> if (id != null) onOpenArticle(id) } }
                if (isWriter) doImport() else vm.switchRole(Role.WRITER) { doImport() }
            },
            onPickTemplate = { tpl ->
                createOpen = false
                val doCreate = { vm.createFromTemplate(tpl) { id -> onOpenEdit(id) } }
                if (isWriter) doCreate() else vm.switchRole(Role.WRITER) { doCreate() }
            },
            onDismiss = { createOpen = false }
        )
    }
}

private fun matchesStatus(article: Article, statusFilter: Int): Boolean = when (statusFilter) {
    1 -> article.status == ArticleStatus.IN_REVIEW
    2 -> article.status == ArticleStatus.RETURNED
    3 -> article.status == ArticleStatus.SIGNED
    4 -> article.status == ArticleStatus.DRAFT
    else -> true
}

private fun formatDay(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(DAY_FORMAT)
}
