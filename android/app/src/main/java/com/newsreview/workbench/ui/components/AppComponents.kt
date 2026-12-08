package com.newsreview.workbench.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newsreview.workbench.domain.check.Agreement
import com.newsreview.workbench.domain.model.ActorAction
import com.newsreview.workbench.domain.model.ArticleVersion
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingLevel
import com.newsreview.workbench.domain.model.ReviewComment
import com.newsreview.workbench.domain.model.TimelineEntry
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.relativeTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/** 分段选择器（"批注与意见 / 稿件原文 / 流转记录"）。 */
@Composable
fun SegmentedRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 外边距。默认按"直接贴在页面里"给；嵌进卡片时必须传 PaddingValues(0.dp)，
     * 否则会和卡片的 padding 叠加成双重缩进，看起来就是控件被挤到中间。
     */
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
            .clip(RoundedCornerShape(AppRadius.inner))
            .background(AppColors.Line)
            .padding(AppRadius.bar),
        horizontalArrangement = Arrangement.spacedBy(AppRadius.bar)
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val container by animateColorAsState(
                targetValue = if (active) AppColors.CardBg else Color.Transparent,
                animationSpec = tween(AppMotion.fast),
                label = "segmentContainer"
            )
            val labelColor by animateColorAsState(
                targetValue = if (active) AppColors.Primary else AppColors.InkSoft,
                animationSpec = tween(AppMotion.fast),
                label = "segmentLabel"
            )
            // 按压反馈交给 Surface，别自己 clip + clickable，否则水波纹被裁掉、圆角也对不上。
            // 高度给到 labelLarge 行高 + 上下 md，保证每个分段都是 44dp 以上的可点区。
            Surface(
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(AppRadius.chip),
                color = container
            ) {
                Text(
                    text = label,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AppSpacing.md),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    color = labelColor,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

/**
 * 可横向滚动的筛选 pill 行（词表页的五类筛选）。
 * 选中态用 Primary 实心；未选中是白底 + hairline 边框，不做多色。
 */
@Composable
fun FilterChips(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp)
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val container by animateColorAsState(
                targetValue = if (active) AppColors.Primary else AppColors.CardBg,
                animationSpec = tween(AppMotion.fast),
                label = "chipContainer"
            )
            val outline by animateColorAsState(
                targetValue = if (active) AppColors.Primary else AppColors.Line,
                animationSpec = tween(AppMotion.fast),
                label = "chipOutline"
            )
            val labelColor by animateColorAsState(
                targetValue = if (active) Color.White else AppColors.InkSoft,
                animationSpec = tween(AppMotion.fast),
                label = "chipLabel"
            )
            Surface(
                onClick = { onSelect(index) },
                shape = RoundedCornerShape(999.dp),
                color = container,
                border = BorderStroke(1.dp, outline)
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .padding(horizontal = AppSpacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = labelColor,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

/** 一句话说明条。用来说清"AI 不是审核环节"这类容易误解的事。 */
@Composable
fun InfoBanner(text: String, accent: Color = AppColors.Primary, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Default.Info, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
    }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = AppColors.InkSoft
    )
}

/**
 * 稿件段落 + 命中高亮。红底=按词库能直接改的，橙底=需要人工核实的。
 * 高亮区间来自 Finding 的 start/end，和 AI 报告里点"采纳"改动的是同一段文字。
 */
@Composable
fun ParagraphBlock(
    index: Int,
    text: String,
    findings: List<Finding>,
    modifier: Modifier = Modifier
) {
    val marks = findings
        .filter {
            it.paragraphIndex == index && !it.ignored && !it.resolved &&
                it.start >= 0 && it.end > it.start && it.end <= text.length
        }
        .sortedBy { it.start }

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.InkSoft,
            modifier = Modifier
                .width(22.dp)
                .padding(top = 3.dp)
        )
        when {
            text.isBlank() -> Text(
                text = "（空段落）",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.InkSoft
            )

            marks.isEmpty() -> Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.Ink,
                lineHeight = 24.sp
            )

            else -> Text(
                text = highlight(text, marks),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.Ink,
                lineHeight = 24.sp
            )
        }
    }
}

private fun highlight(text: String, marks: List<Finding>) = buildAnnotatedString {
    var cursor = 0
    marks.forEach { finding ->
        val start = maxOf(finding.start, cursor)
        if (start > cursor) append(text.substring(cursor, start))
        if (finding.end > start) {
            val background = if (finding.needsConfirm) AppColors.WarnBg else AppColors.DangerBg
            val foreground = if (finding.needsConfirm) AppColors.Warn else AppColors.Danger
            withStyle(SpanStyle(background = background, color = foreground)) {
                append(text.substring(start, finding.end))
            }
            cursor = finding.end
        }
    }
    if (cursor < text.length) append(text.substring(cursor))
}

/**
 * 段落内联批注条：把命中的 AI 批注和人工意见直接挂在那段正文下面，
 * 审核人不用再跳到单独的「AI 报告」页去找。左侧色条沿用 AI 报告的级别配色。
 * 只展示一句话结论，长文仍在 AI 报告里展开，避免原文页被塞满。
 */
@Composable
fun InlineNotes(
    findings: List<Finding>,
    comments: List<ReviewComment>,
    onOpenEvidence: (Finding) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.NoteBg)
            .border(1.dp, AppColors.Line, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        findings.forEach { finding ->
            val (tagBg, tagFg) = when (finding.level) {
                FindingLevel.L1 -> AppColors.DangerBg to AppColors.Danger
                FindingLevel.L2 -> AppColors.WarnBg to AppColors.Warn
                FindingLevel.L3 -> AppColors.PrimaryContainer to AppColors.Primary
            }
            InlineNoteRow(accent = tagFg) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tag(finding.level.label, tagBg, tagFg)
                    if (finding.needsConfirm) {
                        Spacer(Modifier.width(6.dp))
                        Tag("待核实", AppColors.WarnBg, AppColors.Warn)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    finding.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                // 就地看依据：不再跳去 AI 报告页，避免打断正文阅读。
                TextButton(
                    onClick = { onOpenEvidence(finding) },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("查看材料依据 ›", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        comments.forEach { comment ->
            InlineNoteRow(accent = AppColors.Accent) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tag(comment.authorRole.label, AppColors.PrimaryContainer, AppColors.Primary)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        comment.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.InkSoft
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    comment.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun InlineNoteRow(accent: Color, content: @Composable ColumnScope.() -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 3.dp)
                .width(3.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f), content = content)
    }
}

/** 学校通知的硬要求：三审人员姓名要标在文末。这条是签发时自动写进去的。 */
@Composable
fun SignerLineBlock(signedLine: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.SuccessBg)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Check, contentDescription = null, tint = AppColors.Success, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                "文末三审署名行（签发时自动写入）",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.Success,
                fontWeight = FontWeight.SemiBold
            )
            Text(signedLine, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
        }
    }
}

@Composable
fun CommentCard(
    comment: ReviewComment,
    canToggle: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    versionLabel: String? = null,
    jumpLabel: String? = null,
    onJump: (() -> Unit)? = null
) {
    val open = comment.status == CommentStatus.OPEN
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (open) AppColors.CardBg else AppColors.PageBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(6.dp))
                Tag(comment.authorRole.label, AppColors.PrimaryContainer, AppColors.Primary)
                Spacer(Modifier.weight(1f))
                Text(
                    relativeTime(comment.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkSoft
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(comment.text, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
            val paragraph = comment.paragraphIndex
            val anchor = comment.anchorText
            if (paragraph != null || anchor != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (paragraph != null) Tag("第 ${paragraph + 1} 段", AppColors.Line, AppColors.InkSoft)
                    if (anchor != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "“$anchor”",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkSoft
                        )
                    }
                }
            }
            versionLabel?.let {
                Text("${it}意见", style = MaterialTheme.typography.labelSmall)
            }
            if (onJump != null) {
                TextButton(onClick = onJump) { Text(jumpLabel ?: "定位原文") }
            }
            if (canToggle) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onToggle, contentPadding = PaddingValues(0.dp)) {
                    Text(
                        if (open) "标记已处理" else "重新打开",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun TimelineRow(entry: TimelineEntry, isLast: Boolean, modifier: Modifier = Modifier) {
    LedgerRow(entry = entry, isLast = isLast, modifier = modifier)
}

/**
 * 台账行（v2 流转记录的唯一样式）。
 *
 * 左侧固定 52dp 时间列（12px，tabular-nums），再一条 1px 竖轴，
 * 右侧一行「动作词 + 执行人 + 状态词」，意见缩进对齐。
 * 没有彩点、没有头像圈：扫读靠左对齐的时间与动作词，不靠颜色。
 */
@Composable
fun LedgerRow(entry: TimelineEntry, isLast: Boolean, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = formatTime(entry.at),
            style = AppType.ledger,
            color = AppColors.InkFaint,
            modifier = Modifier
                .width(52.dp)
                .padding(top = 2.dp)
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(1.dp)
        ) {
            Box(
                Modifier
                    .padding(top = 5.dp)
                    .size(1.dp)
                    .background(AppColors.Line)
            )
            if (!isLast) {
                Box(
                    Modifier
                        .width(1.dp)
                        .height(52.dp)
                        .background(AppColors.Line)
                )
            }
        }
        Spacer(Modifier.width(AppSpacing.lg))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.action.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(AppSpacing.sm))
                Text(
                    timelineActorLabel(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
                entry.step?.let {
                    Spacer(Modifier.width(AppSpacing.sm))
                    Text(
                        it.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = ledgerStatusColor(entry)
                    )
                }
            }
            entry.note?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
            }
            Spacer(Modifier.height(AppSpacing.md))
        }
    }
}

/** 台账行里"状态词"的语义色。 */
private fun ledgerStatusColor(entry: TimelineEntry): Color = when (entry.action) {
    ActorAction.RETURN -> AppColors.Danger
    ActorAction.SIGN -> AppColors.Success
    else -> AppColors.Primary
}

/**
 * 流转记录里的"经办人"行。
 *
 * 演示/后端数据里的 actor 往往就是身份名本身（我们也不打算写真名），直接拼会变成
 * 「写稿人 · 写稿人」「一审 · 编辑 · 一审 · 编辑初审」这种重复。
 * 规则：两者互相包含时只保留更长的那一个（信息更多）；确实不同才拼成「经办人 · 身份」。
 */
private fun timelineActorLabel(entry: TimelineEntry): String {
    val actor = entry.actor.trim()
    val role = entry.role.label
    return when {
        actor.isEmpty() || actor == role -> role
        role.contains(actor) || actor.contains(role) -> if (role.length >= actor.length) role else actor
        else -> "$actor · $role"
    }
}

@Composable
fun VersionRow(version: ArticleVersion, isCurrent: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Tag(
            version.displayLabel,
            if (isCurrent) AppColors.PrimaryContainer else AppColors.Line,
            if (isCurrent) AppColors.Primary else AppColors.InkSoft
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(version.note, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
            Text(
                "${version.author}　${formatTime(version.createdAt)}　${version.paragraphs.size} 段",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkSoft
            )
        }
    }
}

/** 已核对一致的正例。先看疑点，再看"这些地方查过了，没问题"。 */
@Composable
fun AgreementRow(agreement: Agreement, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Default.Check,
            contentDescription = null,
            tint = AppColors.Success,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(agreement.title, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
            Text(
                "${agreement.detail}　来源：${agreement.source}",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkSoft
            )
        }
    }
}

