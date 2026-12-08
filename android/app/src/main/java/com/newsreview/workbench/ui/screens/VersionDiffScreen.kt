package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.VersionDiff
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 版本演进对比页（字符级行内 Diff）：
 * 直观展示稿件从初稿 → 修改稿 → 审稿修订 → 签发版的每一处增删改。
 */
@Composable
fun VersionDiffScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    fromVersion: Int,
    toVersion: Int,
    onBack: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    var diff by remember(articleId, fromVersion, toVersion) { mutableStateOf<VersionDiff?>(null) }
    var loading by remember(articleId, fromVersion, toVersion) { mutableStateOf(true) }
    var onlyChanged by remember { mutableStateOf(false) }

    LaunchedEffect(articleId, fromVersion, toVersion) {
        loading = true
        vm.loadDiff(articleId, fromVersion, toVersion) { res ->
            diff = res
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = "版本演进对比",
            subtitle = metaLine(article?.title ?: "v$fromVersion → v$toVersion"),
            onBack = onBack
        )

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AppColors.Primary)
            }
            return
        }

        val current = diff
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(AppSpacing.lg)) {
                EmptyHint("未能读取这两个版本的对比内容，请返回重试。")
            }
            return
        }

        // 顶部对比摘要条
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            shape = RoundedCornerShape(AppRadius.inner),
            color = AppColors.CardBg,
            border = BorderStroke(1.dp, AppColors.Line)
        ) {
            Column(Modifier.padding(AppSpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Tag("v${current.fromVersion} ${current.fromLabel}", AppColors.SurfaceSunken, AppColors.InkSoft)
                    Text("→", color = AppColors.InkFaint)
                    Tag("v${current.toVersion} ${current.toLabel}", AppColors.PrimaryContainer, AppColors.Primary)
                    Spacer(Modifier.weight(1f))
                    FilterChip(
                        selected = onlyChanged,
                        onClick = { onlyChanged = !onlyChanged },
                        label = { Text("仅看改动", style = AppType.ledger) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tag("新增 +${current.addedChars} 字", AppColors.DiffAddBg, AppColors.DiffAddText)
                    Tag("删减 -${current.removedChars} 字", AppColors.DiffDelBg, AppColors.DiffDelText)
                    Tag("变动 ${current.changedParagraphs} 段", AppColors.SurfaceSunken, AppColors.InkSoft)
                }
            }
        }

        val shown = if (onlyChanged) current.paragraphs.filter { it.type != "same" } else current.paragraphs
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            if (shown.isEmpty()) {
                item { EmptyHint("两个版本的正文内容完全一致，没有字面差异。") }
            } else {
                itemsIndexed(shown) { idx, para ->
                    val border = when (para.type) {
                        "added" -> AppColors.DiffAddText.copy(alpha = 0.35f)
                        "removed" -> AppColors.DiffDelText.copy(alpha = 0.35f)
                        "changed" -> AppColors.Primary.copy(alpha = 0.3f)
                        else -> AppColors.Line
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.CardBg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Column(Modifier.padding(AppSpacing.md)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("段落 ${idx + 1}", style = AppType.ledger, color = AppColors.InkFaint)
                                when (para.type) {
                                    "added" -> Tag("新增段", AppColors.DiffAddBg, AppColors.DiffAddText)
                                    "removed" -> Tag("删除段", AppColors.DiffDelBg, AppColors.DiffDelText)
                                    "changed" -> Tag("有修改", AppColors.PrimaryContainer, AppColors.Primary)
                                    else -> Tag("未改动", AppColors.SurfaceSunken, AppColors.InkFaint)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            val styled = buildAnnotatedString {
                                para.ops.forEach { op ->
                                    when (op.op) {
                                        "insert" -> withStyle(
                                            SpanStyle(
                                                background = AppColors.DiffAddBg,
                                                color = AppColors.DiffAddText,
                                                fontWeight = FontWeight.Medium
                                            )
                                        ) { append(op.text) }
                                        "delete" -> withStyle(
                                            SpanStyle(
                                                background = AppColors.DiffDelBg,
                                                color = AppColors.DiffDelText,
                                                textDecoration = TextDecoration.LineThrough
                                            )
                                        ) { append(op.text) }
                                        else -> withStyle(SpanStyle(color = AppColors.Ink)) { append(op.text) }
                                    }
                                }
                            }
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = AppType.docSerif)
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
