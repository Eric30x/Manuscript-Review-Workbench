package com.newsreview.workbench.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.newsreview.workbench.domain.model.EvidenceRelation
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/*
 * 文档阅读视图：把稿件当成"一张纸"来读，对齐大家在 Word / WPS 里的阅读习惯
 * —— 白纸、居中标题、正文首行缩进两格、两端对齐、行距放宽。
 * 唯一的增量是：有疑点的字句在正文里就带底色，点一下弹出证据对照，不用先在
 * 列表里找问题再回正文定位。正文本身仍然是只读的，AI 不能改稿。
 */

/** 正文首行缩进两个全角空格，和 Word 中文排版的"首行缩进 2 字符"视觉一致。 */
private const val PARA_INDENT = "　　"

/**
 * 正文排版 v3：字号来自 `AppType.documentSizes` 四档（默认 17sp），行高按 1.8 倍走，两端对齐，
 * 字体走衬线（Noto Serif SC）—— Figma P3 / P5 里稿件正文是"印刷品"，不是界面文字。
 * 行宽由容器宽度控制（窄屏 390 约 20 个中文字符，桌面 680dp 约 38 个）。
 */
fun docBodyStyle(fontSize: TextUnit = 17.sp): TextStyle = TextStyle(
    fontFamily = AppType.docSerif,
    fontSize = fontSize,
    lineHeight = fontSize * 1.8f,
    color = AppColors.Ink,
    textAlign = TextAlign.Justify
)

/**
 * 克制正文底纹：仅作轻盈提示（配合下方彩色细下划线），绝不大面积刺眼标红影响通读。
 */
fun markerBg(status: VerifyStatus?): Color = when (status) {
    VerifyStatus.CONFLICT, VerifyStatus.HUMAN_CONFIRMED -> AppColors.Danger.copy(alpha = 0.08f)
    VerifyStatus.SUPPORTED -> AppColors.Success.copy(alpha = 0.08f)
    else -> AppColors.Warn.copy(alpha = 0.09f)
}

/** 按风险/核验状态取正文彩色细下划线颜色。 */
fun findingUnderlineColor(finding: Finding): Color = when {
    finding.isFixed -> AppColors.Success.copy(alpha = 0.55f)
    finding.risk == "HIGH" || finding.status == VerifyStatus.CONFLICT -> AppColors.Danger.copy(alpha = 0.78f)
    finding.risk == "LOW" -> AppColors.Primary.copy(alpha = 0.65f)
    else -> AppColors.Warn.copy(alpha = 0.78f)
}

fun findingSoftTint(finding: Finding, active: Boolean): Color {
    val alpha = if (active) 0.20f else 0.07f
    return when {
        finding.isFixed -> AppColors.Success.copy(alpha = if (active) 0.16f else 0.06f)
        finding.risk == "HIGH" || finding.status == VerifyStatus.CONFLICT -> AppColors.Danger.copy(alpha = alpha)
        finding.risk == "LOW" -> AppColors.Primary.copy(alpha = alpha)
        else -> AppColors.Warn.copy(alpha = alpha)
    }
}

/** 按核验状态给弹层里的状态词配色（弹层里的状态是"文字色"，不是填充色）。 */
fun statusMarkColors(status: VerifyStatus?): Pair<Color, Color> = when (status) {
    VerifyStatus.CONFLICT, VerifyStatus.HUMAN_CONFIRMED -> AppColors.Danger to AppColors.DangerBg
    VerifyStatus.SUPPORTED -> AppColors.Success to AppColors.SuccessBg
    else -> AppColors.Warn to AppColors.WarnBg
}

/**
 * 正文标注的下划线颜色（v2 唯一授权多色的地方，颜色在这里是"这一条属于哪一类"的图例）。
 * 冲突 / 已确认 → 砖红；待核实 → 琥珀；有证据支持 → 绿。
 */
fun statusUnderlineColor(status: VerifyStatus?): Color = when (status) {
    VerifyStatus.CONFLICT, VerifyStatus.HUMAN_CONFIRMED -> AppColors.Danger
    VerifyStatus.SUPPORTED -> AppColors.Success
    else -> AppColors.Warn
}

/** 把一条批注锚定回本段正文的字符区间。优先按原句匹配，退回模型给的 start/end。 */
private fun locateSpan(text: String, finding: Finding): IntRange? {
    if (finding.quote.isNotEmpty()) {
        val at = text.indexOf(finding.quote)
        if (at >= 0) return at until (at + finding.quote.length)
    }
    if (finding.start >= 0 && finding.end > finding.start && finding.end <= text.length) {
        return finding.start until finding.end
    }
    return null
}

/**
 * 一段正文。有疑点时按字符区间上色，点高亮文字就知道是哪条问题。
 *
 * @param findings 已过滤：只保留落在本段、且未被忽略 / 采纳的批注。
 * @param onFindingTap 点到某条高亮时回调，交给上层弹证据对照。
 */
@Suppress("DEPRECATION")
@Composable
fun DocumentBodyText(
    text: String,
    findings: List<Finding>,
    modifier: Modifier = Modifier,
    /** 正文字号。来自 `AppType.documentSizes`，只作用于正文。 */
    fontSize: TextUnit = 17.sp,
    /** 这一段是不是"刚被定位到的那一句"。是的话左侧出一条 2dp 强调竖线，不用底色。 */
    selected: Boolean = false,
    /** 当前正在查看批注的那一条 ID，用于柔和加亮当前聚焦短语，其余保持极克制。 */
    activeFindingId: String? = null,
    onFindingTap: (Finding) -> Unit
) {
    val style = docBodyStyle(fontSize)
    val marks = remember(text, findings) {
        findings.mapNotNull { finding -> locateSpan(text, finding)?.let { finding to it } }
            .sortedBy { it.second.first }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top
    ) {
        if (selected) {
            Box(
                Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(AppColors.Primary)
            )
            Spacer(Modifier.width(AppSpacing.sm))
        }
        if (marks.isEmpty()) {
            Text(text = PARA_INDENT + text, style = style, modifier = Modifier.weight(1f))
            return@Row
        }
        val indent = PARA_INDENT.length
        val marked = buildAnnotatedString {
            append(PARA_INDENT)
            var cursor = 0
            marks.forEach { (finding, span) ->
                val start = span.first.coerceAtLeast(cursor)
                if (start > cursor) append(text.substring(cursor, start))
                if (span.last + 1 > start) {
                    val isActive = finding.id == activeFindingId
                    withStyle(SpanStyle(background = findingSoftTint(finding, isActive))) {
                        append(text.substring(start, span.last + 1))
                    }
                }
                cursor = maxOf(cursor, span.last + 1)
            }
            if (cursor < text.length) append(text.substring(cursor))
        }
        val hitRanges = marks.map { (finding, span) ->
            (span.first + indent until span.last + 1 + indent) to finding
        }
        var layoutResult by remember(text, findings, fontSize) { mutableStateOf<TextLayoutResult?>(null) }

        ClickableText(
            text = marked,
            style = style,
            onTextLayout = { layoutResult = it },
            modifier = Modifier
                .weight(1f)
                .drawBehind {
                    val layout = layoutResult ?: return@drawBehind
                    val strokePx = 1.8.dp.toPx()
                    hitRanges.forEach { (range, finding) ->
                        val startIdx = range.first.coerceIn(0, marked.length - 1)
                        val endIdx = (range.last).coerceIn(startIdx, marked.length - 1)
                        val startLine = layout.getLineForOffset(startIdx)
                        val endLine = layout.getLineForOffset(endIdx)
                        val underlineColor = findingUnderlineColor(finding)
                        val widthPx = if (finding.id == activeFindingId) 2.4.dp.toPx() else strokePx
                        for (line in startLine..endLine) {
                            val segStart = if (line == startLine) startIdx else layout.getLineStart(line)
                            val segEnd = if (line == endLine) endIdx else (layout.getLineEnd(line, visibleEnd = true) - 1).coerceAtLeast(segStart)
                            val leftBox = layout.getBoundingBox(segStart)
                            val rightBox = layout.getBoundingBox(segEnd)
                            val y = layout.getLineBottom(line) - 2.dp.toPx()
                            if (rightBox.right > leftBox.left) {
                                drawLine(
                                    color = underlineColor,
                                    start = Offset(leftBox.left, y),
                                    end = Offset(rightBox.right, y),
                                    strokeWidth = widthPx,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }
                }
        ) { offset ->
            hitRanges.firstOrNull { offset in it.first }?.let { onFindingTap(it.second) }
        }
    }
}

/**
 * 证据对照弹层。点正文高亮后弹出来，把"稿件怎么说 / 材料怎么写 / AI 怎么判断 / 建议怎么改"
 * 四件事并排放，人一眼就能判断要不要改，以及改成什么。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EvidenceSheet(
    finding: Finding,
    paragraphText: String,
    onDismiss: () -> Unit,
    onOpenAll: () -> Unit,
    onJump: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (statusFg, statusBg) = statusMarkColors(finding.status)
    val statusLabel = finding.status?.label ?: if (finding.needsConfirm) "待人工核实" else "已核对"
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // 同详情页弹层：纸面白，不跟随 M3 默认的淡紫 surfaceContainer。
        containerColor = AppColors.CardBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.xl)
                .padding(bottom = AppSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Tag("第 ${finding.paragraphIndex + 1} 段", AppColors.Line, AppColors.InkSoft)
                Tag(finding.category.label, AppColors.PrimaryContainer, AppColors.Primary)
                Tag(statusLabel, statusBg, statusFg)
            }
            Text(
                finding.title,
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.Ink,
                fontWeight = FontWeight.SemiBold
            )

            SheetBlock("稿件原文") {
                Text(finding.quote, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
            }

            if (finding.evidence.isEmpty()) {
                SheetBlock("参考材料") {
                    Text(
                        "这一条没有找到材料依据（未上传参考材料，或材料中查不到支持该表述的原文）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.Warn
                    )
                }
            } else {
                SheetBlock("参考材料") {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        finding.evidence.forEach { item ->
                            val relationLabel = when (item.relation) {
                                EvidenceRelation.CONFLICTS -> "冲突"
                                EvidenceRelation.SUPPORTS -> "支持"
                                EvidenceRelation.UNKNOWN -> "待判"
                            }
                            val relationColor = when (item.relation) {
                                EvidenceRelation.CONFLICTS -> AppColors.Danger
                                EvidenceRelation.SUPPORTS -> AppColors.Success
                                EvidenceRelation.UNKNOWN -> AppColors.InkSoft
                            }
                            Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                                Text(
                                    "${item.source ?: "材料"} · ",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = relationColor,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    relationLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = relationColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                item.quote ?: item.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.Ink
                            )
                        }
                    }
                }
            }

            if (finding.detail.isNotBlank()) {
                SheetBlock("AI 的判断") {
                    Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
                }
            }
            if (finding.suggestions.isNotEmpty()) {
                SheetBlock("建议改法") {
                    Text(
                        finding.suggestions.joinToString("；"),
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.Primary
                    )
                }
            }

            Text(
                "AI 只提供线索，是否修改由审核人决定。",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkFaint
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TextButton(onClick = onJump) { Text("定位到该段") }
                TextButton(onClick = onOpenAll) { Text("查看全部证据链") }
            }
        }
    }
}

@Composable
private fun SheetBlock(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.InkFaint,
            fontWeight = FontWeight.Medium
        )
        content()
        HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
    }
}

/** 顶部一条"疑点导航"：有问题的段落按顺序排成小卡片，点了直接弹证据对照。 */
@Composable
fun IssueNavStrip(
    items: List<Finding>,
    onSelect: (Finding) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
    ) {
        Text(
            "正文里 ${items.size} 处标了疑点，点带底色的小卡片可直接看证据。",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkSoft
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            items.forEach { finding ->
                val (fg, bg) = statusMarkColors(finding.status)
                Tag(
                    "${finding.paragraphIndex + 1}·${finding.category.label}",
                    bg,
                    fg
                )
            }
        }
    }
}

/**
 * 文末的"文档属性"行：对齐 Word / WPS 底部状态栏那种"这是一份文档"的收束感。
 * 全文字数按段落正文字数合计（不算空白字符），段数即自然段数。
 */
@Composable
fun DocumentFooter(
    paragraphs: List<String>,
    modifier: Modifier = Modifier
) {
    if (paragraphs.isEmpty()) return
    val charCount = paragraphs.sumOf { p -> p.count { ch -> !ch.isWhitespace() } }
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
    ) {
        HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
        Text(
            metas("全文 $charCount 字", "共 ${paragraphs.size} 段"),
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint
        )
    }
}
