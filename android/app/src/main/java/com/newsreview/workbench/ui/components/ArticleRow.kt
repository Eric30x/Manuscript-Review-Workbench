package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 稿件列表行卡（首页待办 & 稿件库共用）。
 * 突出：标题 + 正文摘要 + 动态审核链/处理人 + AI 风险徽标 + 状态胶囊，扫一眼就知道先点哪一篇。
 */
@Composable
fun ArticleRow(
    article: Article,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dateLabel: String? = null,
    currentRole: Role? = null,
    currentUserName: String? = null
) {
    val isMyTurn = when {
        !currentUserName.isNullOrBlank() && article.status == ArticleStatus.IN_REVIEW && !article.handlerName.isNullOrBlank() ->
            article.handlerName == currentUserName
        currentRole == Role.WRITER -> article.status == ArticleStatus.RETURNED
        currentRole != null && currentRole.isReviewer ->
            article.status == ArticleStatus.IN_REVIEW && article.handlerRole == currentRole
        else -> false
    }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, if (isMyTurn) AppColors.Primary.copy(alpha = 0.25f) else AppColors.Line)
    ) {
        Column(modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = article.title,
                        style = AppType.rowTitle,
                        color = AppColors.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (article.displayExcerpt.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = article.displayExcerpt,
                            style = AppType.meta,
                            color = AppColors.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(AppSpacing.md))
                Column(horizontalAlignment = Alignment.End) {
                    ArticleStatusPill(article)
                    if (dateLabel != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(dateLabel, style = AppType.ledger, color = AppColors.InkFaint)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                Text(
                    text = metas(articleRowMeta(article, currentRole)),
                    style = AppType.meta,
                    color = AppColors.InkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                AiInlineBadge(article)
            }
        }
    }
}

@Composable
private fun AiInlineBadge(article: Article) {
    val open = article.openFindingCount
    val high = article.highFindingCount
    when {
        article.status == ArticleStatus.SIGNED -> Unit
        !article.hasChecked -> {
            Tag("未 AI 检", AppColors.SurfaceSunken, AppColors.InkFaint)
        }
        high > 0 -> {
            Tag("AI 高风险 $high", AppColors.DangerBg, AppColors.Danger)
        }
        open > 0 -> {
            Tag("AI 待核 $open", AppColors.WarnBg, AppColors.Warn)
        }
        else -> {
            Tag("AI 已过", AppColors.SuccessBg, AppColors.Success)
        }
    }
}

@Composable
fun ArticleStatusPill(article: Article, modifier: Modifier = Modifier) {
    val (bg, fg, text) = statusPillSpec(article)
    Tag(text, bg, fg, modifier)
}

private fun statusPillSpec(article: Article): Triple<Color, Color, String> {
    if (article.status == ArticleStatus.IN_REVIEW) {
        val label = article.handler?.levelLabel?.takeIf { it.isNotBlank() }?.let { "待$it" }
            ?: "审核中"
        val isFinalLike = label.contains("终") || (article.handler?.level ?: 0) >= 3
        return if (isFinalLike) {
            Triple(AppColors.PrimaryContainer, AppColors.Primary, label)
        } else {
            Triple(AppColors.WarnBg, AppColors.Warn, label)
        }
    }
    val (bg, fg) = when (article.status) {
        ArticleStatus.DRAFT -> AppColors.SurfaceSunken to AppColors.InkSoft
        ArticleStatus.IN_REVIEW -> AppColors.PrimaryContainer to AppColors.Primary
        ArticleStatus.RETURNED -> AppColors.DangerBg to AppColors.Danger
        ArticleStatus.SIGNED -> AppColors.SuccessBg to AppColors.Success
    }
    return Triple(bg, fg, article.status.label)
}

fun articleRowMeta(article: Article, currentRole: Role? = null): List<String> {
    val pending = article.comments.count { it.status == CommentStatus.OPEN }
    val wc = article.displayWordCount
    return when (article.status) {
        ArticleStatus.RETURNED -> buildList {
            article.returnedBy?.let { add("$it 退回") } ?: add("退回修改")
            if (pending > 0) add("$pending 条意见")
            if (wc > 0) add("$wc 字")
        }
        ArticleStatus.SIGNED -> buildList {
            article.signedLine?.let { add(it) } ?: add("已终审签发")
        }
        ArticleStatus.DRAFT -> buildList {
            add(article.versionLabel)
            if (wc > 0) add("$wc 字")
            if (article.updatedAt > 0L) add(formatTime(article.updatedAt))
        }
        ArticleStatus.IN_REVIEW -> buildList {
            val h = article.handler
            if (h != null) {
                val prefix = if (currentRole != null && h.role == currentRole) "轮到你 · " else ""
                add("${prefix}${h.name}（${h.levelLabel.ifBlank { "审核" }}）")
            } else {
                add("流转审核中")
            }
            if (wc > 0) add("$wc 字")
        }
    }
}
