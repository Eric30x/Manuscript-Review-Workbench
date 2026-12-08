package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newsreview.workbench.domain.rule.WordLists
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 稿件编辑面。做成"一张纸"而不是"一段一个输入框"：
 * 连续正文、居中标题、无边框输入、页脚报字数 —— 写起来接近 Word。
 *
 * 正文里词表命中的词直接标色（全站唯一的多色例外，见 android/DESIGN.md）。
 * 标色不改字符数，所以偏移映射用恒等映射，光标与选区不受影响。
 */
@Composable
fun DocumentPaper(
    title: String,
    onTitleChange: (String) -> Unit,
    body: String,
    onBodyChange: (String) -> Unit,
    charCount: Int,
    paragraphCount: Int,
    markCount: Int,
    modifier: Modifier = Modifier
) {
    val titleStyle = TextStyle(
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.Ink,
        textAlign = TextAlign.Center
    )
    // 正文 17sp：Apple 的 body 字号（见 apple.md「Typography」），行高跟着放到 28。
    val bodyStyle = TextStyle(fontSize = 17.sp, lineHeight = 28.sp, color = AppColors.Ink)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xl)) {
            BasicTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = titleStyle,
                cursorBrush = SolidColor(AppColors.Primary),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (title.isEmpty()) {
                            Text("请输入稿件标题", style = titleStyle, color = AppColors.InkFaint)
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(AppSpacing.md))
            HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
            Spacer(Modifier.height(AppSpacing.md))
            BasicTextField(
                value = body,
                onValueChange = onBodyChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 260.dp),
                textStyle = bodyStyle,
                cursorBrush = SolidColor(AppColors.Primary),
                visualTransformation = WordHighlight,
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth()) {
                        if (body.isEmpty()) {
                            Text("在这里写正文，按回车另起一段。", style = bodyStyle, color = AppColors.InkFaint)
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(AppSpacing.md))
            HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
            Spacer(Modifier.height(AppSpacing.sm))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val markColor by animateColorAsState(
                    targetValue = if (markCount > 0) AppColors.Danger else AppColors.InkFaint,
                    animationSpec = tween(AppMotion.fast),
                    label = "markColor"
                )
                Text(
                    metas("字数 $charCount", "段落 $paragraphCount"),
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint
                )
                Spacer(Modifier.weight(1f))
                // 命中数每敲几个字就会变，让它翻一下、颜色渐变，而不是硬跳。
                AnimatedContent(
                    targetState = markCount,
                    transitionSpec = {
                        (fadeIn(tween(AppMotion.fast)) + slideInVertically { it / 2 }) togetherWith
                            (fadeOut(tween(AppMotion.instant)) + slideOutVertically { -it / 2 })
                    },
                    label = "markCount"
                ) { count ->
                    Text(
                        if (count > 0) "词表命中 $count 处" else "未命中词表",
                        style = MaterialTheme.typography.labelSmall,
                        color = markColor
                    )
                }
            }
        }
    }
}

/** 词表命中出来的字符区间（[from, to)），供正文标色。 */
private class WordMark(val from: Int, val to: Int, val foreground: Color, val background: Color)

/** 正文里词表命中的处数。编辑页页脚显示这个数。 */
fun wordMarkCount(text: String): Int = wordMarks(text).size

/**
 * 扫描四类词表，返回互不重叠的命中区间。
 * 先按起点、再让长词排前面，然后折叠重叠项：同一处文字只标一次。
 */
private fun wordMarks(text: String): List<WordMark> {
    if (text.isEmpty()) return emptyList()
    val found = ArrayList<WordMark>()
    fun scan(rules: List<WordLists.WordRule>, foreground: Color, background: Color) {
        rules.forEach { rule ->
            if (rule.word.isEmpty()) return@forEach
            var at = text.indexOf(rule.word)
            while (at >= 0) {
                found += WordMark(at, at + rule.word.length, foreground, background)
                at = text.indexOf(rule.word, at + 1)
            }
        }
    }
    scan(WordLists.typo, AppColors.MarkRed, AppColors.DangerBg)
    scan(WordLists.banned, AppColors.Warn, AppColors.WarnBg)
    scan(WordLists.style, AppColors.Accent, AppColors.AccentSoft)
    scan(WordLists.anonymize, AppColors.Primary, AppColors.PrimaryContainer)
    return found
        .sortedWith(compareBy({ it.from }, { -it.to }))
        .fold(mutableListOf<WordMark>()) { kept, mark ->
            if (kept.none { existing -> mark.from < existing.to && existing.from < mark.to }) kept.add(mark)
            kept
        }
}

private val WordHighlight = VisualTransformation { input ->
    val raw = input.text
    val marks = wordMarks(raw)
    if (marks.isEmpty()) {
        TransformedText(input, OffsetMapping.Identity)
    } else {
        val annotated = buildAnnotatedString {
            var cursor = 0
            marks.forEach { mark ->
                if (mark.from > cursor) append(raw.substring(cursor, mark.from))
                withStyle(SpanStyle(color = mark.foreground, background = mark.background)) {
                    append(raw.substring(mark.from, mark.to))
                }
                cursor = mark.to
            }
            if (cursor < raw.length) append(raw.substring(cursor))
        }
        TransformedText(annotated, OffsetMapping.Identity)
    }
}
