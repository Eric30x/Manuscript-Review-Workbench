package com.newsreview.workbench.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ChainMember
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 审核链带（v2 取代原来的三级圆点进度条）。
 *
 * 规则来自 DESIGN.md v2 与《前端重构文档》§1.3：链长不固定（可能两审即签发，
 * 也可能同一人二次入链），所以不再画"初审→复审→终审"三个点，而是照链数据逐个画节点。
 *
 * 画法：6dp 方点 + 级次文字 + 姓名 + 状态词，节点之间是一条 1px hairline。
 * 没有彩色圆点、没有头像圈——状态由**文字颜色**表达，不是填充色块。
 */
@Composable
fun ChainBand(
    members: List<ChainMember>,
    modifier: Modifier = Modifier,
    /** 链为空时的兜底文案（老数据没有 chain 字段）。 */
    fallbackText: String? = null
) {
    if (members.isEmpty() || (members.none { !it.isOwner } && fallbackText != null)) {
        if (fallbackText != null) {
            Text(
                fallbackText,
                modifier = modifier,
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
        }
        return
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        members.forEachIndexed { index, member ->
            if (index > 0) {
                // 节点之间只有一条 hairline，不画箭头、不填色。
                Box(
                    Modifier
                        .padding(horizontal = AppSpacing.sm)
                        .width(18.dp)
                        .height(1.dp)
                        .background(AppColors.Line)
                )
            }
            ChainNode(member)
        }
    }
}

@Composable
private fun ChainNode(member: ChainMember) {
    // 老数据里写稿人这一节点三项都叫「写稿人」（级次 / 姓名 / 状态），
    // 直接排下来会变成「写稿人 / 写稿人 写稿人」。凡是与上一行重复的字样一律不再写第二遍。
    val levelText = member.levelLabel
    val nameText = member.name.takeIf { it.isNotBlank() && it != levelText }
    val statusText = member.statusLabel.takeIf {
        it.isNotBlank() && it != levelText && it != nameText
    }
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(AppRadius.bar))
                    .background(nodeColor(member))
            )
            Spacer(Modifier.width(AppSpacing.sm))
            Text(
                levelText,
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
        }
        if (nameText != null || statusText != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                nameText?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (member.isPending) AppColors.InkSoft else AppColors.Ink,
                        fontWeight = if (member.isPending) FontWeight.Normal else FontWeight.Medium
                    )
                }
                if (nameText != null && statusText != null) Spacer(Modifier.width(AppSpacing.xs))
                statusText?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = nodeColor(member)
                    )
                }
            }
        }
    }
}

/** 链节点的语义文字色。只有"状态词"才着色，点本身退到几乎无色。 */
private fun nodeColor(member: ChainMember): Color = when {
    member.isReturned -> AppColors.Danger
    member.isSigned -> AppColors.Success
    member.isDone -> AppColors.Success
    member.isPending -> AppColors.Primary
    else -> AppColors.InkFaint
}

/** 链上"还有人没走完"时给一句扫读用的短句，放在链带下方。 */
fun chainProgressText(status: ArticleStatus, members: List<ChainMember>): AnnotatedString {
    val reviewers = members.filter { !it.isOwner }
    return when {
        status == ArticleStatus.SIGNED -> metas("已签发", "链上共 ${reviewers.size} 位审稿人")
        reviewers.isEmpty() -> metaLine("还没有审稿人入链")
        else -> metas("链上 ${reviewers.size} 人", "已过 ${reviewers.count { it.isDone || it.isSigned }} 人")
    }
}
