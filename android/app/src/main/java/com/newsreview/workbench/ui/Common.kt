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
import com.newsreview.workbench.ui.theme.AppType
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

/**
 * v2 面板：不画卡片底、不画边框，只在块首放一条 1px hairline + 一个章节标题。
 * 层次靠排版和留白，不靠"三层容器叠起来"（这是旧样张最大的问题）。
 */
@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Hairline()
        Spacer(Modifier.height(AppSpacing.md))
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.Ink,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(AppSpacing.sm))
        }
        content()
    }
}

/** 全站唯一的分层手法：一条 1px 分隔线。 */
@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = AppColors.Line) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color)
    )
}

/**
 * 报头眉标 + 标题 + meta 的固定写法（v2）。
 * 首屏要让人一眼看出"这是什么稿件"，靠的就是这三行的字号落差，而不是一块深色横幅。
 */
@Composable
fun Masthead(
    eyebrow: String?,
    title: String,
    meta: String?,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth()) {
        eyebrow?.let {
            Text(
                text = it.uppercase(),
                style = AppType.eyebrow,
                color = AppColors.InkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(AppSpacing.sm))
        }
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = title,
                style = AppType.title,
                color = AppColors.Ink,
                modifier = Modifier.weight(1f)
            )
            trailing()
        }
        meta?.let {
            Spacer(Modifier.height(AppSpacing.sm))
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.InkFaint,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * 章节标题的旧写法保留给正文页内的短标题使用（一根 3dp 主色竖条 + 标题）。
 * v2 起页面级标题一律走 [Masthead]。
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

/** 状态词的语义文字色。v2：状态只用文字色，不用填充色块。 */
fun statusTextColor(status: ArticleStatus): Color = when (status) {
    ArticleStatus.DRAFT -> AppColors.InkSoft
    ArticleStatus.IN_REVIEW -> AppColors.Primary
    ArticleStatus.RETURNED -> AppColors.Danger
    ArticleStatus.SIGNED -> AppColors.Success
}

/** 状态词：纯文字 + 1px 下划线，不用色块。 */
@Composable
fun StatusWord(status: ArticleStatus, modifier: Modifier = Modifier) {
    Text(
        text = status.label,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = statusTextColor(status),
        fontWeight = FontWeight.SemiBold
    )
}

/** 兼容旧调用点：v2 起状态不再做成 pill。 */
@Composable
fun StatusChip(status: ArticleStatus) = StatusWord(status)

/** 语义状态词（审核链节点、AI 状态等）。同样只有文字色。 */
@Composable
fun SemanticWord(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        fontWeight = FontWeight.SemiBold
    )
}

/**
 * 小标签。v2：不再填色块，改成"文字 + 同色 1px 细框"，避免一屏出现多个色相。
 */
@Composable
fun Tag(text: String, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(AppRadius.chip))
            .background(AppColors.CardBg)
            .border(1.dp, foreground.copy(alpha = 0.35f), RoundedCornerShape(AppRadius.chip))
            .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xxs)
    ) {
        Text(
            text = text,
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
