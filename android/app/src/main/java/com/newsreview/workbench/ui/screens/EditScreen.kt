package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.components.DocumentPaper
import com.newsreview.workbench.ui.components.wordMarkCount
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.delay

/**
 * 沉浸稿纸编辑器（支持写稿人新建/改稿 + 审稿人审中微调正文留痕）：
 * - 本地草稿自动防丢暂存（停止输入 500ms 自动落盘，异常退出可一键恢复）
 * - 一键排版整理（清理多余空格与误输英文标点）
 * - 支持「保存」「保存并让小墨检查」「保存并送审」
 */
@Composable
fun EditScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onPickReviewer: () -> Unit,
    onSavedAndCheck: (String) -> Unit = { onBack() }
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }

    if (article.status == ArticleStatus.SIGNED) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.PageBg)
        ) {
            ScreenTopBar(title = "稿件已签发锁定", subtitle = metaLine(article.title), onBack = onBack)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(AppSpacing.xl),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = AppColors.CardBg,
                    border = BorderStroke(1.dp, AppColors.Line)
                ) {
                    Column(
                        modifier = Modifier.padding(AppSpacing.xl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        Text("终稿已锁定，不可再编辑", style = AppType.h2, color = AppColors.Ink)
                        Text(
                            "本稿已完成终审签发并生成动态署名行，如需查看或导出请返回稿件详情页。",
                            style = AppType.meta,
                            color = AppColors.InkSoft
                        )
                        Button(onClick = onBack, shape = RoundedCornerShape(AppRadius.btn)) {
                            Text("返回稿件详情")
                        }
                    }
                }
            }
        }
        return
    }

    val isReviewerEdit = when (article.editMode) {
        "OWNER" -> false
        "REVIEWER" -> true
        else -> state.role != null && state.role != Role.WRITER
    }
    val cacheKey = "edit-$articleId"
    val cachedDraft = remember(articleId) { vm.loadDraftCache(cacheKey) }
    val originalBody = remember(articleId, article.latestVersionNo) {
        article.paragraphs.joinToString("\n\n")
    }
    var showRestoreBanner by remember(articleId) {
        mutableStateOf(
            cachedDraft != null &&
                (cachedDraft.title != article.title || cachedDraft.body != originalBody) &&
                cachedDraft.body.isNotBlank()
        )
    }

    var title by remember(articleId) { mutableStateOf(article.title) }
    var body by remember(articleId) { mutableStateOf(originalBody) }
    var note by remember(articleId) { mutableStateOf(defaultNote(article, isReviewerEdit)) }
    var lastAutoSavedAt by remember { mutableLongStateOf(0L) }

    // 自动防丢暂存（防抖 500ms）
    LaunchedEffect(title, body, note) {
        if (title == article.title && body == originalBody) return@LaunchedEffect
        delay(500)
        vm.saveDraftCache(cacheKey, title, body, note)
        lastAutoSavedAt = System.currentTimeMillis()
    }

    fun cleanFormatting() {
        val cleaned = body
            .replace("\r\n", "\n")
            .split("\n")
            .map { line ->
                line.trim()
                    .replace(Regex("([\\u4e00-\\u9fff]),([\\u4e00-\\u9fff])"), "$1，$2")
                    .replace(Regex("([\\u4e00-\\u9fff]);([\\u4e00-\\u9fff])"), "$1；$2")
                    .replace(Regex("([\\u4e00-\\u9fff]):([\\u4e00-\\u9fff])"), "$1：$2")
            }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        body = cleaned
        vm.notify("已完成段落与中文标点轻整理")
    }

    fun save(afterSave: (String) -> Unit) {
        val paragraphs = body.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (title.isBlank()) {
            vm.notify("标题不能为空")
            return
        }
        if (paragraphs.isEmpty()) {
            vm.notify("正文至少需要一段内容")
            return
        }
        // 新建本地空白稿如果已连后端且还没在后端落盘，直接走 createFromText 并清理临时占位稿
        if (state.connected && article.id.startsWith("a-local-")) {
            vm.createFromText(title.trim(), paragraphs, replaceLocalId = article.id) { newId ->
                vm.clearDraftCache(cacheKey)
                afterSave(newId)
            }
        } else {
            vm.saveRevision(
                id = article.id,
                title = title.trim(),
                pushText = "",
                paragraphs = paragraphs,
                note = note.ifBlank { defaultNote(article, isReviewerEdit) },
                onSaved = { afterSave(article.id) }
            )
        }
    }

    val charCount = body.count { !it.isWhitespace() }
    val paragraphCount = body.split("\n").count { it.isNotBlank() }
    val markCount = wordMarkCount(body)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .imePadding()
    ) {
        ScreenTopBar(
            title = if (isReviewerEdit) "审稿修订正文" else "编辑稿件",
            subtitle = metaLine(
                when {
                    lastAutoSavedAt > 0L -> "防丢暂存 ${formatTime(lastAutoSavedAt)}"
                    isReviewerEdit -> "保存后将生成审稿修订版本并自动留痕"
                    else -> "自动防丢暂存 · 保存生成新版本"
                }
            ),
            onBack = onBack,
            actions = {
                IconButton(onClick = ::cleanFormatting) {
                    Icon(
                        Icons.Outlined.CleaningServices,
                        contentDescription = "一键整理排版",
                        tint = AppColors.InkSoft,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.lg)
        ) {
            Spacer(Modifier.height(AppSpacing.xs))

            // 防丢草稿恢复提示条
            if (showRestoreBanner && cachedDraft != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.inner),
                    color = AppColors.WarnBg,
                    border = BorderStroke(1.dp, AppColors.Warn.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, tint = AppColors.Warn, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("检测到未保存的本地暂存草稿", style = AppType.pill, color = AppColors.Warn)
                            Text("保存于 ${formatTime(cachedDraft.savedAt)}", style = AppType.ledger, color = AppColors.InkSoft)
                        }
                        TextButton(
                            onClick = {
                                title = cachedDraft.title
                                body = cachedDraft.body
                                if (cachedDraft.note.isNotBlank()) note = cachedDraft.note
                                showRestoreBanner = false
                                vm.notify("已恢复暂存内容")
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("恢复", color = AppColors.Warn, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = {
                                vm.clearDraftCache(cacheKey)
                                showRestoreBanner = false
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("忽略", color = AppColors.InkFaint)
                        }
                    }
                }
                Spacer(Modifier.height(AppSpacing.sm))
            }

            // 退回修改提示（如果正在改被退回的稿）
            if (article.status == ArticleStatus.RETURNED && !article.returnNote.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.inner),
                    color = AppColors.DangerBg,
                    border = BorderStroke(1.dp, AppColors.Danger.copy(alpha = 0.3f))
                ) {
                    Column(Modifier.padding(AppSpacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Tag("退改意见", AppColors.CardBg, AppColors.Danger)
                            article.returnedBy?.let {
                                Text("来自 $it", style = AppType.ledger, color = AppColors.Danger)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(article.returnNote, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
                    }
                }
                Spacer(Modifier.height(AppSpacing.sm))
            }

            DocumentPaper(
                title = title,
                onTitleChange = { title = it },
                body = body,
                onBodyChange = { body = it },
                charCount = charCount,
                paragraphCount = paragraphCount,
                markCount = markCount
            )

            Spacer(Modifier.height(AppSpacing.md))
            SectionCard(title = "版本修订说明") {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("简述本次改动，方便后续版本 Diff 追溯") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.btn)
                )
            }
            Spacer(Modifier.height(AppSpacing.xl))
        }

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
                    onClick = { save { onBack() } },
                    enabled = !state.busy,
                    modifier = Modifier
                        .weight(0.85f)
                        .height(46.dp),
                    shape = RoundedCornerShape(AppRadius.btn)
                ) {
                    Text("仅保存")
                }
                Button(
                    onClick = { save { savedId -> onSavedAndCheck(savedId) } },
                    enabled = !state.busy,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(46.dp),
                    shape = RoundedCornerShape(AppRadius.btn),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.Ai,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isReviewerEdit) "保存修订并核验" else "保存并让小墨检查",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun defaultNote(article: Article, isReviewerEdit: Boolean): String = when {
    isReviewerEdit -> "审稿人微调正文"
    article.status == ArticleStatus.RETURNED -> "按退改意见修改"
    article.versions.isEmpty() -> "首次起草"
    else -> "修改完善稿件"
}
