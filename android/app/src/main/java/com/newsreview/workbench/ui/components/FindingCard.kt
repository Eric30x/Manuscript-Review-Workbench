package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Evidence
import com.newsreview.workbench.domain.model.EvidenceRelation
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingCategory
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 商业级 AI 审稿批注卡：
 * - 顶部：风险级别（高风险/中风险/建议）+ 来源标签（规则秒检 / AI 精读）+ 轮次 + 处置态胶囊
 * - 中部：问题标题 + 原句对照（含直接替换预览 `原句 → 替换词`）+ 材料证据对照 + 理由与修改建议
 * - 底部：顺手工具条 —— 定位原句 / 一键改入正文（或撤销）/ 复制 / 标待核实 / 确认 / 忽略 / 转人工批注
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
    adopted: Boolean = false,
    onCopy: (() -> Unit)? = null,
    onUndo: (() -> Unit)? = null,
    canEdit: Boolean = showActions,
    onMarkVerify: (() -> Unit)? = null,
    onMarkConfirm: (() -> Unit)? = null
) {
    val isLost = finding.anchorState == "LOST"
    val isDimmed = finding.isIgnoredState || isLost

    val (riskBg, riskFg, riskLabel) = when (finding.risk) {
        "HIGH" -> Triple(AppColors.DangerBg, AppColors.Danger, "高风险")
        "LOW" -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "建议")
        else -> Triple(AppColors.WarnBg, AppColors.Warn, "待关注")
    }

    val (srcBg, srcFg, srcLabel) = if (finding.source == "AI") {
        Triple(AppColors.AiBg, AppColors.Ai, "AI 精读")
    } else {
        Triple(AppColors.SurfaceSunken, AppColors.InkSoft, "规则秒检")
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isDimmed) 0.62f else 1f),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                finding.isFixed -> AppColors.Success.copy(alpha = 0.35f)
                finding.isVerifyMarked -> AppColors.Warn.copy(alpha = 0.45f)
                finding.risk == "HIGH" && finding.isOpen -> AppColors.Danger.copy(alpha = 0.32f)
                else -> AppColors.Line
            }
        )
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            // 第一行：风险 + 来源 + 分类 + 处置状态
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Tag(riskLabel, riskBg, riskFg)
                Tag(srcLabel, srcBg, srcFg)
                if (finding.round > 1) {
                    Tag("第 ${finding.round} 轮", AppColors.SurfaceSunken, AppColors.InkFaint)
                }
                Spacer(Modifier.weight(1f))
                statusTag(finding)?.let { (text, bg, fg) -> Tag(text, bg, fg) }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = finding.title,
                style = AppType.rowTitle,
                color = AppColors.Ink
            )
            if (finding.detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = finding.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
            }

            // 原文引用 / 直接替换对照框
            if (finding.quote.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                val rep = finding.directReplacement
                if (rep != null) {
                    ReplacementCompareBox(quote = finding.quote, replacement = rep, applied = finding.isFixed || adopted)
                } else {
                    QuoteBox(finding.quote)
                }
            }

            // 参考材料证据对照
            if (finding.evidence.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                MaterialCompare(finding)
            }

            // 修改建议说明
            val sug = finding.suggestions.firstOrNull()
            if (!sug.isNullOrBlank() && sug != finding.directReplacement) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "建议：$sug",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Ai,
                    fontWeight = FontWeight.Medium
                )
            }

            // 元信息：分类 | 段落 | 字数 | 锚点提示
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (finding.category != FindingCategory.OTHER) finding.category.label else finding.kind.label,
                    style = AppType.ledger,
                    color = AppColors.InkFaint
                )
                MetaSep()
                Text(
                    text = "第 ${finding.paragraphIndex + 1} 段",
                    style = AppType.ledger,
                    color = AppColors.InkFaint
                )
                if (isLost) {
                    MetaSep()
                    Text("原句已改写", style = AppType.ledger, color = AppColors.Success)
                } else if (finding.anchorState == "MOVED") {
                    MetaSep()
                    Text("已自动重定位", style = AppType.ledger, color = AppColors.Primary)
                }
            }

            // 交互操作行
            if (showActions || onJump != null) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onJump != null && !isLost) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onJump)
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LocateMark()
                            Spacer(Modifier.width(5.dp))
                            Text("定位", style = MaterialTheme.typography.labelMedium, color = AppColors.InkSoft)
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (showActions) {
                        if (adopted || finding.isFixed) {
                            OutlinedButton(
                                onClick = { (onUndo ?: onApply).invoke() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(AppRadius.chip),
                                border = BorderStroke(1.dp, AppColors.Line)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = null, modifier = Modifier.size(14.dp), tint = AppColors.InkSoft)
                                Spacer(Modifier.width(4.dp))
                                Text("撤销还原", style = AppType.pill, color = AppColors.InkSoft)
                            }
                        } else if (!isLost && (finding.directReplacement != null || finding.suggestions.isNotEmpty())) {
                            if (onCopy != null) {
                                IconButton(
                                    onClick = onCopy,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "复制建议",
                                        tint = AppColors.InkSoft,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (canEdit && finding.directReplacement != null) {
                                Button(
                                    onClick = onApply,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp),
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.Ai,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("一键改入正文", style = AppType.pill)
                                }
                            } else if (finding.suggestions.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = onApply,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp),
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = AppColors.AiBg,
                                        contentColor = AppColors.Ai
                                    )
                                ) {
                                    Text("采纳留痕", style = AppType.pill)
                                }
                            }
                        }
                    }
                }

                // 二级轻量处置行：标待核实 / 已确认 / 忽略 / 转批注
                if (showActions && !isLost) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (onMarkVerify != null && !finding.isFixed) {
                            SmallActionLink(
                                label = if (finding.isVerifyMarked) "取消待核实" else "标待核实",
                                color = if (finding.isVerifyMarked) AppColors.Warn else AppColors.InkFaint,
                                onClick = onMarkVerify
                            )
                        }
                        if (onMarkConfirm != null && !finding.isFixed) {
                            SmallActionLink(
                                label = if (finding.isConfirmedState) "取消已确认" else "标记已核",
                                color = if (finding.isConfirmedState) AppColors.Success else AppColors.InkFaint,
                                onClick = onMarkConfirm
                            )
                        }
                        SmallActionLink(
                            label = if (finding.isIgnoredState) "恢复显示" else "忽略",
                            color = AppColors.InkFaint,
                            onClick = onToggleIgnore
                        )
                        if (!finding.isFixed) {
                            SmallActionLink(
                                label = "转人工批注",
                                color = AppColors.Primary,
                                onClick = onComment
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallActionLink(label: String, color: Color, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp)
    )
}

@Composable
private fun ReplacementCompareBox(quote: String, replacement: String, applied: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.chip))
            .background(AppColors.Surface2)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = quote,
            style = MaterialTheme.typography.bodySmall.copy(
                textDecoration = TextDecoration.LineThrough
            ),
            color = AppColors.Danger,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Text("→", style = MaterialTheme.typography.labelMedium, color = AppColors.InkFaint)
        Text(
            text = replacement.ifEmpty { "（删去）" },
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.Success,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (applied) {
            Icon(Icons.Outlined.Check, contentDescription = null, tint = AppColors.Success, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun MetaSep() {
    Box(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .width(1.dp)
            .height(10.dp)
            .background(AppColors.LineStrong)
    )
}

@Composable
private fun LocateMark() {
    Canvas(Modifier.size(14.dp)) {
        val c = center
        val r = size.minDimension * 0.34f
        drawCircle(color = AppColors.InkSoft, radius = r, center = c, style = Stroke(width = 1.4.dp.toPx()))
        drawCircle(color = AppColors.Primary, radius = r * 0.36f, center = c)
    }
}

@Composable
private fun QuoteBox(quote: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.chip))
            .background(AppColors.Surface2)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AppColors.Ai.copy(alpha = 0.6f))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "“$quote”",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.Ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun statusTag(finding: Finding): Triple<String, Color, Color>? {
    if (finding.anchorState == "LOST") {
        return Triple("已修改消解", AppColors.SuccessBg, AppColors.Success)
    }
    finding.disposition?.let { disp ->
        return when (disp.state) {
            "FIXED" -> Triple("已改入正文", AppColors.SuccessBg, AppColors.Success)
            "CONFIRMED" -> Triple("人工已确认", AppColors.SuccessBg, AppColors.Success)
            "VERIFY" -> Triple("待人工核实", AppColors.WarnBg, AppColors.Warn)
            "IGNORED" -> Triple("已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
            else -> null
        }
    }
    if (finding.resolved) return Triple("已采纳", AppColors.SuccessBg, AppColors.Success)
    if (finding.ignored) return Triple("已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
    return when (finding.status) {
        VerifyStatus.CONFLICT -> Triple("证据冲突", AppColors.DangerBg, AppColors.Danger)
        VerifyStatus.SUPPORTED -> Triple("证据支持", AppColors.SuccessBg, AppColors.Success)
        VerifyStatus.MISSING_EVIDENCE -> Triple("缺乏依据", AppColors.WarnBg, AppColors.Warn)
        VerifyStatus.NEEDS_HUMAN -> Triple("待核实", AppColors.WarnBg, AppColors.Warn)
        VerifyStatus.HUMAN_CONFIRMED -> Triple("人工已确认", AppColors.SuccessBg, AppColors.Success)
        VerifyStatus.HUMAN_IGNORED -> Triple("人工已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
        null -> if (finding.needsConfirm) Triple("待核实", AppColors.WarnBg, AppColors.Warn) else null
    }
}

@Composable
private fun MaterialCompare(finding: Finding) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.chip))
            .background(AppColors.NoteBg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "证据溯源",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint,
            fontWeight = FontWeight.SemiBold
        )
        finding.evidence.forEach { ev ->
            EvidenceLine(ev)
        }
    }
}

@Composable
private fun EvidenceLine(ev: Evidence) {
    val accent = when (ev.relation) {
        EvidenceRelation.CONFLICTS -> AppColors.Danger
        EvidenceRelation.SUPPORTS -> AppColors.Success
        EvidenceRelation.UNKNOWN -> AppColors.InkSoft
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = ev.source ?: ev.label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "· ${ev.relation.label}",
                style = MaterialTheme.typography.labelSmall,
                color = accent
            )
        }
        val q = ev.quote?.takeIf { it.isNotBlank() }
        if (q != null) {
            Text(
                text = q,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.InkSoft,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MaterialCompareBox(
    paragraphIndex: Int = 0,
    quote: String,
    evidence: List<Evidence>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.chip))
            .background(AppColors.NoteBg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("第 ${paragraphIndex + 1} 段原句", style = MaterialTheme.typography.labelSmall, color = AppColors.InkFaint)
        Text("“$quote”", style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
        if (evidence.isNotEmpty()) {
            HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
            evidence.forEach { EvidenceLine(it) }
        }
    }
}
