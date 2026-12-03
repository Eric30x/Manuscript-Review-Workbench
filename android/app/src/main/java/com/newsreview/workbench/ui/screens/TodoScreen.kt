package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.StatusChip
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.FilterChips
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.relativeTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 「待办」列表页。它解决的是"一次处理一堆稿子"里的两个问题：
 *
 * 1. 看清总量 —— 首页那张卡片只是一个入口，直接跳进第一条稿子，人不知道自己手里还有几份、
 *    刚才那份排在第几。先把待办的稿子铺成一张清单，心里有数再逐条点进去。
 * 2. 排序 —— 待办不是先来先做。有"证据冲突"的稿子比只有错别字的更该先看，
 *    所以默认按"风险最高优先"排，也可以用"最近更新 / 待核实最多"重排。
 *
 * 数据来源：写稿人取 status == RETURNED 的稿子（退回给他改）；审核人取 pendingForMe
 * （轮到他这一级的稿子，仓库里已按 currentStep.role 过滤）。两者共用同一套版式。
 */
private val TODO_SORTS = listOf("风险最高优先", "最近更新优先", "待核实最多优先")
private val WRITER_FILTERS = listOf("全部", "有意见待改", "无意见待改")

@Composable
fun TodoScreen(
    vm: WorkbenchViewModel,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val isWriter = state.role == Role.WRITER
    var sort by remember { mutableIntStateOf(0) }
    var writerFilter by remember { mutableIntStateOf(0) }

    val base = if (isWriter) {
        state.articles.filter { it.status == ArticleStatus.RETURNED }
    } else {
        state.pendingForMe
    }
    val filtered = if (isWriter) {
        when (writerFilter) {
            1 -> base.filter { it.pendingCount > 0 }
            2 -> base.filter { it.pendingCount == 0 }
            else -> base
        }
    } else {
        base
    }
    val sorted = when (sort) {
        1 -> filtered.sortedByDescending { it.updatedAt }
        2 -> filtered.sortedWith(compareByDescending<Article> { it.confirmCount }.thenByDescending { riskRank(it) })
        else -> filtered.sortedWith(compareByDescending<Article> { riskRank(it) }.thenByDescending { it.updatedAt })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = if (isWriter) "待我修改" else "待我处理",
            subtitle = "${state.role?.label ?: "未登录"} · 共 ${base.size} 份 · " +
                if (isWriter) "退回的稿件，改完重提" else "轮到我这一级的稿件",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.md,
                bottom = AppSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            item {
                InfoBanner(
                    if (isWriter)
                        "下面按“最该先改”排序：待处理的意见越多越靠前。点一份进去逐条处理，改完再重新送审。"
                    else
                        "下面按“最该先看”排序：有证据冲突、缺证据的稿件排在最前。点一份进去逐条处理。"
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    if (isWriter) {
                        FilterChips(
                            options = WRITER_FILTERS,
                            selected = writerFilter,
                            onSelect = { writerFilter = it },
                            contentPadding = PaddingValues(0.dp)
                        )
                    }
                    FilterChips(
                        options = TODO_SORTS,
                        selected = sort,
                        onSelect = { sort = it },
                        contentPadding = PaddingValues(0.dp)
                    )
                }
            }
            if (sorted.isEmpty()) {
                item {
                    EmptyHint(
                        if (isWriter) "没有需要你修改的稿件。"
                        else "当前没有轮到你这一级的稿件。"
                    )
                }
            } else {
                items(sorted, key = { it.id }) { article ->
                    TodoRow(article = article, onClick = { onOpenArticle(article.id) })
                }
            }
        }
    }
}

/**
 * 一份稿子的"最该先看"程度，数字越大越靠前：证据冲突 > 缺乏证据 > 待人工核实 > 其它。
 * 离线规则引擎产出的批注没有 status（为 null），这时退回用批注等级 L3/L2/L1 兜底，
 * 保证没有服务端时排序也不全是并列。
 */
private fun riskRank(article: Article): Int {
    var byStatus = 0
    article.findings.forEach { finding ->
        val rank = when (finding.status) {
            VerifyStatus.CONFLICT -> 3
            VerifyStatus.MISSING_EVIDENCE -> 2
            VerifyStatus.NEEDS_HUMAN -> 1
            VerifyStatus.SUPPORTED -> 0
            VerifyStatus.HUMAN_CONFIRMED, VerifyStatus.HUMAN_IGNORED, null -> 0
        }
        if (rank > byStatus) byStatus = rank
    }
    if (byStatus > 0) return byStatus
    return article.findings
        .filter { !it.resolved && !it.ignored }
        .maxOfOrNull { it.level.ordinal } ?: 0
}

@Composable
private fun TodoRow(article: Article, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(AppSpacing.sm))
                StatusChip(article.status)
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = todoMeta(article),
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = relativeTime(article.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint
                )
            }
            val chips = riskChips(article)
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    chips.forEach { chip -> Tag(chip.first, chip.second, chip.third) }
                }
            }
        }
    }
}

private fun todoMeta(article: Article): String {
    val stage = article.currentStep?.label ?: article.returnedAt?.label ?: "待处理"
    return "${article.versionLabel} · $stage"
}

/** 一行最多三枚风险标签，避免窄屏换行把卡片撑成两截。 */
private fun riskChips(article: Article): List<Triple<String, Color, Color>> {
    val conflict = article.findings.count { it.status == VerifyStatus.CONFLICT }
    val missing = article.findings.count { it.status == VerifyStatus.MISSING_EVIDENCE }
    val all = buildList {
        if (conflict > 0) add(Triple("$conflict 处证据冲突", AppColors.DangerBg, AppColors.Danger))
        if (missing > 0) add(Triple("$missing 处缺证据", AppColors.WarnBg, AppColors.Warn))
        if (article.confirmCount > 0) add(Triple("${article.confirmCount} 条待核实", AppColors.WarnBg, AppColors.Warn))
        if (article.pendingCount > 0) add(Triple("${article.pendingCount} 条意见", AppColors.PrimaryContainer, AppColors.Primary))
    }
    return if (all.size <= 3) all else all.take(3) + Triple("＋${all.size - 3}", AppColors.Line, AppColors.InkSoft)
}
