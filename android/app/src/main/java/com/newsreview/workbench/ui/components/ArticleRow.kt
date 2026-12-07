package com.newsreview.workbench.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/*
 * 稿件行卡（v3 P1 工作台 / P2 稿件列表共用一套）。
 * 左边标题 + 第二行"为什么它在我这儿"，右边一枚状态胶囊；列表页多一列日期。
 * 两处必须长得一样，所以抽到这里，谁都不许再各画一份。
 */

/**
 * 一行稿件。
 *
 * @param dateLabel 传了就在右侧上方显示日期（P2 稿件列表带日期，P1 工作台不带）。
 */
@Composable
fun ArticleRow(
    article: Article,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dateLabel: String? = null
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    article.title,
                    style = AppType.rowTitle,
                    color = AppColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = metas(articleRowMeta(article)),
                    style = AppType.meta,
                    color = AppColors.InkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(AppSpacing.md))
            if (dateLabel == null) {
                ArticleStatusPill(article)
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(dateLabel, style = AppType.meta, color = AppColors.InkFaint)
                    Spacer(Modifier.height(6.dp))
                    ArticleStatusPill(article)
                }
            }
        }
    }
}

/**
 * 行右侧的状态胶囊。审核中的稿子按"卡在哪一级"显形（待初审 / 待复审 / 待终审）——
 * 这是 v3 的关键信息：不写"审核中"，写"现在等谁"。
 */
@Composable
fun ArticleStatusPill(article: Article, modifier: Modifier = Modifier) {
    val (bg, fg, text) = statusPillSpec(article)
    Tag(text, bg, fg, modifier)
}

private fun statusPillSpec(article: Article): Triple<Color, Color, String> {
    if (article.status == ArticleStatus.IN_REVIEW) {
        return when (article.currentStep) {
            ReviewStep.FIRST -> Triple(AppColors.WarnBg, AppColors.Warn, "待初审")
            ReviewStep.SECOND -> Triple(AppColors.WarnBg, AppColors.Warn, "待复审")
            ReviewStep.FINAL -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "待终审")
            null -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "审核中")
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

/** 三级审核的短称呼：初审 / 复审 / 终审。界面上一律用短的，全称只留在流转记录里。 */
private fun stepShort(step: ReviewStep?): String = when (step) {
    ReviewStep.FIRST -> "初审"
    ReviewStep.SECOND -> "复审"
    ReviewStep.FINAL -> "终审"
    null -> "处理"
}

/** 状态词：退回 → 「已退回」；轮到我 → 「等你初审」。 */
private fun waitingWord(article: Article): String = when {
    article.status == ArticleStatus.RETURNED -> "已退回"
    article.status == ArticleStatus.SIGNED -> "已签发"
    article.status == ArticleStatus.DRAFT -> "草稿"
    else -> "等你" + stepShort(article.currentStep)
}

/** 行里的灰色第二行：永远回答"为什么它在我这儿"——等谁、第几轮、上一位怎么处理。 */
fun articleRowMeta(article: Article): List<String> {
    val pending = article.comments.count { it.status == CommentStatus.OPEN }
    return when {
        article.status == ArticleStatus.RETURNED -> buildList {
            add(waitingWord(article))
            article.returnedBy?.let { add("$it 退回") }
            if (pending > 0) add("要你改 $pending 处")
        }
        article.status == ArticleStatus.SIGNED -> buildList {
            add("已签发")
            article.signLineText?.let { add("已写署名行") }
        }
        article.status == ArticleStatus.DRAFT -> listOf("草稿未提交", "更新 ${formatTime(article.updatedAt)}")
        else -> buildList {
            add(waitingWord(article))
            add("第 ${article.checkRound ?: 1} 轮")
            val done = article.chain.lastOrNull { it.status == "DONE" && it.role != Role.WRITER }
            if (done != null) add("${done.name} 已通过${done.levelLabel}")
            else article.chain.firstOrNull { it.role == Role.WRITER }?.let { add("${it.name} 已提交") }
        }
    }
}
