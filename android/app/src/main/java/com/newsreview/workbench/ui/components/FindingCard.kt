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
import com.newsreview.workbench.domain.model.EvidenceRelation
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingCategory
import com.newsreview.workbench.domain.model.FindingLevel
import com.newsreview.workbench.domain.model.VerifyStatus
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
    onJump: (() -> Unit)? = null,
    /** 这条建议是否已被采纳且未撤销（决定显示「一键采用」还是「撤销采用」）。 */
    adopted: Boolean = false,
    /** 复制建议内容：复制也要留痕（后端 COPY 记录）。 */
    onCopy: (() -> Unit)? = null,
    /** 撤销采用：把正文改回采纳前，并把这条采纳标记为已撤销。 */
    onUndo: (() -> Unit)? = null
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
            // 事实类核验优先显示「在核验什么」（人数口径 / 时间 / 职务…），其余回退到种类名。
            Tag(
                if (finding.category != FindingCategory.OTHER) finding.category.label else finding.kind.label,
                AppColors.Line,
                AppColors.InkSoft
            )
            Spacer(Modifier.weight(1f))
            statusTag(finding)?.let { (text, background, foreground) -> Tag(text, background, foreground) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            finding.title,
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.Ink,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        // 没有材料依据时不再显示「材料对照」框，避免出现空对照；问题本身仍然照常列出。
        if (finding.evidence.isNotEmpty()) MaterialCompare(finding)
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
                    if (finding.suggestions.isNotEmpty()) {
                        when {
                            adopted -> FilledTonalButton(onClick = onUndo ?: onApply) { Text("撤销采用") }
                            !finding.resolved -> {
                                FilledTonalButton(onClick = onApply) { Text("一键采用") }
                                if (onCopy != null) {
                                    OutlinedButton(onClick = onCopy) { Text("复制建议") }
                                }
                            }
                        }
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

/**
 * 右上角状态标签。人工结论（已采纳 / 已忽略）压过机器状态；服务端给了核验状态就按状态显示，
 * 本地规则引擎产出的批注没有状态，回退到「待核实」。颜色按风险分档：冲突 / 已确认偏红，
 * 证据支持偏绿，其余（缺证据、待核实、人工已忽略）走中性提示色。
 */
private fun statusTag(finding: Finding): Triple<String, Color, Color>? {
    if (finding.resolved) return Triple("已采纳", AppColors.SuccessBg, AppColors.Success)
    if (finding.ignored) return Triple("已忽略", AppColors.Line, AppColors.InkSoft)
    when (val status = finding.status) {
        VerifyStatus.CONFLICT, VerifyStatus.HUMAN_CONFIRMED ->
            return Triple(status.label, AppColors.DangerBg, AppColors.Danger)
        VerifyStatus.SUPPORTED -> return Triple(status.label, AppColors.SuccessBg, AppColors.Success)
        VerifyStatus.MISSING_EVIDENCE, VerifyStatus.NEEDS_HUMAN, VerifyStatus.HUMAN_IGNORED ->
            return Triple(status.label, AppColors.WarnBg, AppColors.Warn)
        null -> if (finding.needsConfirm) return Triple("待核实", AppColors.WarnBg, AppColors.Warn)
    }
    return null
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
            // 标签上直接标出这条材料是「支持」还是「冲突」，审核人不用读完整句才知道结论方向。
            val label = when (item.relation) {
                EvidenceRelation.CONFLICTS -> "${item.source ?: "材料"} · 冲突"
                EvidenceRelation.SUPPORTS -> "${item.source ?: "材料"} · 支持"
                EvidenceRelation.UNKNOWN -> item.source ?: "材料"
            }
            CompareLine(
                label = label,
                value = item.quote ?: item.label,
                color = AppColors.Ink,
                valueColor = if (item.relation == EvidenceRelation.CONFLICTS) AppColors.Danger else AppColors.Ink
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
