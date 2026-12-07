package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.data.ReviewerOption
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.components.ChainBand
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 送审选人（PG-08）。名单来自后端 `GET /api/reviewers`，离线演示态用内置审稿人。
 *
 * 为什么单独一页而不是弹窗：链是动态的（可能两审签发，也可能同一人二次入链），
 * 需要把"当前链上是谁 + 我要送给谁"并排看清楚，弹窗里塞不下。
 *
 * 三种口径共用这一页：写稿人首次「送初审」/ 退回后「重新送审」（都走 SUBMIT|RESUBMIT），
 * 审稿人「送下一审」（走 PASS）。模式按后端 allowed_actions 判定，离线演示按角色 × 状态推。
 *
 * AC-10：写稿人送审前正文本还有待核实项时按钮禁用，并写清为什么点不动。
 * AC-13：审稿人跳过 AI 检查仍可送下一审，所以这道门禁只对写稿人生效。
 */
@Composable
fun PickReviewerScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onSent: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }

    var options by remember(articleId) { mutableStateOf<List<ReviewerOption>>(emptyList()) }
    var selected by remember(articleId) { mutableIntStateOf(-1) }
    LaunchedEffect(articleId) {
        vm.reviewers { list -> options = list }
    }

    val role = state.role
    val connected = state.connected
    val allowed = article.allowedActions
    // 送下一审 = 审稿人在非终审环节放行；终审只有签发，不走这条。
    val passMode = if (connected) "PASS" in allowed
    else role != null && role != Role.WRITER &&
        article.status == ArticleStatus.IN_REVIEW && article.currentStep?.role == role &&
        article.currentStep != ReviewStep.FINAL
    val resubmit = !passMode && article.status == ArticleStatus.RETURNED
    // AC-10 只拦写稿人的送审；审稿人送下一审不受"待核实项"阻挡（AC-13）。
    val blocked = !passMode && article.confirmCount > 0

    val title = when {
        passMode -> "送下一审"
        resubmit -> "重新送审"
        else -> "送审"
    }
    val confirmLabel = when {
        passMode -> "确认送下一审"
        resubmit -> "确认重新送审"
        else -> "确认送审"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = title,
            subtitle = metaLine(article.title),
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.lg)
        ) {
            item {
                SectionCard(title = "当前审核链") {
                    Column {
                        ChainBand(members = article.chain, fallbackText = "还没有审稿人入链。")
                        Spacer(Modifier.height(AppSpacing.sm))
                        Text(
                            when {
                                resubmit -> "退回后再送审从被退回的那一环继续，前面已通过的环节不重审。"
                                passMode -> "选中下一位审稿人后，链上会追加一环；若已是终审环节，应走「签发」而不是送下一审。"
                                else -> "选中下一位审稿人后，链上会追加一环；单链不并行，同一人可再次入链并标注级次。"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkSoft
                        )
                    }
                }
            }

            if (blocked) {
                item {
                    InfoBanner(
                        "正文还有 " + article.confirmCount + " 处待核实，先处理完再送审（AC-10）。",
                        accent = AppColors.Warn
                    )
                }
            }

            item {
                SectionCard(title = "下一位审稿人") {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        if (options.isEmpty()) {
                            EmptyHint("还没有读到可选审稿人名单。")
                        } else {
                            options.forEachIndexed { index, option ->
                                val active = index == selected
                                Surface(
                                    onClick = { selected = index },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(AppRadius.inner),
                                    color = AppColors.CardBg,
                                    border = androidx.compose.foundation.BorderStroke(
                                        if (active) 2.dp else 1.dp,
                                        if (active) AppColors.Primary else AppColors.Line
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(AppSpacing.md),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            option.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = AppColors.Ink,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            if (active) "已选" else "选择",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (active) AppColors.Primary else AppColors.InkFaint
                                        )
                                    }
                                }
                            }
                        }
                        if (options.isNotEmpty()) {
                            Text(
                                "名单以后端 /api/reviewers 为准；同一人可以多次入链，链上会标出级次。",
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkFaint
                            )
                        }
                    }
                }
            }
        }

        Hairline()
        Surface(color = AppColors.CardBg) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md)
            ) {
                Button(
                    onClick = {
                        val reviewer = options.getOrNull(selected)?.name
                        if (passMode) {
                            vm.passToNext(article.id, reviewer)
                            onSent()
                        } else {
                            vm.submit(article.id, reviewer) { onSent() }
                        }
                    },
                    enabled = !state.busy && !blocked && selected >= 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(confirmLabel)
                }
            }
        }
        if (blocked) {
            // 禁用时明确写清"为什么点不动"，而不是只把按钮变灰。
            Text(
                "按钮禁用：待核实项没处理完，送审会被打回。",
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.CardBg)
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.Warn
            )
        }
    }
}
