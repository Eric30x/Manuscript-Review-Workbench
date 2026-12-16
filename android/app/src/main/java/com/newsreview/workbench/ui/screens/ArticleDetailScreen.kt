package com.newsreview.workbench.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.*
import com.newsreview.workbench.ui.*
import com.newsreview.workbench.ui.components.*
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.delay

private val SHEET_TABS = listOf("AI 审稿台", "人工批注", "流转与版本")
private val AI_FILTERS = listOf("全部", "待处理", "高风险", "已处置")

/**
 * 稿件详情与 AI 审稿主战场：
 * 1. 顶部报头 + 动态审核链 + 快捷字号 / 版本 Diff / 迷你小墨陪伴角标
 * 2. 正文上方可折叠「小墨 AI 副驾驶舞台」，默认克制折叠保障正文首屏视野开阔
 * 3. 高呼吸感衬线正文稿纸，克制细下划线标出 AI 疑点，点中弹出不遮挡正文的底部停靠批注卡并支持上一条/下一条切换
 * 4. 底部三页签审稿台抽屉（AI 审稿台 / 人工批注 / 流转与版本）+ 角色精准操作栏
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleDetailScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onOpenAi: () -> Unit,
    onEdit: () -> Unit,
    onPickReviewer: () -> Unit,
    onOpenDiff: (fromVersion: Int, toVersion: Int) -> Unit = { _, _ -> },
    initialParagraph: Int = -1,
    onOpenTodo: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val role = state.role ?: Role.WRITER
    val fontIndex by vm.documentFontIndex.collectAsStateWithLifecycle()
    val bodyFontSize = AppType.documentSizes[fontIndex.coerceIn(0, AppType.documentSizes.lastIndex)]
    val listState = rememberLazyListState()

    var focusedParagraph by remember(articleId) { mutableIntStateOf(initialParagraph) }
    var sheetOpen by remember { mutableStateOf(false) }
    var sheetTab by remember(articleId) { mutableIntStateOf(0) } // 0=AI, 1=批注, 2=流转与版本
    var aiFilter by remember { mutableIntStateOf(0) }
    var selectedFinding by remember { mutableStateOf<Finding?>(null) }

    var showReturnDialog by remember { mutableStateOf(false) }
    var showCommentDialog by remember { mutableStateOf(false) }
    var commentTargetParagraph by remember { mutableStateOf<Int?>(null) }
    var showSignConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showWithdrawConfirm by remember { mutableStateOf(false) }
    var showUploadDialog by remember { mutableStateOf(false) }
    var showRoleSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var flashBanner by remember { mutableStateOf<String?>(null) }
    var celebratePulse by remember { mutableStateOf(false) }

    LaunchedEffect(celebratePulse) {
        if (celebratePulse) {
            delay(1100)
            celebratePulse = false
        }
    }

    // 消费外部段落跳转请求
    LaunchedEffect(state.pendingJump) {
        val jump = state.pendingJump
        if (jump != null && jump.articleId == articleId) {
            focusedParagraph = jump.paragraph
            vm.consumeParagraphJump()
            listState.animateScrollToItem(index = (jump.paragraph + 3).coerceAtLeast(0))
        }
    }

    LaunchedEffect(focusedParagraph) {
        if (focusedParagraph >= 0) {
            // header items = 3 (masthead + return banner/ai stage + divider)
            listState.animateScrollToItem(index = (focusedParagraph + 2).coerceAtLeast(0))
        }
    }

    LaunchedEffect(flashBanner) {
        if (flashBanner != null) {
            delay(1800)
            flashBanner = null
        }
    }

    val isHandledByMe = state.isHandledByMe(article)
    val isWriterOwner = role == Role.WRITER && state.activeMember == null

    val canEdit = article.canEdit ||
        (isWriterOwner && (article.status == ArticleStatus.DRAFT || article.status == ArticleStatus.RETURNED)) ||
        isHandledByMe

    val canSubmit = "SUBMIT" in article.allowedActions || "RESUBMIT" in article.allowedActions ||
        (isWriterOwner && (article.status == ArticleStatus.DRAFT || article.status == ArticleStatus.RETURNED))
    val canWithdraw = "WITHDRAW" in article.allowedActions
    val canReviewAct = ("PASS" in article.allowedActions || "SIGN" in article.allowedActions) || isHandledByMe
    val canDelete = article.canDelete || (isWriterOwner && article.status == ArticleStatus.DRAFT)

    val openFindings = article.findings.filter { it.isOpen }
    val reviewQueue = remember(article.findings) {
        val active = article.findings.filter { it.anchorState != "LOST" && !it.isIgnoredState }
        if (active.isNotEmpty()) active.sortedWith(compareBy({ !it.isOpen }, { it.paragraphIndex }, { it.start }))
        else article.findings.sortedBy { it.paragraphIndex }
    }
    val checkRunning = state.activeCheckJob?.let { it.articleId == article.id && it.status == "RUNNING" } == true
    val liveXiaoMoMood = when {
        checkRunning -> MascotMood.SCANNING
        celebratePulse -> MascotMood.SUCCESS
        !state.checkError.isNullOrBlank() -> MascotMood.ERROR
        article.status == ArticleStatus.SIGNED -> MascotMood.SUCCESS
        article.hasChecked && openFindings.isEmpty() -> MascotMood.SUCCESS
        article.hasChecked && openFindings.isNotEmpty() -> MascotMood.ALERT
        else -> MascotMood.IDLE
    }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.PageBg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部导航条（右上角克制嵌入迷你小墨陪伴角标，不遮挡正文视线）
            ScreenTopBar(
                title = "稿件审校",
                subtitle = metas(article.versionLabel, "${article.displayWordCount} 字"),
                onBack = onBack,
                actions = {
                    // 迷你小墨陪伴入口：轻点展开/收起逐条批注
                    Surface(
                        onClick = {
                            if (selectedFinding != null) {
                                selectedFinding = null
                            } else {
                                val first = reviewQueue.firstOrNull { it.isOpen } ?: reviewQueue.firstOrNull()
                                if (first != null) {
                                    focusedParagraph = first.paragraphIndex
                                    selectedFinding = first
                                } else {
                                    sheetTab = 0
                                    sheetOpen = true
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = AppColors.AiBg.copy(alpha = 0.72f),
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            XiaoMoMascot(mood = liveXiaoMoMood, size = 24.dp)
                            if (openFindings.isNotEmpty()) {
                                Text(
                                    text = openFindings.size.toString(),
                                    style = AppType.pill,
                                    color = AppColors.AiDeep
                                )
                            }
                        }
                    }
                    // 字号循环切换
                    TextButton(
                        onClick = { vm.setDocumentFontIndex((fontIndex + 1) % AppType.documentSizes.size) },
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text("字号", style = AppType.pill, color = AppColors.InkSoft)
                    }
                    // 版本 Diff 入口（>=2 版本时直接亮出）
                    if (article.versions.size >= 2) {
                        IconButton(
                            onClick = {
                                val sorted = article.versions.sortedBy { it.no }
                                val prev = sorted[sorted.lastIndex - 1].no
                                val curr = sorted.last().no
                                onOpenDiff(prev, curr)
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.CompareArrows, contentDescription = "版本对比", tint = AppColors.Primary)
                        }
                    }
                    // 更多操作菜单
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Outlined.MoreHoriz, contentDescription = "更多", tint = AppColors.Ink)
                        }
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("切换体验角色（当前：${state.userName}）") },
                                leadingIcon = { Icon(Icons.Outlined.SwitchAccount, null) },
                                onClick = {
                                    showMoreMenu = false
                                    showRoleSheet = true
                                }
                            )
                            if (canEdit) {
                                DropdownMenuItem(
                                    text = { Text(if (role.isReviewer) "直接修订正文（审稿留痕）" else "编辑正文") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onEdit()
                                    }
                                )
                            }
                            if (state.connected && (article.editMode == "OWNER" || isWriterOwner) && article.status != ArticleStatus.SIGNED) {
                                DropdownMenuItem(
                                    text = { Text("上传新版 Word / 补充参考材料") },
                                    leadingIcon = { Icon(Icons.Outlined.UploadFile, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        vm.clearUploadError()
                                        showUploadDialog = true
                                    }
                                )
                            }
                            if (article.versions.size >= 2) {
                                DropdownMenuItem(
                                    text = { Text("查看版本演进对比 (Diff)") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CompareArrows, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val sorted = article.versions.sortedBy { it.no }
                                        onOpenDiff(sorted[sorted.lastIndex - 1].no, sorted.last().no)
                                    }
                                )
                            }
                            if (article.status == ArticleStatus.SIGNED) {
                                DropdownMenuItem(
                                    text = { Text("导出签发版 Word (.docx)") },
                                    leadingIcon = { Icon(Icons.Outlined.IosShare, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        vm.exportSigned(article) { file -> shareDocument(context, file) }
                                    }
                                )
                            }
                            if (canDelete) {
                                DropdownMenuItem(
                                    text = { Text("删除草稿", color = AppColors.Danger) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = AppColors.Danger) },
                                    onClick = {
                                        showMoreMenu = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            )

            // 主滚动区域：报头 + AI 主舞台 + 稿纸正文
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // 0. 报头 + 动态审稿链
                item(key = "header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.CardBg)
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.lg)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                        ) {
                            ArticleStatusPill(article)
                            Text(
                                text = metas(
                                    article.versionLabel,
                                    "${article.displayWordCount} 字",
                                    "${article.paragraphs.size} 段"
                                ),
                                style = AppType.meta,
                                color = AppColors.InkFaint
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = article.title,
                            style = AppType.docTitle,
                            color = AppColors.Ink,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        ChainBand(
                            members = article.chain,
                            fallbackText = "草稿阶段 · 发起送审后动态生成审核链与署名顺序"
                        )
                        if (article.attachments.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.AttachFile,
                                    contentDescription = null,
                                    tint = AppColors.InkFaint,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "参考材料：" + article.attachments.joinToString("、") { it.name },
                                    style = AppType.ledger,
                                    color = AppColors.InkSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 1. 退回提示 + 可折叠小墨 AI 审稿副驾驶舞台
                item(key = "ai-stage") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                    ) {
                        if (article.status == ArticleStatus.RETURNED && !article.returnNote.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AppRadius.inner),
                                color = AppColors.DangerBg,
                                border = BorderStroke(1.dp, AppColors.Danger.copy(alpha = 0.35f))
                            ) {
                                Column(modifier = Modifier.padding(AppSpacing.md)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Tag("已退回修改", AppColors.CardBg, AppColors.Danger)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "退回人：${article.returnedBy ?: "审稿人"}",
                                            style = AppType.ledger,
                                            color = AppColors.Danger
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(article.returnNote, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
                                }
                            }
                        }

                        AiCopilotStage(
                            article = article,
                            activeJob = state.activeCheckJob,
                            checkError = state.checkError,
                            onStartCheck = { vm.runAiCheck(article.id) },
                            onOpenFindings = {
                                val first = reviewQueue.firstOrNull { it.isOpen } ?: reviewQueue.firstOrNull()
                                if (first != null) {
                                    focusedParagraph = first.paragraphIndex
                                    selectedFinding = first
                                } else {
                                    sheetTab = 0
                                    sheetOpen = true
                                }
                            }
                        )

                        // 快速切页条（AI 批注 / 人工批注 / 流转与版本）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                        ) {
                            QuickDrawerChip(
                                label = "AI 核验",
                                badge = openFindings.size,
                                accent = AppColors.Ai,
                                modifier = Modifier.weight(1f)
                            ) {
                                sheetTab = 0
                                sheetOpen = true
                            }
                            QuickDrawerChip(
                                label = "人工批注",
                                badge = article.comments.size,
                                accent = AppColors.Primary,
                                modifier = Modifier.weight(1f)
                            ) {
                                sheetTab = 1
                                sheetOpen = true
                            }
                            QuickDrawerChip(
                                label = "流转·${article.versions.size}版",
                                badge = 0,
                                accent = AppColors.InkSoft,
                                modifier = Modifier.weight(1f)
                            ) {
                                sheetTab = 2
                                sheetOpen = true
                            }
                        }
                    }
                }

                // 2. 稿纸正文段落（每段支持彩色下划线点击联动 + 段落定位竖线 + 加批注）
                itemsIndexed(article.paragraphs, key = { idx, _ -> "p-$idx" }) { index, text ->
                    val paraFindings = article.findings.filter {
                        it.paragraphIndex == index && it.anchorState != "LOST" && !it.isIgnoredState
                    }
                    val paraComments = article.comments.filter { it.paragraphIndex == index }
                    val isFocused = index == focusedParagraph

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (isFocused) AppColors.PrimaryContainer.copy(alpha = 0.25f) else AppColors.CardBg
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpacing.lg, vertical = 10.dp)
                        ) {
                            // 定位高亮竖条
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(if (isFocused) 44.dp else 0.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(AppColors.Primary)
                            )
                            if (isFocused) Spacer(Modifier.width(10.dp))

                            Column(Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "P${index + 1}",
                                        style = AppType.ledger,
                                        color = if (isFocused) AppColors.Primary else AppColors.InkFaint
                                    )
                                    if (paraFindings.isNotEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        val hasHigh = paraFindings.any { it.isOpen && it.risk == "HIGH" }
                                        Text(
                                            text = "· ${paraFindings.size} 处提示",
                                            style = AppType.ledger,
                                            color = if (hasHigh) AppColors.Danger else AppColors.Ai,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    focusedParagraph = index
                                                    selectedFinding = paraFindings.firstOrNull { it.isOpen } ?: paraFindings.first()
                                                }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (paraComments.isNotEmpty()) {
                                        Spacer(Modifier.width(6.dp))
                                        Tag(
                                            text = "批注 ${paraComments.size}",
                                            background = AppColors.PrimaryContainer,
                                            foreground = AppColors.Primary,
                                            modifier = Modifier.clickable {
                                                sheetTab = 1
                                                sheetOpen = true
                                            }
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (canReviewAct) {
                                        Text(
                                            text = "+ 批注",
                                            style = AppType.ledger,
                                            color = AppColors.InkFaint,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    commentTargetParagraph = index
                                                    showCommentDialog = true
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                DocumentBodyText(
                                    text = text,
                                    findings = paraFindings,
                                    fontSize = bodyFontSize,
                                    activeFindingId = selectedFinding?.id,
                                    onFindingTap = { finding ->
                                        focusedParagraph = index
                                        selectedFinding = finding
                                    }
                                )

                                // 原位还原该段之后的图表
                                article.tables.filter { it.afterParagraph == index }.forEach { table ->
                                    Spacer(Modifier.height(10.dp))
                                    DocumentTable(table)
                                }
                                article.images.filter { it.afterParagraph == index }.forEach { img ->
                                    Spacer(Modifier.height(10.dp))
                                    DocumentFigure(img)
                                }
                            }
                        }
                    }
                }

                // 3. 动态署名行与终稿导出卡片
                item(key = "footer") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AppColors.CardBg)
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        if (article.status == ArticleStatus.SIGNED) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AppRadius.card),
                                color = AppColors.SuccessBg.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, AppColors.Success.copy(alpha = 0.35f))
                            ) {
                                Column(Modifier.padding(AppSpacing.lg)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        XiaoMoMascot(mood = MascotMood.SUCCESS, size = 38.dp)
                                        Column {
                                            Text("终审已签发 · 动态署名排版", style = AppType.rowTitle, color = AppColors.Success)
                                            Text("终稿内容已锁定，导出 Word 将自动附带文末署名行", style = AppType.meta, color = AppColors.InkSoft)
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(AppRadius.chip),
                                        color = AppColors.CardBg
                                    ) {
                                        Text(
                                            text = article.signedLine ?: "已由审稿链签发",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = AppType.docSerif),
                                            color = AppColors.Ink,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            // 非遮挡停靠式逐条批注面板（阅读上方正文上下文不受阻挡，支持上一条/下一条顺畅切换）
            val activeFinding = selectedFinding?.let { cur ->
                article.findings.firstOrNull { it.id == cur.id } ?: cur
            }
            AnimatedVisibility(
                visible = activeFinding != null,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                activeFinding?.let { liveFinding ->
                    val currentIdx = reviewQueue.indexOfFirst { it.id == liveFinding.id }
                    val total = reviewQueue.size.coerceAtLeast(1)
                    val displayIdx = if (currentIdx >= 0) currentIdx + 1 else 1
                    val canPrev = currentIdx > 0
                    val canNext = currentIdx >= 0 && currentIdx < reviewQueue.lastIndex

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = AppColors.PageBg,
                        shadowElevation = 12.dp,
                        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = AppSpacing.lg, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // 停靠面板标题栏：迷你小墨陪伴 + 上一条/下一条 + 全部列表 + 收起
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                XiaoMoMascot(mood = liveXiaoMoMood, size = 28.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "小墨批注 · $displayIdx / $total",
                                    style = AppType.rowTitle,
                                    color = AppColors.Ink,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        if (canPrev) {
                                            val prev = reviewQueue[currentIdx - 1]
                                            focusedParagraph = prev.paragraphIndex
                                            selectedFinding = prev
                                        }
                                    },
                                    enabled = canPrev,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.ChevronLeft,
                                        contentDescription = "上一条",
                                        tint = if (canPrev) AppColors.Ink else AppColors.LineStrong
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (canNext) {
                                            val next = reviewQueue[currentIdx + 1]
                                            focusedParagraph = next.paragraphIndex
                                            selectedFinding = next
                                        }
                                    },
                                    enabled = canNext,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.ChevronRight,
                                        contentDescription = "下一条",
                                        tint = if (canNext) AppColors.Ink else AppColors.LineStrong
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        selectedFinding = null
                                        sheetTab = 0
                                        sheetOpen = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("列表", style = AppType.pill, color = AppColors.Primary)
                                }
                                IconButton(
                                    onClick = { selectedFinding = null },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "收起批注",
                                        tint = AppColors.InkSoft,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 300.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                FindingCard(
                                    finding = liveFinding,
                                    showActions = article.status != ArticleStatus.SIGNED,
                                    canEdit = canEdit,
                                    adopted = article.isAdopted(liveFinding.id),
                                    onApply = {
                                        vm.recordAdoption(article.id, liveFinding.id, "ADOPT", apply = true)
                                        celebratePulse = true
                                        if (canNext) {
                                            val next = reviewQueue[currentIdx + 1]
                                            focusedParagraph = next.paragraphIndex
                                            selectedFinding = next
                                        }
                                    },
                                    onUndo = {
                                        vm.recordAdoption(article.id, liveFinding.id, "UNDO", apply = true)
                                    },
                                    onCopy = {
                                        val txt = liveFinding.directReplacement ?: liveFinding.suggestions.firstOrNull().orEmpty()
                                        clipboard.setText(AnnotatedString(txt))
                                        vm.recordAdoption(article.id, liveFinding.id, "COPY", apply = false)
                                    },
                                    onToggleIgnore = {
                                        vm.setIssueDisposition(
                                            article.id,
                                            liveFinding.id,
                                            if (liveFinding.isIgnoredState) "OPEN" else "IGNORED"
                                        )
                                    },
                                    onMarkVerify = {
                                        vm.setIssueDisposition(
                                            article.id,
                                            liveFinding.id,
                                            if (liveFinding.isVerifyMarked) "OPEN" else "VERIFY"
                                        )
                                    },
                                    onMarkConfirm = {
                                        vm.setIssueDisposition(
                                            article.id,
                                            liveFinding.id,
                                            if (liveFinding.isConfirmedState) "OPEN" else "CONFIRMED"
                                        )
                                    },
                                    onComment = {
                                        selectedFinding = null
                                        commentTargetParagraph = liveFinding.paragraphIndex
                                        showCommentDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 底部角色精准操作条（查看逐条批注时暂时收起，把垂直空间完全还给正文上下文）
            if (activeFinding == null) {
                HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
                DetailBottomBar(
                    article = article,
                    role = role,
                    busy = state.busy,
                    canEdit = canEdit,
                    canSubmit = canSubmit,
                    canWithdraw = canWithdraw,
                    canReviewAct = canReviewAct,
                    onEdit = onEdit,
                    onSubmit = {
                        when {
                            article.needsRevisionBeforeResubmit -> {
                                onEdit()
                            }
                            article.needsFreshCheckForSubmit -> {
                                vm.runAiCheck(article.id)
                                vm.notify(
                                    if (article.isCheckStale) "正文已修改，先由小墨重新核验后再送审"
                                    else "送审前先由小墨把关全文，检查完成后即可送审"
                                )
                            }
                            else -> onPickReviewer()
                        }
                    },
                    onWithdraw = { showWithdrawConfirm = true },
                    onReturn = { showReturnDialog = true },
                    onPass = onPickReviewer,
                    onSign = { showSignConfirm = true },
                    onExport = {
                        vm.exportSigned(article) { file -> shareDocument(context, file) }
                    },
                    canSwitchToHandler = !state.connected || (
                        state.activeMember == null && article.handler?.let { it.memberId == null || it.role != null } != false
                    ),
                    onSwitchToHandler = { targetName, targetRole ->
                        vm.switchToHandler(targetName, targetRole) {
                            vm.openArticle(article.id) {}
                        }
                    }
                )
            }
        }

        // 中央轻量操作确认反馈
        AnimatedVisibility(
            visible = flashBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 84.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = AppColors.Ink,
                shadowElevation = 6.dp
            ) {
                Text(
                    text = flashBanner.orEmpty(),
                    style = AppType.pill,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }

    // 审稿台三页签底部抽屉（AI 审稿台 / 人工批注 / 流转与版本）
    if (sheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.PageBg,
            shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .navigationBarsPadding()
            ) {
                // 抽屉标题栏角落嵌入克制迷你小墨陪伴
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    XiaoMoMascot(mood = liveXiaoMoMood, size = 28.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (openFindings.isNotEmpty()) "小墨审稿台 · ${openFindings.size} 项待核" else "小墨审稿台",
                        style = AppType.rowTitle,
                        color = AppColors.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { sheetOpen = false }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = AppColors.InkSoft, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                SegmentedRow(
                    options = SHEET_TABS,
                    selected = sheetTab,
                    onSelect = { sheetTab = it },
                    contentPadding = PaddingValues(horizontal = AppSpacing.lg)
                )
                Spacer(Modifier.height(AppSpacing.sm))

                when (sheetTab) {
                    // Tab 0: AI 审稿台
                    0 -> {
                        val filteredFindings = article.findings.filter { f ->
                            when (aiFilter) {
                                1 -> f.isOpen
                                2 -> f.isOpen && f.risk == "HIGH"
                                3 -> !f.isOpen
                                else -> true
                            }
                        }
                        FilterChips(
                            options = AI_FILTERS,
                            selected = aiFilter,
                            onSelect = { aiFilter = it },
                            contentPadding = PaddingValues(horizontal = AppSpacing.lg)
                        )
                        Spacer(Modifier.height(AppSpacing.sm))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                        ) {
                            if (filteredFindings.isEmpty()) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(AppRadius.card),
                                        color = AppColors.CardBg
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(AppSpacing.lg),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                                        ) {
                                            XiaoMoMascot(
                                                mood = if (article.hasChecked) MascotMood.SUCCESS else MascotMood.IDLE,
                                                size = 46.dp
                                            )
                                            Column {
                                                Text(
                                                    if (!article.hasChecked) "尚未运行小墨把关" else "当前筛选下没有待处理项",
                                                    style = AppType.rowTitle,
                                                    color = AppColors.Ink
                                                )
                                                Text(
                                                    if (!article.hasChecked) "点击上方按钮立刻开始规则+DeepSeek双引擎检查"
                                                    else "这一类问题已经全部处理干净啦",
                                                    style = AppType.meta,
                                                    color = AppColors.InkSoft
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(filteredFindings, key = { it.id }) { finding ->
                                    FindingCard(
                                        finding = finding,
                                        showActions = article.status != ArticleStatus.SIGNED,
                                        canEdit = canEdit,
                                        adopted = article.isAdopted(finding.id),
                                        onJump = {
                                            sheetOpen = false
                                            focusedParagraph = finding.paragraphIndex
                                            selectedFinding = finding
                                        },
                                        onApply = {
                                            vm.recordAdoption(article.id, finding.id, "ADOPT", apply = true)
                                            celebratePulse = true
                                        },
                                        onUndo = {
                                            vm.recordAdoption(article.id, finding.id, "UNDO", apply = true)
                                        },
                                        onCopy = {
                                            val txt = finding.directReplacement ?: finding.suggestions.firstOrNull().orEmpty()
                                            clipboard.setText(AnnotatedString(txt))
                                            vm.recordAdoption(article.id, finding.id, "COPY", apply = false)
                                        },
                                        onToggleIgnore = {
                                            vm.setIssueDisposition(
                                                article.id,
                                                finding.id,
                                                if (finding.isIgnoredState) "OPEN" else "IGNORED"
                                            )
                                        },
                                        onMarkVerify = {
                                            vm.setIssueDisposition(
                                                article.id,
                                                finding.id,
                                                if (finding.isVerifyMarked) "OPEN" else "VERIFY"
                                            )
                                        },
                                        onMarkConfirm = {
                                            vm.setIssueDisposition(
                                                article.id,
                                                finding.id,
                                                if (finding.isConfirmedState) "OPEN" else "CONFIRMED"
                                            )
                                        },
                                        onComment = {
                                            sheetOpen = false
                                            commentTargetParagraph = finding.paragraphIndex
                                            showCommentDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Tab 1: 人工批注
                    1 -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                        ) {
                            if (canReviewAct) {
                                item {
                                    OutlinedButton(
                                        onClick = {
                                            sheetOpen = false
                                            commentTargetParagraph = focusedParagraph.takeIf { it >= 0 }
                                            showCommentDialog = true
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(AppRadius.btn)
                                    ) {
                                        Text("+ 添加一条审稿批注")
                                    }
                                }
                            }
                            if (article.comments.isEmpty()) {
                                item { EmptyHint("目前还没有人工批注。审稿人可点击段落右侧「+ 批注」精准锚定意见。") }
                            } else {
                                items(article.comments.reversed(), key = { it.id }) { comment ->
                                    CommentCard(
                                        comment = comment,
                                        canToggle = role == Role.WRITER,
                                        onToggle = {
                                            val next = if (comment.status == CommentStatus.OPEN) CommentStatus.DONE else CommentStatus.OPEN
                                            vm.setCommentStatus(article.id, comment.id, next)
                                        },
                                        onJump = comment.paragraphIndex?.let { pIdx ->
                                            {
                                                sheetOpen = false
                                                focusedParagraph = pIdx
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Tab 2: 流转记录与版本历史（含一键 Diff）
                    2 -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                        ) {
                            item {
                                SectionCard(title = "动态审核链") {
                                    ChainBand(members = article.chain, fallbackText = "暂未送审")
                                }
                            }
                            item {
                                SectionCard(title = "版本演进 (${article.versions.size} 版)") {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val sortedVersions = article.versions.sortedByDescending { it.no }
                                        sortedVersions.forEachIndexed { idx, v ->
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(AppRadius.chip),
                                                color = AppColors.Surface2,
                                                border = BorderStroke(1.dp, AppColors.Line)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Text(v.displayLabel, style = AppType.rowTitle, color = AppColors.Ink)
                                                            Tag("v${v.no}", AppColors.SurfaceSunken, AppColors.InkSoft)
                                                            if (v.sealed) Tag("已定版", AppColors.PrimaryContainer, AppColors.Primary)
                                                        }
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(
                                                            "${v.author} · ${v.note.ifBlank { "正文保存" }} · ${formatTime(v.createdAt)}",
                                                            style = AppType.ledger,
                                                            color = AppColors.InkFaint
                                                        )
                                                    }
                                                    val older = sortedVersions.getOrNull(idx + 1)
                                                    if (older != null) {
                                                        TextButton(
                                                            onClick = {
                                                                sheetOpen = false
                                                                onOpenDiff(older.no, v.no)
                                                            },
                                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                                        ) {
                                                            Text("对比 v${older.no}", color = AppColors.Primary, style = AppType.pill)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                SectionCard(title = "全链流转台账") {
                                    if (article.timeline.isEmpty() && article.activity.isEmpty()) {
                                        EmptyHint("送审、批注、采纳、修订与签发记录都会按时间顺序沉淀在这里。")
                                    } else {
                                        Column {
                                            val merged = article.timeline.sortedByDescending { it.at }
                                            merged.forEachIndexed { idx, entry ->
                                                LedgerRow(entry = entry, isLast = idx == merged.lastIndex)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

        }
    }

    // 退回修改弹窗
    if (showReturnDialog) {
        val anchorIdx = focusedParagraph.takeIf { it in article.paragraphs.indices }
        val anchorQuote = anchorIdx?.let { article.paragraphs[it].take(30) }
        NoteInputDialog(
            title = "退回给写稿人修改",
            label = "写明需要修改的具体位置和原因（写稿人重提将直接回到你这里）",
            confirmText = "确认退回",
            onConfirm = { note ->
                showReturnDialog = false
                vm.returnToWriter(article.id, note, anchorIdx, anchorQuote)
                flashBanner = "已退回修改"
            },
            onDismiss = { showReturnDialog = false }
        )
    }

    // 添加人工批注弹窗
    if (showCommentDialog) {
        val pIdx = commentTargetParagraph?.takeIf { it in article.paragraphs.indices }
        val quote = pIdx?.let { article.paragraphs[it].take(32) }
        NoteInputDialog(
            title = if (pIdx != null) "为第 ${pIdx + 1} 段添加批注" else "添加全文批注",
            label = quote?.let { "锚定原句：“$it…”" } ?: "输入审核批注内容",
            confirmText = "保存批注",
            onConfirm = { note ->
                showCommentDialog = false
                vm.addComment(article.id, pIdx, quote, note)
                flashBanner = "批注已保存"
            },
            onDismiss = { showCommentDialog = false }
        )
    }

    // 终审签发确认弹窗
    if (showSignConfirm) {
        AlertDialog(
            onDismissRequest = { showSignConfirm = false },
            containerColor = AppColors.CardBg,
            title = { Text("确认终审签发？", style = AppType.h2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "签发后稿件将锁定终稿，并按实际参与审稿链自动生成文末动态署名行，可随时导出签发版 Word。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.InkSoft
                    )
                    if (article.openFindingCount > 0) {
                        Text(
                            "提示：当前尚有 ${article.openFindingCount} 处小墨提示未关闭，请确认均已人工复核无误。",
                            style = AppType.meta,
                            color = AppColors.Warn
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignConfirm = false
                        vm.sign(article.id) { flashBanner = "已终审签发" }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success, contentColor = Color.White)
                ) {
                    Text("确认签发")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignConfirm = false }) { Text("再看看") }
            }
        )
    }

    // 删除草稿确认
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = AppColors.CardBg,
            title = { Text("删除这篇草稿？") },
            text = { Text("草稿删除后不可恢复，确定继续吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteDraft(article.id, onDone = onBack)
                }) { Text("删除", color = AppColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    // 撤回送审确认
    if (showWithdrawConfirm) {
        AlertDialog(
            onDismissRequest = { showWithdrawConfirm = false },
            containerColor = AppColors.CardBg,
            title = { Text("撤回本次送审？") },
            text = { Text("审稿人尚未处理这篇稿件，撤回后你可以继续编辑或改选审稿人。") },
            confirmButton = {
                Button(onClick = {
                    showWithdrawConfirm = false
                    vm.withdraw(article.id)
                    flashBanner = "已撤回送审"
                }) { Text("确认撤回") }
            },
            dismissButton = {
                TextButton(onClick = { showWithdrawConfirm = false }) { Text("取消") }
            }
        )
    }

    // 上传新版 / 补充参考材料
    if (showUploadDialog) {
        WordUploadDialog(
            revision = true,
            busy = state.busy,
            error = state.uploadError,
            onUpload = { manuscriptUri, materialUris ->
                vm.uploadWord(manuscriptUri, materialUris, id = article.id) {
                    showUploadDialog = false
                    flashBanner = "新版与材料已上传"
                }
            },
            onDismiss = { showUploadDialog = false }
        )
    }

    if (showRoleSheet) {
        RoleSwitcherSheet(
            currentUserName = state.userName,
            identities = state.switchableIdentities,
            pendingCountOf = { state.pendingCountFor(it) },
            connected = state.connected,
            onPick = { picked ->
                showRoleSheet = false
                vm.switchToIdentity(picked) { vm.openArticle(article.id) {} }
            },
            onDismiss = { showRoleSheet = false }
        )
    }
}

@Composable
private fun QuickDrawerChip(
    label: String,
    badge: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(AppRadius.chip),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(label, style = AppType.pill, color = AppColors.Ink)
            if (badge > 0) {
                Spacer(Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(badge.toString(), style = AppType.ledger, color = accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DetailBottomBar(
    article: Article,
    role: Role,
    busy: Boolean,
    canEdit: Boolean,
    canSubmit: Boolean,
    canWithdraw: Boolean,
    canReviewAct: Boolean,
    onEdit: () -> Unit,
    onSubmit: () -> Unit,
    onWithdraw: () -> Unit,
    onReturn: () -> Unit,
    onPass: () -> Unit,
    onSign: () -> Unit,
    onExport: () -> Unit,
    canSwitchToHandler: Boolean,
    onSwitchToHandler: (String?, Role) -> Unit
) {
    Surface(color = AppColors.CardBg) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                article.status == ArticleStatus.SIGNED -> {
                    Button(
                        onClick = onExport,
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success, contentColor = Color.White)
                    ) {
                        Icon(Icons.Outlined.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导出签发版 Word (.docx)", fontWeight = FontWeight.SemiBold)
                    }
                }

                canReviewAct -> {
                    OutlinedButton(
                        onClick = onReturn,
                        enabled = !busy,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        border = BorderStroke(1.dp, AppColors.Danger.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Danger),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text("退回", style = AppType.pill)
                    }
                    OutlinedButton(
                        onClick = onSign,
                        enabled = !busy,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        border = BorderStroke(1.dp, AppColors.Success.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Success),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text("直接签发", style = AppType.pill)
                    }
                    Button(
                        onClick = onPass,
                        enabled = !busy,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary, contentColor = Color.White)
                    ) {
                        Text("转交下一审", fontWeight = FontWeight.SemiBold)
                    }
                }

                canSubmit -> {
                    if (canEdit && !article.needsRevisionBeforeResubmit) {
                        OutlinedButton(
                            onClick = onEdit,
                            enabled = !busy,
                            modifier = Modifier
                                .weight(0.9f)
                                .height(46.dp),
                            shape = RoundedCornerShape(AppRadius.btn)
                        ) {
                            Text("编辑正文")
                        }
                    }
                    Button(
                        onClick = onSubmit,
                        enabled = !busy,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                article.needsRevisionBeforeResubmit -> AppColors.Primary
                                article.needsFreshCheckForSubmit -> AppColors.Ai
                                else -> AppColors.Primary
                            },
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = when {
                                article.needsRevisionBeforeResubmit -> "修改正文并重提"
                                article.isCheckStale -> "重新核验后再送审"
                                !article.hasChecked -> "先让小墨检查再送审"
                                article.status == ArticleStatus.RETURNED -> "重新送审"
                                else -> "提交送审"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                else -> {
                    // 非当前处理人：展示当前在谁手里，并给一键切换视角快捷按钮（演示/协同神器）
                    val targetRole = when {
                        article.status == ArticleStatus.IN_REVIEW -> article.handlerRole ?: Role.REVIEW_L1
                        article.status == ArticleStatus.RETURNED || article.status == ArticleStatus.DRAFT -> Role.WRITER
                        else -> null
                    }
                    val targetName = when {
                        article.status == ArticleStatus.IN_REVIEW -> article.handlerName?.takeIf { it.isNotBlank() } ?: targetRole?.displayName
                        article.status == ArticleStatus.RETURNED || article.status == ArticleStatus.DRAFT -> article.ownerName?.takeIf { it.isNotBlank() } ?: Role.WRITER.displayName
                        else -> null
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when (article.status) {
                                ArticleStatus.IN_REVIEW -> "当前由 ${article.handlerName ?: "审稿人"} 审稿中"
                                ArticleStatus.RETURNED -> "已退回，等待写稿人修改"
                                else -> "草稿整理中"
                            },
                            style = AppType.rowTitle,
                            color = AppColors.Ink
                        )
                        if (canSwitchToHandler) {
                            Text("你可以随时切换角色继续推进", style = AppType.ledger, color = AppColors.InkFaint)
                        }
                    }
                    if (canWithdraw) {
                        OutlinedButton(
                            onClick = onWithdraw,
                            enabled = !busy,
                            modifier = Modifier.height(40.dp),
                            shape = RoundedCornerShape(AppRadius.btn),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("撤回", style = AppType.pill)
                        }
                    }
                    if (canSwitchToHandler && targetRole != null && targetName != null) {
                        FilledTonalButton(
                            onClick = { onSwitchToHandler(targetName, targetRole) },
                            enabled = !busy,
                            modifier = Modifier.height(40.dp),
                            shape = RoundedCornerShape(AppRadius.btn),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = AppColors.PrimaryContainer,
                                contentColor = AppColors.Primary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("切为 $targetName", style = AppType.pill)
                        }
                    }
                }
            }
        }
    }
}
