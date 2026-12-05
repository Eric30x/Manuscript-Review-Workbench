package com.newsreview.workbench.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.List as ListIcon
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.data.WorkbenchState
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.StatusChip
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.components.SubmitDocumentDialog
import com.newsreview.workbench.ui.components.WordUploadDialog
import com.newsreview.workbench.ui.relativeTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import kotlinx.coroutines.launch

private const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

/** 列表筛选：顺序与 FILTER_STATES 一一对应，0 号是「全部」。 */
private val FILTER_LABELS = listOf("全部", "草稿", "审核中", "已退回", "已签发")
private val FILTER_STATES = listOf(
    null,
    ArticleStatus.DRAFT,
    ArticleStatus.IN_REVIEW,
    ArticleStatus.RETURNED,
    ArticleStatus.SIGNED
)

/** 「我的稿件」卡片点击后要滚到的位置：0 卡片区、1 演示入口、2 列表。 */
private const val LIST_ITEM_INDEX = 2

/**
 * 工作台首页。所有人共用一套版式，不按角色换页面结构；
 * 只有第四张卡片（待我修改 / 待我处理）的文案与计数随身份变化。
 */
@Composable
fun HomeScreen(
    vm: WorkbenchViewModel,
    onOpenArticle: (String) -> Unit,
    onImportWord: () -> Unit,
    onNewArticle: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenMaterials: () -> Unit,
    onOpenTodo: () -> Unit,
    onSwitchRole: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pickDocx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importDocx(uri) { id -> if (id != null) onOpenArticle(id) }
    }
    val role = state.role
    val isWriter = role == Role.WRITER
    var showFlow by remember { mutableStateOf(false) }
    var showSubmit by remember { mutableStateOf(false) }
    var upload by remember { mutableStateOf(false) }
    // 待确认删除的草稿：只允许本人草稿，删前二次确认（§5.1）。
    var pendingDelete by remember { mutableStateOf<Article?>(null) }
    var filter by remember { mutableStateOf(0) }
    // 首页卡片错峰入场：进页面时依次浮上来，只播一次（滚动回来不重播）。
    var cardsShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { cardsShown = true }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 「待我修改」是写稿人视角：退回给他的稿子；「待我处理」是审核人视角：轮到他这一级的稿子。
    val todoList = if (isWriter) {
        state.articles.filter { it.status == ArticleStatus.RETURNED }
    } else {
        state.pendingForMe
    }
    val todoTitle = if (isWriter) "待我修改" else "待我处理"
    val todoHint = if (isWriter) "退回的稿件，改完重提" else "轮到我这一级的稿件"
    val drafts = state.myArticles.filter { it.status == ArticleStatus.DRAFT }

    fun startImport() {
        // 连了服务端就走上传弹窗（稿件 + 参考材料）；离线演示就用系统文件选择器挑手机里的 Word。
        if (state.connected) {
            vm.clearUploadError()
            upload = true
        }
        else pickDocx.launch(arrayOf(DOCX_MIME, "application/octet-stream"))
    }

    val filtered = state.myArticles.filter { article ->
        filter == 0 || article.status == FILTER_STATES[filter]
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = "审稿工作台",
            subtitle = "当前身份 · ${role?.label ?: "未登录"}",
            actions = {
                if (state.connected) TextButton(onClick = vm::refresh, enabled = !state.busy) { Text("刷新") }
                TextButton(onClick = onSwitchRole, enabled = !state.busy) { Text("切换身份") }
            }
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.md,
                bottom = AppSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            // 0：两行两列的四张主卡片，对应设计稿首页
            item {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                        ActionCard(
                            visible = cardsShown,
                            delayMillis = 0,
                            icon = Icons.Filled.Add,
                            title = "新建稿件",
                            hint = "从空白开始写",
                            modifier = Modifier.weight(1f),
                            enabled = !state.busy,
                            onClick = onNewArticle
                        )
                        ActionCard(
                            visible = cardsShown,
                            delayMillis = AppMotion.stagger,
                            icon = Icons.AutoMirrored.Filled.Send,
                            title = "提交稿件",
                            hint = "选草稿或导入 Word",
                            modifier = Modifier.weight(1f),
                            enabled = !state.busy,
                            onClick = { showSubmit = true }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                        ActionCard(
                            visible = cardsShown,
                            delayMillis = AppMotion.stagger * 2,
                            icon = Icons.AutoMirrored.Filled.ListIcon,
                            title = "我的稿件",
                            hint = "状态和退改意见",
                            modifier = Modifier.weight(1f),
                            enabled = !state.busy,
                            badge = state.myArticles.size,
                            onClick = {
                                filter = 0
                                scope.launch { listState.animateScrollToItem(LIST_ITEM_INDEX) }
                            }
                        )
                        ActionCard(
                            visible = cardsShown,
                            delayMillis = AppMotion.stagger * 3,
                            icon = Icons.Filled.CheckCircle,
                            title = todoTitle,
                            hint = todoHint,
                            modifier = Modifier.weight(1f),
                            enabled = !state.busy,
                            badge = todoList.size,
                            badgeDanger = todoList.any { it.status == ArticleStatus.RETURNED },
                            onClick = onOpenTodo
                        )
                    }
                }
            }

            // 1：演示入口，低强调，放在卡片下面
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = onImportWord, enabled = !state.busy) {
                        Text("没有 Word 文件？加载内置演示样例", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // 2：「我的稿件」卡片滚动到这里
            item {
                SectionCard(title = "最近稿件") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        // 切换筛选时列表高度变化做动画，而不是"啪"一下跳成别的长度。
                        modifier = Modifier.animateContentSize()
                    ) {
                        SegmentedRow(
                            options = FILTER_LABELS,
                            selected = filter,
                            onSelect = { filter = it },
                            contentPadding = PaddingValues(0.dp)
                        )
                        if (filtered.isEmpty()) {
                            EmptyHint("这一类暂时没有稿件。")
                        } else {
                            filtered.forEach { article ->
                                ArticleRow(
                                    article = article,
                                    onClick = onOpenArticle,
                                    onDelete = if (isWriter && article.status == ArticleStatus.DRAFT) {
                                        { pendingDelete = article }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionCard(title = "工具") {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                            OutlinedButton(onClick = onOpenMaterials, modifier = Modifier.weight(1f)) {
                                Text("参考资料")
                            }
                            OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.weight(1f)) {
                                Text("词表与规范用语")
                            }
                        }
                        TextButton(onClick = { showFlow = true }) { Text("三审制要求与演示脚本") }
                    }
                }
            }
        }
    }

    if (showSubmit) {
        SubmitDocumentDialog(
            drafts = drafts,
            onPickDraft = { article ->
                showSubmit = false
                onOpenArticle(article.id)
            },
            onImportWord = {
                showSubmit = false
                startImport()
            },
            onDismiss = { showSubmit = false }
        )
    }

    if (upload) {
        WordUploadDialog(
            revision = false,
            busy = state.busy,
            error = state.uploadError,
            onDismiss = { upload = false; vm.clearUploadError() },
            onUpload = { file, materials -> vm.uploadWord(file, materials, null) { upload = false } }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除草稿") },
            text = { Text("「" + target.title + "」删除后不能恢复，正文与批注会一起消失。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    vm.deleteDraft(target.id)
                }) { Text("删除", color = AppColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    if (showFlow) {
        AlertDialog(
            onDismissRequest = { showFlow = false },
            title = { Text("三审制要求") },
            text = {
                Text(
                    "1. 三级审核的姓名都要标在文末（学校通知的硬要求）。\n" +
                        "2. 审核范围：语言文字、图片、视频的准确性；信息是否客观真实；发布依据与版权归属；政治导向与是否涉密。\n" +
                        "3. 退改意见必填，退回后回到被打回的那一级，已通过的环节不重审。\n" +
                    "4. 签发时工作台把署名行写进文末（按实际入链成员与级次生成，不再写死三审），并锁定签发版本。\n\n" +
                    "演示脚本：以写稿人进入 → 打开一篇「已退回」的开放日稿件 → 看 AI 批注 → 采纳错别字建议、" +
                    "逐条处理上一环意见 → 重新送审 → 依次用编辑、指导老师、负责人账号进入并放行 → " +
                    "负责人签发后在详情页导出并分享签发版。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.Ink
                )
            },
            confirmButton = { TextButton(onClick = { showFlow = false }) { Text("知道了") } }
        )
    }
}

/**
 * 首页主卡片：图标方块 + 标题 + 一句说明 + 右上角可选计数。
 * 按压反馈交给 Surface（别自己 clip + clickable），缩放动画自己加一层：
 * 按下去卡片轻微缩到 0.97，松手弹回 —— 这是"点到了"的最直接反馈。
 * visible / delayMillis 用来做进页面的错峰入场。
 */
@Composable
private fun ActionCard(
    icon: ImageVector,
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badge: Int = 0,
    badgeDanger: Boolean = false,
    visible: Boolean = true,
    delayMillis: Int = 0,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) AppMotion.pressScale else 1f,
        animationSpec = tween(AppMotion.instant),
        label = "cardPress"
    )
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(AppMotion.medium, delayMillis = delayMillis)) +
            slideInVertically(
                animationSpec = tween(AppMotion.medium, delayMillis = delayMillis, easing = AppMotion.emphasized)
            ) { it / 3 }
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interaction,
            modifier = Modifier
                .height(112.dp)
                .alpha(if (enabled) 1f else 0.55f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            shape = RoundedCornerShape(AppRadius.card),
            color = AppColors.CardBg,
            border = BorderStroke(1.dp, AppColors.Line)
        ) {
            Column(modifier = Modifier.padding(AppSpacing.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(AppColors.PrimaryContainer, RoundedCornerShape(AppRadius.chip)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = AppColors.Primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // 计数变化时数字翻一下，而不是硬跳。
                    AnimatedContent(
                        targetState = badge,
                        transitionSpec = {
                            (fadeIn(tween(AppMotion.fast)) + slideInVertically { -it / 2 }) togetherWith
                                (fadeOut(tween(AppMotion.instant)) + slideOutVertically { it / 2 })
                        },
                        label = "cardBadge"
                    ) { count ->
                        if (count > 0) {
                            if (badgeDanger) Tag(count.toString(), AppColors.DangerBg, AppColors.Danger)
                            else Tag(count.toString(), AppColors.PrimaryContainer, AppColors.Primary)
                        } else {
                            Spacer(Modifier.width(AppSpacing.xs))
                        }
                    }
                }
                Spacer(Modifier.height(AppSpacing.md))
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(AppSpacing.xxs))
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArticleRow(article: Article, onClick: (String) -> Unit, onDelete: (() -> Unit)? = null) {
    Surface(
        onClick = { onClick(article.id) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.PageBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    article.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(AppSpacing.sm))
                StatusChip(article.status)
            }
            Spacer(Modifier.height(AppSpacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta(article),
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (article.confirmCount > 0) {
                    Tag("${article.confirmCount} 条待核实", AppColors.WarnBg, AppColors.Warn)
                    Spacer(Modifier.width(AppSpacing.xs))
                }
                if (article.pendingCount > 0) {
                    Tag("${article.pendingCount} 条意见", AppColors.DangerBg, AppColors.Danger)
                    Spacer(Modifier.width(AppSpacing.xs))
                }
                Text(
                    relativeTime(article.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint
                )
                onDelete?.let { delete ->
                    TextButton(onClick = delete, contentPadding = PaddingValues(horizontal = AppSpacing.sm)) {
                        Text(
                            "删除",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.Danger
                        )
                    }
                }
            }
        }
    }
}

private fun meta(article: Article): String = buildList {
    add(article.versionLabel)
    article.handler?.let { add("在办：${it.name}") }
    when (article.status) {
        ArticleStatus.IN_REVIEW -> article.currentStep?.let { add("当前：${it.label}") }
        ArticleStatus.RETURNED -> article.returnedAt?.let { add("退回至：${it.label}") }
        ArticleStatus.SIGNED -> add("已含署名行")
        ArticleStatus.DRAFT -> Unit
    }
}.joinToString(" · ")
