package com.newsreview.workbench.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Evidence
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

fun relativeTime(millis: Long): String {
    val diff = System.currentTimeMillis() - millis
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < day -> "${diff / hour} 小时前"
        diff < 30 * day -> "${diff / day} 天前"
        else -> formatTime(millis)
    }
}

@Composable
fun ScreenTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    // 为什么不用 Material3 的 TopAppBar：它按"单行标题"设计，高度固定 56/64dp。
    // 这里标题下面还有一行副标题，长稿件标题一换行，副标题就被挤出可视区裁掉。
    // 改成自己排：整条高度随内容长（heightIn 只给最小高度），标题最多两行，副标题单独占一行。
    Surface(color = Color.White) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(
                        start = if (onBack != null) AppSpacing.xs else AppSpacing.lg,
                        end = AppSpacing.sm
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(
                            start = if (onBack != null) AppSpacing.xxs else AppSpacing.sm,
                            top = AppSpacing.md,
                            bottom = AppSpacing.md
                        )
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = AppColors.Ink,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Spacer(Modifier.height(AppSpacing.xxs))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = AppColors.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                actions()
            }
            HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
        }
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.CardBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            if (title != null) {
                EyebrowTitle(title)
                Spacer(Modifier.height(AppSpacing.md))
            }
            content()
        }
    }
}

/**
 * 卡片标题的固定写法：一根 3dp 主色竖条 + 标题。
 * 全站卡片的标题都走这里，页面之间才不会一个标题一个样。
 */
@Composable
fun EyebrowTitle(title: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(AppRadius.bar)
                .height(14.dp)
                .clip(RoundedCornerShape(AppRadius.bar))
                .background(AppColors.Primary)
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = AppColors.Ink,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun StatusChip(status: ArticleStatus) {
    val (bg, fg) = when (status) {
        ArticleStatus.DRAFT -> AppColors.Line to AppColors.InkSoft
        ArticleStatus.IN_REVIEW -> AppColors.PrimaryContainer to AppColors.Primary
        ArticleStatus.RETURNED -> AppColors.DangerBg to AppColors.Danger
        ArticleStatus.SIGNED -> AppColors.SuccessBg to AppColors.Success
        ArticleStatus.PUBLISHED -> AppColors.SuccessBg to AppColors.Success
    }
    Tag(status.label, bg, fg)
}

@Composable
fun Tag(text: String, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = background
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
            style = MaterialTheme.typography.labelMedium,
            color = foreground
        )
    }
}

@Composable
fun ConfidenceBar(confidence: Double, needsConfirm: Boolean, modifier: Modifier = Modifier) {
    val color = when {
        needsConfirm -> AppColors.Warn
        confidence >= 0.85 -> AppColors.Success
        else -> AppColors.Primary
    }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { confidence.toFloat().coerceIn(0f, 1f) },
            color = color,
            trackColor = AppColors.Line,
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = (if (needsConfirm) "待核实 " else "把握 ") + "${(confidence * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkSoft
        )
    }
}

/** 证据链：每一项都给出增量，让审核人看见机器为什么这么想。 */
@Composable
fun EvidenceList(evidence: List<Evidence>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.PageBg)
            .border(1.dp, AppColors.Line, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        evidence.forEach { item ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = "+${"%.2f".format(item.delta)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.Primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(46.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
                    val source = item.source
                    val quote = item.quote
                    if (source != null || quote != null) {
                        Text(
                            text = listOfNotNull(
                                source?.let { "来源：$it" },
                                quote?.let { "原文：$it" }
                            ).joinToString("　"),
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkSoft
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun KV(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.InkSoft,
            modifier = Modifier.width(84.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.Ink,
            modifier = Modifier.weight(1f)
        )
    }
}
