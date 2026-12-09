package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.sp
import com.newsreview.workbench.domain.model.Evidence
import com.newsreview.workbench.domain.model.EvidenceRelation
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingCategory
import com.newsreview.workbench.domain.model.FindingKind
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 3 秒扫懂的移动端 AI 批注卡（参考 Grammarly / Notion 移动端校对体验）：
 * 1. 第一眼看结论：严重度色点 + 精炼问题简类（如：禁用词 / 数字不一致）+ 段落位置，零标签堆砌
 * 2. 第二眼看改法：直观 Diff 对比块「原句（浅红删除线）→ 建议改为（浅绿高亮）」
 * 3. 长文本渐进披露：详细修改理由、规则来源与参考材料证据默认折叠在「查看依据 ⌄」中，彻底消除文字墙
 * 4. 呼吸感与主次操作：1.55x 舒适行距，「一键采用」主按钮清晰突出，次级操作收进「忽略」与「⋯」轻菜单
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
    var showEvidence by remember(finding.id) { mutableStateOf(false) }
    var moreOpen by remember(finding.id) { mutableStateOf(false) }

    val (sevColor, sevText) = when (finding.risk) {
        "HIGH" -> AppColors.Danger to "高风险"
        "LOW" -> AppColors.Primary to "优化建议"
        else -> AppColors.Warn to "待关注"
    }

    val shortType = shortIssueCategory(finding)
    val directRep = finding.directReplacement
    val suggestionText = finding.suggestions.firstOrNull()?.takeIf { it.isNotBlank() }
    val hasDetails = finding.detail.isNotBlank() || finding.evidence.isNotEmpty()
    val isApplied = adopted || finding.isFixed

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isDimmed) 0.62f else 1f),
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.CardBg,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isApplied -> AppColors.Success.copy(alpha = 0.28f)
                finding.risk == "HIGH" && finding.isOpen -> AppColors.Danger.copy(alpha = 0.22f)
                else -> AppColors.Line
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 第一眼看结论：严重度色标 + 问题简类 + 段落，右侧仅展示单状态
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isApplied) AppColors.Success else sevColor)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = shortType,
                    style = AppType.rowTitle,
                    color = AppColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "第 ${finding.paragraphIndex + 1} 段",
                    style = AppType.ledger,
                    color = AppColors.InkFaint
                )
                Spacer(Modifier.weight(1f))
                val resolvedBadge = statusTag(finding)
                if (resolvedBadge != null) {
                    val (label, bg, fg) = resolvedBadge
                    Tag(label, bg, fg)
                } else {
                    Text(
                        text = sevText,
                        style = AppType.pill,
                        color = sevColor
                    )
                }
            }

            // 简明一句话核心结论（舒适 1.55x 行距）
            if (finding.title.isNotBlank()) {
                Text(
                    text = finding.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        lineHeight = 22.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = AppColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 2. 第二眼看改法：直观 Diff 对比块（原句浅红删除线 → 建议浅绿高亮）
            if (finding.quote.isNotBlank() || suggestionText != null) {
                DiffCompareBlock(
                    quote = finding.quote,
                    replacement = directRep,
                    advisorySuggestion = if (directRep == null) suggestionText else null,
                    applied = isApplied
                )
            }

            // 3. 长文本渐进披露：理由、引擎来源与参考材料依据默认折叠，消除文字墙
            if (hasDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showEvidence = !showEvidence }
                            .padding(vertical = 2.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = when {
                                showEvidence -> "收起依据"
                                finding.evidence.isNotEmpty() -> "查看依据（含 ${finding.evidence.size} 条材料对照）"
                                else -> "查看依据"
                            },
                            style = AppType.meta,
                            color = AppColors.InkSoft,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = if (showEvidence) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = AppColors.InkFaint,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = showEvidence,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(AppRadius.btn))
                                .background(AppColors.NoteBg)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (finding.detail.isNotBlank()) {
                                Text(
                                    text = finding.detail,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 21.5.sp
                                    ),
                                    color = AppColors.InkSoft
                                )
                            }
                            if (finding.evidence.isNotEmpty()) {
                                HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
                                finding.evidence.forEach { ev -> EvidenceLine(ev) }
                            }
                            val engineLabel = if (finding.source == "AI") "AI 精读" else "规则秒检"
                            val roundLabel = if (finding.round > 1) " · 第 ${finding.round} 轮" else ""
                            val anchorHint = when (finding.anchorState) {
                                "LOST" -> " · 原句已改写"
                                "MOVED" -> " · 已自动重定位"
                                else -> ""
                            }
                            Text(
                                text = "来源：$engineLabel$roundLabel$anchorHint",
                                style = AppType.ledger,
                                color = AppColors.InkFaint
                            )
                        }
                    }
                }
            }

            // 4. 主次分明的操作行：「一键采用」最清晰，次级操作轻量收起
            if (showActions || onJump != null) {
                HorizontalDivider(thickness = 1.dp, color = AppColors.Line.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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

                    if (showActions && !isLost && !isApplied) {
                        Text(
                            text = if (finding.isIgnoredState) "恢复" else "忽略",
                            style = MaterialTheme.typography.labelMedium,
                            color = AppColors.InkFaint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onToggleIgnore)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    // 次级操作收入「⋯」轻菜单，告别密密麻麻双行按钮
                    if (showActions && !isLost) {
                        Box {
                            IconButton(
                                onClick = { moreOpen = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.MoreHoriz,
                                    contentDescription = "更多操作",
                                    tint = AppColors.InkSoft,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = moreOpen,
                                onDismissRequest = { moreOpen = false },
                                containerColor = AppColors.CardBg
                            ) {
                                if (onCopy != null && (directRep != null || suggestionText != null)) {
                                    DropdownMenuItem(
                                        text = { Text("复制建议") },
                                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            moreOpen = false
                                            onCopy()
                                        }
                                    )
                                }
                                if (onMarkVerify != null && !isApplied) {
                                    DropdownMenuItem(
                                        text = { Text(if (finding.isVerifyMarked) "取消待核实" else "标为待核实") },
                                        leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null, tint = AppColors.Warn, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            moreOpen = false
                                            onMarkVerify()
                                        }
                                    )
                                }
                                if (onMarkConfirm != null && !isApplied) {
                                    DropdownMenuItem(
                                        text = { Text(if (finding.isConfirmedState) "取消已确认" else "标记人工已核") },
                                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = AppColors.Success, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            moreOpen = false
                                            onMarkConfirm()
                                        }
                                    )
                                }
                                if (!isApplied) {
                                    DropdownMenuItem(
                                        text = { Text("转为人工批注") },
                                        leadingIcon = { Icon(Icons.Outlined.AddComment, contentDescription = null, tint = AppColors.Primary, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            moreOpen = false
                                            onComment()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(if (finding.isIgnoredState) "恢复显示" else "忽略此条") },
                                    leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = AppColors.InkSoft, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        moreOpen = false
                                        onToggleIgnore()
                                    }
                                )
                            }
                        }
                    }

                    // 主操作按钮：最清晰、一眼可点
                    if (showActions) {
                        if (isApplied) {
                            OutlinedButton(
                                onClick = { (onUndo ?: onApply).invoke() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(36.dp),
                                shape = RoundedCornerShape(AppRadius.chip),
                                border = BorderStroke(1.dp, AppColors.Line)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = null, modifier = Modifier.size(15.dp), tint = AppColors.InkSoft)
                                Spacer(Modifier.width(5.dp))
                                Text("撤销还原", style = AppType.pill, color = AppColors.InkSoft)
                            }
                        } else if (!isLost && (directRep != null || suggestionText != null)) {
                            if (canEdit && directRep != null) {
                                Button(
                                    onClick = onApply,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                    modifier = Modifier.height(36.dp),
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.Primary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("一键采用", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = onApply,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.height(36.dp),
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = AppColors.PrimaryContainer,
                                        contentColor = AppColors.Primary
                                    )
                                ) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("采用建议", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 直观 Diff 对比块：
 * 上层浅红底+删除线展示原句片段，下层浅绿底+加粗高亮展示建议改为，1 秒看懂怎么改。
 */
@Composable
private fun DiffCompareBlock(
    quote: String,
    replacement: String?,
    advisorySuggestion: String?,
    applied: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (quote.isNotBlank()) {
            val isDirectSwap = replacement != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppRadius.tile))
                    .background(if (isDirectSwap) AppColors.DiffDelBg else AppColors.Surface2)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isDirectSwap) AppColors.Danger.copy(alpha = 0.14f) else AppColors.Line)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "原句",
                        style = AppType.navLabel,
                        color = if (isDirectSwap) AppColors.DiffDelText else AppColors.InkSoft,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = quote,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        textDecoration = if (isDirectSwap) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (isDirectSwap) AppColors.DiffDelText else AppColors.Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        val targetText = replacement ?: advisorySuggestion
        if (targetText != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppRadius.tile))
                    .background(AppColors.DiffAddBg)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(AppColors.Success.copy(alpha = 0.16f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (replacement != null) "改为" else "建议",
                        style = AppType.navLabel,
                        color = AppColors.DiffAddText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = targetText.ifEmpty { "（建议删去）" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = AppColors.DiffAddText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (applied) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "已采用",
                        tint = AppColors.Success,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp)
                    )
                }
            }
        }
    }
}

private fun shortIssueCategory(finding: Finding): String = when (finding.category) {
    FindingCategory.TYPO -> "错别字"
    FindingCategory.SENSITIVE -> "禁用词"
    FindingCategory.WORDING -> "规范表述"
    FindingCategory.ANONYMIZE -> "匿名提示"
    FindingCategory.PUNCT -> "标点格式"
    FindingCategory.COUNT -> "数字不一致"
    FindingCategory.TIME -> "时间核验"
    FindingCategory.LOCATION -> "地点核验"
    FindingCategory.PERSON -> "人名职务"
    FindingCategory.QUOTE -> "引语核验"
    FindingCategory.SUPPORT -> "事实支撑"
    FindingCategory.STRUCTURE -> "结构导向"
    FindingCategory.OTHER -> when (finding.kind) {
        FindingKind.TYPO -> "错别字"
        FindingKind.BANNED_WORD -> "禁用词"
        FindingKind.STYLE -> "规范表述"
        FindingKind.CONSISTENCY -> "数据一致"
        FindingKind.FACT_SUPPORT -> "事实支撑"
        FindingKind.CLARITY -> "表述清晰"
        FindingKind.STRUCTURE -> "结构导向"
    }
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

private fun statusTag(finding: Finding): Triple<String, Color, Color>? {
    if (finding.anchorState == "LOST") {
        return Triple("已消解", AppColors.SuccessBg, AppColors.Success)
    }
    finding.disposition?.let { disp ->
        return when (disp.state) {
            "FIXED" -> Triple("已采用", AppColors.SuccessBg, AppColors.Success)
            "CONFIRMED" -> Triple("已确认", AppColors.SuccessBg, AppColors.Success)
            "VERIFY" -> Triple("待核实", AppColors.WarnBg, AppColors.Warn)
            "IGNORED" -> Triple("已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
            else -> null
        }
    }
    if (finding.resolved) return Triple("已采用", AppColors.SuccessBg, AppColors.Success)
    if (finding.ignored) return Triple("已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
    return when (finding.status) {
        VerifyStatus.CONFLICT -> Triple("证据冲突", AppColors.DangerBg, AppColors.Danger)
        VerifyStatus.HUMAN_CONFIRMED -> Triple("已确认", AppColors.SuccessBg, AppColors.Success)
        VerifyStatus.HUMAN_IGNORED -> Triple("已忽略", AppColors.SurfaceSunken, AppColors.InkFaint)
        else -> null
    }
}

@Composable
private fun EvidenceLine(ev: Evidence) {
    val accent = when (ev.relation) {
        EvidenceRelation.CONFLICTS -> AppColors.Danger
        EvidenceRelation.SUPPORTS -> AppColors.Success
        EvidenceRelation.UNKNOWN -> AppColors.InkSoft
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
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
        Text("“$quote”", style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp), color = AppColors.Ink)
        if (evidence.isNotEmpty()) {
            HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
            evidence.forEach { EvidenceLine(it) }
        }
    }
}
