package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Evidence
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingLevel
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 一条 AI 批注。顺序固定为：级别 / 类型 → 标题 → 材料对照 → 说明 → 建议改法 → 动作。
 *
 * 这里刻意不显示「把握度 = 依据增量之和」这类内部算法：审核人要看的是
 * 「稿子这么写，材料里是怎么写的」，所以两行材料对照比一个分数有用得多。
 */
@Composable
fun FindingCard(
    finding: Finding,
    showActions: Boolean,
    onApply: () -> Unit,
    onToggleIgnore: () -> Unit,
    onComment: () -> Unit,
    modifier: Modifier = Modifier,
    onJump: (() -> Unit)? = null
) {
    val (levelBg, levelFg) = when (finding.level) {
        FindingLevel.L1 -> AppColors.DangerBg to AppColors.Danger
        FindingLevel.L2 -> AppColors.WarnBg to AppColors.Warn
        FindingLevel.L3 -> AppColors.PrimaryContainer to AppColors.Primary
    }
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag(finding.level.label, levelBg, levelFg)
            Spacer(Modifier.width(6.dp))
            Tag(finding.kind.label, AppColors.Line, AppColors.InkSoft)
            Spacer(Modifier.weight(1f))
            when {
                finding.resolved -> Tag("已采纳", AppColors.SuccessBg, AppColors.Success)
                finding.ignored -> Tag("已忽略", AppColors.Line, AppColors.InkSoft)
                finding.needsConfirm -> Tag("待核实", AppColors.WarnBg, AppColors.Warn)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            finding.title,
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.Ink,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        MaterialCompare(finding)
        Spacer(Modifier.height(8.dp))
        Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
        if (finding.suggestions.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "建议改法：${finding.suggestions.joinToString("；")}",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Primary
            )
        }
        if (showActions || onJump != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onJump != null) {
                    OutlinedButton(onClick = onJump) { Text("定位原文") }
                }
                if (showActions) {
                    if (finding.suggestions.isNotEmpty() && !finding.resolved) {
                        FilledTonalButton(onClick = onApply) { Text("采纳建议") }
                    }
                    OutlinedButton(onClick = onToggleIgnore) {
                        Text(if (finding.ignored) "恢复" else "忽略")
                    }
                    if (!finding.resolved) {
                        TextButton(onClick = onComment) { Text("加批注") }
                    }
                }
            }
        }
    }
}

/** 材料对照：上排是稿件原文，下面每一排是一条可核查的材料依据。 */
@Composable
private fun MaterialCompare(finding: Finding) {
    MaterialCompareBox(
        paragraphIndex = finding.paragraphIndex,
        quote = finding.quote,
        evidence = finding.evidence
    )
}

/**
 * 材料对照框本体。离线报告和服务端报告共用，
 * 保证「稿件这么写 / 材料这么写」这组对照在两处长得一模一样。
 */
@Composable
fun MaterialCompareBox(
    paragraphIndex: Int,
    quote: String,
    evidence: List<Evidence>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.inner))
            .background(AppColors.NoteBg)
            .border(1.dp, AppColors.Line, RoundedCornerShape(AppRadius.inner))
            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
    ) {
        Text(
            "第 ${paragraphIndex + 1} 段",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint
        )
        CompareLine("稿件", quote, AppColors.Ink, AppColors.MarkRed)
        evidence.forEach { item ->
            CompareLine(
                label = item.source ?: "材料",
                value = item.quote ?: item.label,
                color = AppColors.Ink
            )
        }
    }
}

@Composable
private fun CompareLine(label: String, value: String, color: Color, valueColor: Color = color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.InkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(84.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = valueColor,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}
