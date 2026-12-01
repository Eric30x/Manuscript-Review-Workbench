package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.components.ChannelPickerDialog
import com.newsreview.workbench.ui.components.DocumentPaper
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.components.wordMarkCount
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 写稿人编辑页。保存 = 生成一个新版本（留痕），并立即重跑一遍 AI 预检。
 * 送审会带上发布渠道，渠道决定了后续要满足哪些硬性要求。
 *
 * 正文是一整篇连续文本（一张"文稿纸"，见 DocumentPaper），段落之间空一行，
 * 不再是"一段一个输入框"。
 */
@Composable
fun EditScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onSent: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }

    var title by remember(articleId) { mutableStateOf(article.title) }
    var pushText by remember(articleId) { mutableStateOf(article.pushText) }
    var body by remember(articleId) { mutableStateOf(article.paragraphs.joinToString("\n\n")) }
    var note by remember(articleId) { mutableStateOf(defaultNote(article)) }
    var showChannelPicker by remember { mutableStateOf(false) }

    fun save(onSaved: () -> Unit) {
        // 空行只用来分段，不写成空段落。
        val paragraphs = body.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (title.isBlank()) {
            vm.notify("标题不能为空")
            return
        }
        if (paragraphs.isEmpty()) {
            vm.notify("正文至少要有一段")
            return
        }
        vm.saveRevision(article.id, title.trim(), pushText.trim(), paragraphs, note.ifBlank { "编辑稿件" }, onSaved)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .imePadding()
    ) {
        ScreenTopBar(
            title = "编辑稿件",
            subtitle = if (state.connected) "保存生成新版 · 保存后可重新运行 AI 核验" else "保存生成新版本",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.lg)
        ) {
            Spacer(Modifier.height(AppSpacing.xs))
            InfoBanner(
                "当前 AI 批注 ${article.findings.size} 条，其中待核实 ${article.confirmCount} 条。" +
                    if (state.connected) "保存后可对新正文重新核验。" else "保存后将按新正文重检。"
            )
            Spacer(Modifier.height(AppSpacing.md))
            DocumentPaper(
                title = title,
                onTitleChange = { title = it },
                body = body,
                onBodyChange = { body = it },
                charCount = body.count { !it.isWhitespace() },
                paragraphCount = body.split("\n").count { it.isNotBlank() },
                markCount = wordMarkCount(body)
            )
            if (!state.connected) {
                Spacer(Modifier.height(AppSpacing.md))
                SectionCard(title = "推送文案") {
                    OutlinedTextField(
                        value = pushText,
                        onValueChange = { pushText = it },
                        label = { Text("订阅号列表里独立出现的那句话") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
            SectionCard(title = "版本说明") {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("这一版改了什么（会记进版本记录）") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(AppSpacing.xl))
        }

        // 底部操作条：一条 hairline 分开，不用阴影（规范：层次靠边框）。
        HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
        Surface(color = AppColors.CardBg) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                OutlinedButton(
                    onClick = { save(onBack) }, enabled = !state.busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("保存")
                }
                Button(
                    onClick = { save { showChannelPicker = true } }, enabled = !state.busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (article.status == ArticleStatus.RETURNED) "保存并重新送审" else "保存并送审")
                }
            }
        }
    }

    if (showChannelPicker) {
        ChannelPickerDialog(
            onDismiss = { showChannelPicker = false },
            onConfirm = { channel ->
                showChannelPicker = false
                vm.submit(article.id, channel, onSent)
            }
        )
    }
}

private fun defaultNote(article: Article): String = when (article.status) {
    ArticleStatus.RETURNED -> "按退改意见修改"
    ArticleStatus.IN_REVIEW -> "修订"
    else -> "首次提交"
}
