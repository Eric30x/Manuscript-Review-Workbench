package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.drawscope.Stroke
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
        FindingLevel.L3 -> AppColors.AiBg to AppColors.Ai
    }
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.Top) {
            LevelBadge(finding.level.label, levelBg, levelFg)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    finding.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    finding.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
            }
            statusTag(finding)?.let { (text, background, foreground) -> Tag(text, background, foreground) }
        }

        if (finding.quote.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            QuoteBox(finding.quote)
        }

        // 没有材料依据时不再显示「材料对照」框，避免出现空对照；问题本身仍然照常列出。
        if (finding.evidence.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MaterialCompare(finding)
        }

        if (finding.suggestions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "建议改法：" + finding.suggestions.joinToString("；"),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.Ai
            )
        }

        // 段落信息：类别 / 第几段 / 多少字。分隔一律用浅灰竖线，不用中圆点。
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (finding.category != FindingCategory.OTHER) finding.category.label else finding.kind.label,
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
            MetaSep()
            Text(
                "第 " + (finding.paragraphIndex + 1) + " 段",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
            MetaSep()
            Text(
                finding.quote.length.toString() + " 字",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
        }

        if (showActions || onJump != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 「定位到原句」是裸露文字 + 左侧定位符号，不做成按钮（批注 4）。
                if (onJump != null) {
                    Row(
                        modifier = Modifier
                            .clickable(onClick = onJump)
                            .padding(vertical = 8.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocateMark()
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "定位到原句",
                            style = MaterialTheme.typography.labelMedium,
                            color = AppColors.InkSoft
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                if (showActions && finding.suggestions.isNotEmpty()) {
                    if (adopted) {
                        BareAction("撤销", AppColors.InkSoft) { (onUndo ?: onApply).invoke() }
                    } else if (!finding.resolved) {
                        if (onCopy != null) BareAction("复制", AppColors.InkSoft, onCopy)
                        TextButton(onClick = onApply, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(
                                "一键采用",
                                style = MaterialTheme.typography.labelMedium,
                                color = AppColors.Primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = AppColors.Primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            if (showActions) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onToggleIgnore, contentPadding = PaddingValues(0.dp)) {
                        Text(
                            if (finding.ignored) "恢复这条" else "忽略这条",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkFaint
                        )
                    }
                    if (!finding.resolved) {
                        Spacer(Modifier.width(14.dp))
                        TextButton(onClick = onComment, contentPadding = PaddingValues(0.dp)) {
                            Text(
                                "加批注",
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkFaint
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 级别小方块：必改 / 建议 / 参考（对齐 Figma .lv，11px 700，radius 7）。 */
@Composable
private fun LevelBadge(text: String, background: Color, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = foreground,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 引文框：左 3dp 主色竖线 + 浅底，读起来就是"被引用的那句原话"。 */
@Composable
private fun QuoteBox(quote: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.Surface2)
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(AppColors.Primary)
        )
        Text(
            quote,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.Ink
        )
    }
}

/** 行内浅灰竖线分隔符。 */
@Composable
private fun MetaSep() {
    Box(
        Modifier
            .padding(horizontal = 7.dp)
            .width(1.dp)
            .height(10.dp)
            .background(AppColors.LineStrong)
    )
}

/** 「定位到原句」左侧那个符号：一个准星（外圈 + 中心点）。 */
@Composable
private fun LocateMark() {
    Canvas(modifier = Modifier.size(14.dp)) {
        val r = size.minDimension / 2f
        drawCircle(color = AppColors.InkSoft, radius = r - 1f, style = Stroke(width = 1.4f))
        drawCircle(color = AppColors.InkSoft, radius = r * 0.32f)
    }
}

/** 裸露的文字动作，不带边框不带底。 */
@Composable
private fun BareAction(label: String, color: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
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
