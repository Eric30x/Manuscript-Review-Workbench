package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.check.CheckReport
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.ReviewComment
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.Masthead
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.StatusWord
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.Vsep
import com.newsreview.workbench.ui.components.AgreementRow
import com.newsreview.workbench.ui.components.AnchoredNoteDialog
import com.newsreview.workbench.ui.components.ChainBand
import com.newsreview.workbench.ui.components.CommentCard
import com.newsreview.workbench.ui.components.DocumentBodyText
import com.newsreview.workbench.ui.components.DocumentFigure
import com.newsreview.workbench.ui.components.DocumentTable
import com.newsreview.workbench.ui.components.DocumentFooter
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.EvidenceSheet
import com.newsreview.workbench.ui.components.FindingCard
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.components.InlineNotes
import com.newsreview.workbench.ui.components.LedgerRow
import com.newsreview.workbench.ui.components.NoteInputDialog
import com.newsreview.workbench.ui.components.ReviewerOrb
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.components.SignerLineBlock
import com.newsreview.workbench.ui.components.VersionRow
import com.newsreview.workbench.ui.components.WordUploadDialog
import com.newsreview.workbench.ui.components.chainProgressText
import com.newsreview.workbench.ui.components.statusUnderlineColor
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.shareDocument
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.delay

/*
 * 稿件详情 v2「报头 · 台账」。
 *
 * 与旧版的三点差别，都落在"后台感 → 印刷感"这条线上：
 *  1. 首屏不再有深色横幅：报头就是眉标 + 标题 + 一行 meta，层级由标题字号落差撑起。
 *  2. 分层只剩一条 hairline：纸面没有边框，右栏没有卡片底，只有栏间竖线。
 *  3. 一屏只有一个实心按钮 = 当前角色的主行动；签发这种"自决"动作降为描边次按钮。
 *
 * 右栏与窄屏底部弹层共用同一份 [PanelColumn]，三页签也共用：流转 / 批注 / AI 检查。
 */

private const val WIDE_BREAKPOINT_DP = 1024
private const val PAPER_MAX_WIDTH_DP = 680
private const val RAIL_WIDTH_DP = 200
private const val PANEL_WIDTH_DP = 360
private const val PEEK_HEIGHT_DP = 64

/** 流转记录与审核链合并成同一个入口「审核流转」，一条时间线看完全过程。 */
private val PANEL_TABS = listOf("审核流转", "批注", "AI 检查")

/** 右栏默认页签：写稿人被退回时第一眼要看到退改意见；其余先看流转与链。 */
private fun defaultPanelTab(role: Role?, article: Article): Int =
    if (role == Role.WRITER && article.status == ArticleStatus.RETURNED) 1 else 0

@Composable
fun ArticleDetailScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onOpenAi: () -> Unit,
    onEdit: () -> Unit,
    onPickReviewer: () -> Unit,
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
    val role = state.role
    val connected = state.connected
    val report = remember(article) { vm.reportOf(article.id) }
    // AI 入口的计数：只看"还开着"的问题，忽略 / 已消解的都不算。
    val openFindings = article.findings.count { !it.ignored && !it.resolved }
    val everChecked = report != null || article.findings.isNotEmpty()
    val fontIndex by vm.documentFontIndex.collectAsStateWithLifecycle()
    val bodyFontSize = AppType.documentSizes[fontIndex.coerceIn(0, AppType.documentSizes.lastIndex)]
    val paperListState = rememberLazyListState()

    var panelTab by remember(articleId) { mutableIntStateOf(defaultPanelTab(role, article)) }
    var paragraph by remember(articleId) { mutableIntStateOf(initialParagraph) }
    var showReturnStrip by remember { mutableStateOf(false) }
    var sheetOpen by remember { mutableStateOf(false) }
    var legendOpen by remember { mutableStateOf(false) }
    var showSignConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showReturnDialog by remember { mutableStateOf(false) }
    var showCommentDialog by remember { mutableStateOf(false) }
    var showRevisionUpload by remember { mutableStateOf(false) }
    var historic by remember { mutableStateOf<Pair<ReviewComment, String>?>(null) }
    var sheetFinding by remember { mutableStateOf<Finding?>(null) }
    var flash by remember { mutableStateOf<String?>(null) }

    // ------------------------------------------------ 状态：能做什么
    // v3 起没有"三个角色"：谁都能写、谁都能审。一份稿子能做什么只由它当前的状态决定，
    // 不再由登录时挑的身份决定（登录页已经没有身份可选了）。
    // 联机时以后端 allowed_actions 为准（后端按那次请求的账号判定），离线演示按稿件状态推。
    val allowed = article.allowedActions
    val canSubmit = if (connected) allowed.any { it == "SUBMIT" || it == "RESUBMIT" }
    else article.status in listOf(ArticleStatus.DRAFT, ArticleStatus.RETURNED)
    val canReview = if (connected) "RETURN" in allowed
    else article.status == ArticleStatus.IN_REVIEW
    val canDelete = if (connected) "DELETE" in allowed
    else article.status == ArticleStatus.DRAFT
    val canSign = if (connected) "SIGN" in allowed
    else canReview && article.currentStep == ReviewStep.FINAL
    val canPass = if (connected) "PASS" in allowed
    else canReview && article.currentStep != ReviewStep.FINAL
    val canComment = if (connected) "COMMENT" in allowed else canReview
    val signed = article.status == ArticleStatus.SIGNED

    val exportAndShare: () -> Unit = {
        vm.exportSigned(article) { file ->
            runCatching { shareDocument(context, file) }
                .onFailure { vm.notify("没有可用的分享应用，文件已导出：" + file.name) }
        }
    }

    // 退回后还没上传新版：主按钮先给出"上传修改稿"，避免直接送审撞后端 409。
    val needsUploadFirst = canSubmit && connected &&
        article.status == ArticleStatus.RETURNED && !article.isCurrentDraft

    val primary: Pair<String, () -> Unit>? = when {
        signed -> "导出签发版 .docx" to exportAndShare
        needsUploadFirst -> "上传修改稿" to { showRevisionUpload = true }
        canSubmit -> (if (article.status == ArticleStatus.RETURNED) "重新送审" else "送审") to onPickReviewer
        canSign -> "确认签发" to { showSignConfirm = true }
        // AC-02 / PG-08：送下一审必须点名下一位审稿人，走选人页而不是直接放行。
        // 选人页按 status / allowed_actions 自行区分为「送初审 / 重新送审 / 送下一审」三种口径。
        canPass -> "送下一审" to onPickReviewer
        else -> null
    }

    val secondaries = mutableListOf<Pair<String, () -> Unit>>()
    if (canSubmit) secondaries += (if (needsUploadFirst) "在线改稿" else "编辑稿件") to onEdit
    if (canReview) secondaries += "退回修改" to { showReturnDialog = true }
    if (canDelete) secondaries += "删除草稿" to { showDeleteConfirm = true }

    // ------------------------------------------------ 跳转锚点（正文 ↔ 批注 / AI）
    val pendingJump = state.pendingJump
    LaunchedEffect(pendingJump) {
        if (pendingJump != null && pendingJump.articleId == articleId) {
            paragraph = pendingJump.paragraph
            showReturnStrip = true
            vm.consumeParagraphJump()
        }
    }
    val locateParagraph: (Int) -> Unit = { index ->
        paragraph = index
        showReturnStrip = true
    }
    val openComment: (Int?) -> Unit = { index ->
        if (index != null) paragraph = index
        showCommentDialog = true
    }
    val jumpToComment: (ReviewComment) -> Unit = { comment ->
        val target = comment.paragraphIndex
        if (target == null) {
            vm.notify("这条批注是对全篇说的，没有对应的原句。")
        } else if (comment.sourceVersion != null && comment.sourceVersion != article.currentVersion?.no) {
            vm.openHistoricalParagraph(article.id, comment.sourceVersion, target) { original ->
                historic = comment to original
            }
        } else {
            locateParagraph(target)
        }
    }

    // ------------------------------------------------ 正文纸面（两套布局共用）
    // showInlineActions：窄屏的主/次动作只出现在底部操作条上，行内不再重复一遍，
    // 否则同一屏会出现两个一模一样的实心主按钮（违反"一屏一个实心主行动"）。
    val paper: @Composable (Boolean) -> Unit = { showInlineActions ->
        val activeFindings = article.findings.filter { !it.ignored && !it.resolved }
        val charCount = article.paragraphs.sumOf { p -> p.count { ch -> !ch.isWhitespace() } }
        LazyColumn(
            state = paperListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppSpacing.xl,
                end = AppSpacing.xl,
                top = AppSpacing.lg,
                bottom = AppSpacing.huge
            )
        ) {
            item {
                // 报头 v3：眉标 → 标题 → 一行 meta → 一行"谁在办"。
                // 状态簇（状态胶囊 + 版本 / 字数 / 更新时间 + 当前处理人 / 级次 / 等待）照 Figma P3 排布，
                // 但整体压到 4 行以内 —— 点进稿件第一眼要看到文章，元信息不许占满首屏。
                Text(
                    text = "审稿工作台 | 稿件详情",
                    style = AppType.eyebrow,
                    color = AppColors.InkFaint
                )
                Spacer(Modifier.height(AppSpacing.sm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusWord(article.status)
                    Vsep()
                    Text(
                        text = article.versionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.InkFaint
                    )
                    Vsep()
                    Text(
                        text = charCount.toString() + " 字",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.InkFaint
                    )
                }
                Spacer(Modifier.height(AppSpacing.xxs))
                Text(
                    text = "当前处理人 " + (article.handlerName ?: "—") +
                        "  |  第 " + (article.checkRound ?: 1) + " 轮" +
                        "  |  更新 " + formatTime(article.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkSoft
                )
                Spacer(Modifier.height(AppSpacing.md))
                // 「AI 检查」的显式入口：稿件页首屏就看得见，谁都能点。
                // v3 起 AI 检查不是某个角色的特权，所以这里不挂任何身份门槛，也不藏在 ⋯ 里。
                // 没查过 → 点一下直接让小审跑一遍；查过 → 点开看结果（AI 页签）。
                AiCheckEntry(
                    connected = connected,
                    round = article.checkRound ?: 1,
                    openCount = openFindings,
                    everChecked = everChecked,
                    onOpen = {
                        when {
                            connected && !everChecked -> {
                                vm.check(article.id)
                                flash = "小审开始检查…"
                            }
                            !connected && !everChecked ->
                                flash = "离线模式：连上后端才能跑 AI 检查"
                        }
                        panelTab = 2
                        sheetOpen = true
                    }
                )
                if (showInlineActions) {
                    Spacer(Modifier.height(AppSpacing.lg))
                    ActionRow(primary = primary, secondaries = secondaries)
                }
                Spacer(Modifier.height(AppSpacing.lg))
                // 纸面唯一的边框：一条顶 hairline。
                Hairline()
                Spacer(Modifier.height(AppSpacing.xxl))
                // 纸面里的文档标题：衬线、居中（Figma P3 / P5）。窄屏会折两行，正是"一张纸"的样子。
                Text(
                    text = article.title,
                    style = AppType.docTitle,
                    color = AppColors.Ink,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(AppSpacing.xl))
                if (showReturnStrip) {
                    TextButton(onClick = { showReturnStrip = false }, contentPadding = PaddingValues(0.dp)) {
                        Text("↑ 回到批注列表", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            itemsIndexed(article.paragraphs) { index, text ->
                val paragraphFindings = activeFindings.filter { it.paragraphIndex == index }
                val paragraphComments = article.comments.filter { it.paragraphIndex == index }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AppSpacing.sm)
                ) {
                    DocumentBodyText(
                        text = text,
                        findings = paragraphFindings,
                        fontSize = bodyFontSize,
                        selected = index == paragraph,
                        onFindingTap = { sheetFinding = it }
                    )
                    if (paragraphComments.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.sm))
                        InlineNotes(
                            findings = paragraphFindings,
                            comments = paragraphComments,
                            onOpenEvidence = { sheetFinding = it }
                        )
                    }
                    if (canComment) {
                        TextButton(
                            onClick = { openComment(index) },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text(
                                "＋ 针对此段批注",
                                style = MaterialTheme.typography.labelMedium,
                                color = AppColors.Primary
                            )
                        }
                    }
                    // Word 里带进来的图与表按原位置还原：表在上、图在下，顺序照原文档。
                    article.tables.filter { it.afterParagraph == index }.forEach { table ->
                        DocumentTable(table)
                    }
                    article.images.filter { it.afterParagraph == index }.forEach { image ->
                        DocumentFigure(image)
                    }
                }
            }

            // 排在文末（或没标位置）的图表统一收在正文末尾、署名行之前。
            val tailTables = article.tables.filter { it.afterParagraph < 0 || it.afterParagraph >= article.paragraphs.size }
            val tailImages = article.images.filter { it.afterParagraph < 0 || it.afterParagraph >= article.paragraphs.size }
            if (tailTables.isNotEmpty() || tailImages.isNotEmpty()) {
                item {
                    tailTables.forEach { DocumentTable(it) }
                    tailImages.forEach { DocumentFigure(it) }
                }
            }

            article.signedLine?.let { signedLine ->
                item {
                    Spacer(Modifier.height(AppSpacing.md))
                    SignerLineBlock(signedLine = signedLine)
                }
            }

            if (article.attachments.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(AppSpacing.xl))
                    SectionCard(title = "附件与参考资料") {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                            article.attachments.forEach { attachment ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Tag(attachment.type, AppColors.Line, AppColors.InkSoft)
                                    Spacer(Modifier.width(AppSpacing.sm))
                                    Text(
                                        attachment.name + "　" + attachment.size,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AppColors.Ink
                                    )
                                }
                            }
                            Text(
                                "AI 给出的每一条依据都能指回上面这些材料的具体行；没传材料的稿件只做文字层检查。",
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkFaint
                            )
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(AppSpacing.xl))
                // 标注说明挪到正文末尾：它是一次性的解释，不该挡在文章前面。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { legendOpen = !legendOpen }
                        .padding(vertical = AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("标注说明", style = MaterialTheme.typography.labelMedium, color = AppColors.InkFaint)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (legendOpen) "收起" else "展开",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.InkFaint
                    )
                }
                if (legendOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                        LegendLine(
                            "待核实",
                            statusUnderlineColor(VerifyStatus.NEEDS_HUMAN),
                            "材料里查不到依据，要人来判断"
                        )
                        LegendLine(
                            "存在证据冲突",
                            statusUnderlineColor(VerifyStatus.CONFLICT),
                            "材料里的写法跟稿件对不上"
                        )
                        LegendLine(
                            "已有证据支持",
                            statusUnderlineColor(VerifyStatus.SUPPORTED),
                            "材料里能查到原句"
                        )
                        Text(
                            "点带底色的字句，弹出「稿件怎么说 / 材料怎么写」的对照。",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkSoft
                        )
                    }
                    Spacer(Modifier.height(AppSpacing.md))
                }
                FontSizeRow(fontIndex = fontIndex, onFontIndex = vm::setDocumentFontIndex)
                Spacer(Modifier.height(AppSpacing.md))
                DocumentFooter(paragraphs = article.paragraphs)
            }

            if (canDelete) {
                item {
                    Spacer(Modifier.height(AppSpacing.md))
                    TextButton(onClick = { showDeleteConfirm = true }) {
                        Text(
                            "删除这份草稿",
                            style = MaterialTheme.typography.labelMedium,
                            color = AppColors.Danger
                        )
                    }
                }
            }

            if (connected && article.status == ArticleStatus.RETURNED && article.isCurrentDraft) {
                item {
                    Spacer(Modifier.height(AppSpacing.md))
                    InfoBanner(
                        "修改稿已存为草稿，正式版号还是" + article.versionLabel + "；重新送审后回到" +
                            (article.returnedAt?.label ?: "退回环节") + "，前面已通过的环节不重审。"
                    )
                }
            }
        }
    }

    val panel: @Composable (Modifier) -> Unit = { modifier ->
        PanelColumn(
            vm = vm,
            article = article,
            report = report,
            role = role,
            connected = connected,
            busy = state.busy,
            panelTab = panelTab,
            onPanelTab = { panelTab = it },
            canComment = canComment,
            onJumpParagraph = locateParagraph,
            onOpenAi = onOpenAi,
            checkError = state.checkError,
            onAddCommentAt = openComment,
            onJumpComment = jumpToComment,
            onFlash = { flash = it },
            onCopySuggestion = { text ->
                clipboard.setText(AnnotatedString(text))
                flash = "已复制建议"
            },
            modifier = modifier
        )
    }

    // ------------------------------------------------ 布局：桌面三栏 / 窄屏单栏 + 上拉弹层
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        val wide = maxWidth >= WIDE_BREAKPOINT_DP.dp
        val sheetHeight = maxHeight * 0.82f
        if (wide) {
            Row(modifier = Modifier.fillMaxSize()) {
                DetailRail(
                    role = role,
                    todoCount = state.pendingForMe.size,
                    onOpenWorkbench = onBack,
                    onOpenTodo = onOpenTodo,
                    onOpenLibrary = onOpenLibrary,
                    modifier = Modifier
                        .width(RAIL_WIDTH_DP.dp)
                        .fillMaxHeight()
                )
                VerticalHairline()
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = PAPER_MAX_WIDTH_DP.dp)
                            .fillMaxHeight()
                    ) {
                        paper(true)
                    }
                }
                VerticalHairline()
                panel(
                    Modifier
                        .width(PANEL_WIDTH_DP.dp)
                        .fillMaxHeight()
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                ScreenTopBar(
                    title = article.title,
                    subtitle = metas(
                        article.versionLabel,
                        article.status.label,
                        article.handlerName?.let { "在办 " + it }
                    ),
                    onBack = onBack,
                    actions = {
                        // 顶栏右端两个动作照 Figma P3 / P5：Aa = 调正文号，⋯ = 开审核流转 / 批注 / AI 面板。
                        IconButton(onClick = {
                            val next = (fontIndex + 1) % AppType.documentSizes.size
                            vm.setDocumentFontIndex(next)
                            flash = "正文字号 " + AppType.documentSizes[next].value.toInt()
                        }) {
                            Text("Aa", style = AppType.section, color = AppColors.Ink)
                        }
                        IconButton(onClick = { sheetOpen = true }) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "更多", tint = AppColors.Ink)
                        }
                    }
                )
                Box(modifier = Modifier.weight(1f)) { paper(false) }
                Surface(onClick = { sheetOpen = true }, color = AppColors.CardBg) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Hairline()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(PEEK_HEIGHT_DP.dp)
                                .padding(horizontal = AppSpacing.lg),
                            verticalArrangement = Arrangement.Center
                        ) {
                            // 这一条就是"链上现在有谁"的可见答案：不展开也能一眼扫到经手人。
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "审核流转",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AppColors.Ink,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(AppSpacing.sm))
                                Text(
                                    article.chainSize.toString() + " 人在链",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.InkFaint
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "上拉展开",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.InkFaint
                                )
                            }
                            Spacer(Modifier.height(AppSpacing.xxs))
                            Text(
                                text = if (article.chain.isEmpty()) "还没有审核链数据。"
                                else article.chain.joinToString("  →  ") { it.name },
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                BottomActionBar(primary = primary, secondaries = secondaries)
            }
            if (sheetOpen) {
                PanelSheet(
                    height = sheetHeight,
                    onDismiss = { sheetOpen = false },
                    content = panel
                )
            }
        }

        // 动作提交后的中央轻反馈：停留 AppMotion.flash 后自动消失。
        flash?.let { text ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(color = AppColors.Ink, shape = RoundedCornerShape(AppRadius.sheet)) {
                    Text(
                        text,
                        modifier = Modifier.padding(horizontal = AppSpacing.xl, vertical = AppSpacing.md),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }
        }
    }

    LaunchedEffect(flash) {
        if (flash != null) {
            delay(AppMotion.flash.toLong())
            flash = null
        }
    }

    sheetFinding?.let { finding ->
        EvidenceSheet(
            finding = finding,
            paragraphText = article.paragraphs.getOrElse(finding.paragraphIndex) { "" },
            onDismiss = { sheetFinding = null },
            onOpenAll = {
                sheetFinding = null
                onOpenAi()
            },
            onJump = {
                locateParagraph(finding.paragraphIndex)
                sheetFinding = null
            }
        )
    }

    if (showSignConfirm) {
        AlertDialog(
            onDismissRequest = { showSignConfirm = false },
            title = { Text("确认签发") },
            text = {
                Text(
                    "签发即把这一版锁为终稿，并把署名行写进文末。此操作不可撤销，也不会再退回上一环节。\n\n" +
                        "你是这一环的处理人：确认即视为自决为终审。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSignConfirm = false
                    vm.sign(article.id)
                    flash = "已签发"
                }) { Text("自决为终审") }
            },
            dismissButton = { TextButton(onClick = { showSignConfirm = false }) { Text("取消") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除草稿") },
            text = { Text("草稿删除后不能恢复，这一版的正文、批注与 AI 结果会一起消失。只有本人的草稿能删。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteDraft(article.id) { onBack() }
                }) { Text("删除", color = AppColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } }
        )
    }

    historic?.let { (comment, original) ->
        AlertDialog(
            onDismissRequest = { historic = null },
            title = {
                Text(
                    (article.revisionLabel(comment.sourceVersion) ?: "历史版本") +
                        " · 第 " + ((comment.paragraphIndex ?: 0) + 1) + " 段"
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                ) {
                    Text(original)
                    comment.anchorText?.let { Text("批注原句：" + it, color = AppColors.Warn) }
                    Text(comment.text)
                }
            },
            confirmButton = { TextButton(onClick = { historic = null }) { Text("关闭") } }
        )
    }

    if (showRevisionUpload) {
        WordUploadDialog(
            revision = true,
            busy = state.busy,
            error = state.uploadError,
            onDismiss = {
                showRevisionUpload = false
                vm.clearUploadError()
            },
            onUpload = { file, materials ->
                vm.uploadWord(file, materials, article.id) { showRevisionUpload = false }
            }
        )
    }

    if (connected && (showReturnDialog || showCommentDialog)) {
        val selected = paragraph.takeIf { it in article.paragraphs.indices }
        val finding = article.findings.firstOrNull { selected == null || it.paragraphIndex == selected }
        val returning = showReturnDialog
        AnchoredNoteDialog(
            paragraphs = article.paragraphs,
            initialParagraph = selected ?: finding?.paragraphIndex ?: 0,
            initialQuote = finding?.quote,
            returning = returning,
            onDismiss = {
                showReturnDialog = false
                showCommentDialog = false
            },
            onConfirm = { index, quote, note ->
                showReturnDialog = false
                showCommentDialog = false
                if (returning) vm.returnToWriter(article.id, note, index, quote)
                else vm.addComment(article.id, index, quote, note)
            }
        )
    }

    if (showReturnDialog && !connected) {
        NoteInputDialog(
            title = "退回修改",
            label = "退改意见（必填）",
            confirmText = "退回给写稿人",
            onDismiss = { showReturnDialog = false },
            onConfirm = { note ->
                showReturnDialog = false
                vm.returnToWriter(article.id, note)
            }
        )
    }

    if (showCommentDialog && !connected) {
        NoteInputDialog(
            title = "添加批注",
            label = "批注内容",
            confirmText = "添加",
            onDismiss = { showCommentDialog = false },
            onConfirm = { text ->
                showCommentDialog = false
                vm.addComment(article.id, null, null, text)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PanelSheet(
    height: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 弹层就是一块纸面：明确指定白底，别让 M3 的默认 surfaceContainer 带出淡紫。
        containerColor = AppColors.CardBg
    ) {
        content(
            Modifier
                .fillMaxWidth()
                .height(height)
        )
    }
}

/** 栏间唯一的分层手法：一条 1px 竖线。 */
@Composable
private fun VerticalHairline() {
    Box(
        Modifier
            .fillMaxHeight()
            .width(1.dp)
            .background(AppColors.Line)
    )
}

/** 左栏导航。桌面才出现；窄屏走顶栏返回 + 底部上拉弹层，不做底部三 tab。 */
@Composable
private fun DetailRail(
    role: Role?,
    todoCount: Int,
    onOpenWorkbench: () -> Unit,
    onOpenTodo: (() -> Unit)?,
    onOpenLibrary: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(AppColors.CardBg)
            .padding(vertical = AppSpacing.xl)
    ) {
        Text(
            "审稿工作台",
            modifier = Modifier.padding(horizontal = AppSpacing.lg),
            style = AppType.section,
            color = AppColors.Ink
        )
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            metas("当前身份", role?.label ?: "未登录"),
            modifier = Modifier.padding(horizontal = AppSpacing.lg),
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint
        )
        Spacer(Modifier.height(AppSpacing.lg))
        RailItem(label = "工作台", onClick = onOpenWorkbench)
        onOpenTodo?.let { RailItem(label = "待我处理", badge = todoCount.takeIf { n -> n > 0 }, onClick = it) }
        onOpenLibrary?.let { RailItem(label = "词库", onClick = it) }
    }
}

@Composable
private fun RailItem(label: String, badge: Int? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = AppColors.Ink)
        Spacer(Modifier.weight(1f))
        badge?.let {
            Text(it.toString(), style = MaterialTheme.typography.labelMedium, color = AppColors.Primary)
        }
    }
}

/** 动作行：最多两个描边次按钮 + 唯一一个实心主按钮。 */
@Composable
private fun ActionRow(primary: Pair<String, () -> Unit>?, secondaries: List<Pair<String, () -> Unit>>) {
    if (primary == null && secondaries.isEmpty()) {
        Text(
            "这份稿子现在没有待办：等它流转到你手上，这里就会出现对应动作。",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.InkSoft
        )
        return
    }
    // 底部动作照 Figma P3 / P5：两个通栏胶囊 —— 描边 = 次动作，实心主色 = 主行动。
    val pill = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        secondaries.take(2).forEach { item ->
            OutlinedButton(
                onClick = item.second,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = pill,
                border = BorderStroke(1.dp, AppColors.LineStrong)
            ) { Text(item.first) }
        }
        primary?.let { item ->
            Button(
                onClick = item.second,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Primary,
                    contentColor = Color.White
                )
            ) { Text(item.first) }
        }
    }
}

/**
 * 稿件页上的「AI 检查」入口卡（v3）。
 *
 * 它是这一页唯一一处"AI 存在感"：小审的脸 + 一句现在的状态 + 右箭头。
 * 摆在报头下面而不是底栏，是因为底栏只放"这篇稿现在该谁动手"的状态动作 ——
 * AI 检查任何人都能做、任何状态都能做，所以它属于报头，不属于状态动作。
 */
@Composable
private fun AiCheckEntry(
    connected: Boolean,
    round: Int,
    openCount: Int,
    everChecked: Boolean,
    onOpen: () -> Unit
) {
    // 副文案一律先说"点开能看见什么"：没连后端不是一堵墙，只是这次不重跑，旧结论照样能看。
    val subtitle = when {
        !connected && !everChecked -> "未连后端 · 连上后小审能跑一遍规则"
        !connected -> "未连后端 · 上次查出 $openCount 处待核，点开看结论"
        !everChecked -> "还没查过 · 点一下让小审跑一遍规则"
        openCount == 0 -> "第 $round 轮 · 这一版没有待核实的问题"
        else -> "第 $round 轮 · 发现 $openCount 处可改进"
    }
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.AiBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReviewerOrb(size = 40.dp)
            Spacer(Modifier.width(AppSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text("AI 检查", style = AppType.rowTitle, color = AppColors.Ink)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = AppType.meta, color = AppColors.InkSoft)
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = AppColors.Ai,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** 窄屏底部操作条。它浮在正文之上，所以允许有底面（全站唯一两个例外之一）。 */
@Composable
private fun BottomActionBar(primary: Pair<String, () -> Unit>?, secondaries: List<Pair<String, () -> Unit>>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Hairline()
        Surface(color = AppColors.CardBg) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md)
            ) {
                ActionRow(primary = primary, secondaries = secondaries)
            }
        }
    }
}

/** 正文字号四档（D-07）：15 / 17 / 19 / 21，只作用正文，选完记住。 */
@Composable
private fun FontSizeRow(fontIndex: Int, onFontIndex: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("正文字号", style = MaterialTheme.typography.labelMedium, color = AppColors.InkFaint)
        Spacer(Modifier.width(AppSpacing.md))
        AppType.documentSizes.forEachIndexed { index, size ->
            val active = index == fontIndex
            Text(
                size.value.toInt().toString(),
                modifier = Modifier
                    .clickable { onFontIndex(index) }
                    .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                style = MaterialTheme.typography.labelMedium,
                color = if (active) AppColors.Primary else AppColors.InkSoft,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            )
        }
        Spacer(Modifier.weight(1f))
        Text("只改正文", style = MaterialTheme.typography.labelSmall, color = AppColors.InkFaint)
    }
}

/** 标注说明的一行：状态词自带下划线，颜色取正文标注的同一处口径。 */
@Composable
private fun LegendLine(label: String, color: Color, meaning: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 图例跟着正文的马克笔走：浅底色块 + 深字，而不是下划线。
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(color.copy(alpha = 0.16f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.Ink)
        }
        Spacer(Modifier.width(AppSpacing.md))
        Text(meaning, style = MaterialTheme.typography.labelSmall, color = AppColors.InkSoft)
    }
}

/**
 * 右栏 / 底部弹层共用的三页签。
 * 桌面是 360dp 固定栏，窄屏是上拉弹层里的同构内容，所以两处只写一次。
 */
@Composable
private fun PanelColumn(
    vm: WorkbenchViewModel,
    article: Article,
    report: CheckReport?,
    role: Role?,
    connected: Boolean,
    busy: Boolean,
    panelTab: Int,
    onPanelTab: (Int) -> Unit,
    canComment: Boolean,
    onJumpParagraph: (Int) -> Unit,
    onOpenAi: () -> Unit,
    checkError: String?,
    onAddCommentAt: (Int?) -> Unit,
    onJumpComment: (ReviewComment) -> Unit,
    onFlash: (String) -> Unit,
    onCopySuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(AppColors.CardBg)
    ) {
        SegmentedRow(
            options = PANEL_TABS,
            selected = panelTab,
            onSelect = onPanelTab,
            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.md)
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.xs,
                bottom = AppSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.lg)
        ) {
            when (panelTab) {
                0 -> {
                    item {
                        // 一个入口看完全过程：链上有谁 + 每一步发生了什么（文档要求合并，底层数据不动）。
                        SectionCard(title = "审核流转") {
                            Column {
                                ChainBand(members = article.chain, fallbackText = "还没有审核链数据。")
                                Spacer(Modifier.height(AppSpacing.sm))
                                Text(
                                    chainProgressText(article.status, article.chain),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.InkFaint
                                )
                                Spacer(Modifier.height(AppSpacing.lg))
                                Text(
                                    "流转记录",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AppColors.InkSoft,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(AppSpacing.xs))
                                article.timeline.forEachIndexed { index, entry ->
                                    LedgerRow(entry = entry, isLast = index == article.timeline.lastIndex)
                                }
                                if (article.timeline.isEmpty()) EmptyHint("还没有流转记录。")
                            }
                        }
                    }
                    item {
                        SectionCard(title = "版本记录") {
                            Column {
                                article.versions.sortedByDescending { it.no }.forEach { version ->
                                    VersionRow(
                                        version = version,
                                        isCurrent = version.no == article.currentVersion?.no
                                    )
                                }
                                if (article.versions.isEmpty()) EmptyHint("还没有版本记录。")
                            }
                        }
                    }
                }

                1 -> {
                    if (article.status == ArticleStatus.RETURNED || !article.returnNote.isNullOrBlank()) {
                        item {
                            SectionCard(title = "退回说明") {
                                Column {
                                    Tag(
                                        "退回环节 · " + (article.returnedAt?.label ?: "—"),
                                        AppColors.Line,
                                        AppColors.Danger
                                    )
                                    Spacer(Modifier.height(AppSpacing.sm))
                                    Text(
                                        article.returnNote ?: "（本次退回未附文字说明）",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AppColors.Danger
                                    )
                                    Spacer(Modifier.height(AppSpacing.xs))
                                    Text(
                                        "重提后直接回该环节，前面已通过的环节不重审。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AppColors.InkSoft
                                    )
                                }
                            }
                        }
                    }
                    if (canComment) {
                        item {
                            TextButton(onClick = { onAddCommentAt(null) }, contentPadding = PaddingValues(0.dp)) {
                                Text("＋ 添加批注", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    val comments = article.comments.sortedWith(
                        compareBy({ it.status != CommentStatus.OPEN }, { -it.createdAt })
                    )
                    if (comments.isEmpty()) {
                        item { EmptyHint("还没有人工批注。") }
                    } else {
                        items(comments, key = { it.id }) { comment ->
                            CommentCard(
                                comment = comment,
                                canToggle = !connected && role != null,
                                onToggle = {
                                    vm.setCommentStatus(
                                        article.id,
                                        comment.id,
                                        if (comment.status == CommentStatus.OPEN) CommentStatus.DONE
                                        else CommentStatus.OPEN
                                    )
                                },
                                jumpLabel = if (comment.paragraphIndex != null) "定位原文" else null,
                                onJump = if (comment.paragraphIndex != null) {
                                    { onJumpComment(comment) }
                                } else null
                            )
                        }
                    }
                }

                else -> {
                    val findings = article.findings
                    item {
                        SectionCard(title = "本轮 AI 检查") {
                            Column {
                                Text(
                                    metas(
                                        "第 " + (article.checkRound ?: 1) + " 轮核验",
                                        "待核实 " + (report?.confirmRequired ?: 0) + " 条"
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AppColors.Ink
                                )
                                Spacer(Modifier.height(AppSpacing.xs))
                                Text(
                                    "重新核验只把新问题追加到列表末尾，旧问题的状态与内容一字不改。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.InkSoft
                                )
                                // "重新核验"能不能点，由稿件状态决定，不由身份决定 —— 谁都能点。
                                // 但已签发 / 离线这两种情况后端一定会拒（409 / 无连接），
                                // 所以这里直接把按钮变成禁用态，并写清为什么点不动，不让人白点一次。
                                val signedLocked = article.status == ArticleStatus.SIGNED
                                val blockReason = when {
                                    !connected -> "离线中：连上后端才能重新核验，这里先看上次的结果。"
                                    signedLocked -> "已签发版本已锁定：核验只对新版本开放，这里看得到既有结果。"
                                    else -> null
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            vm.check(article.id)
                                            onFlash("已提交核验，结果出来后自动刷新")
                                        },
                                        enabled = !busy && blockReason == null
                                    ) { Text("重新核验") }
                                    TextButton(onClick = onOpenAi) { Text("查看完整 AI 报告") }
                                }
                                if (blockReason != null) {
                                    Text(
                                        blockReason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AppColors.InkFaint
                                    )
                                }
                                if (checkError != null) {
                                    Spacer(Modifier.height(AppSpacing.xxs))
                                    Text(
                                        "上次核验没成功：" + checkError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AppColors.Danger
                                    )
                                }
                            }
                        }
                    }
                    if (findings.isEmpty()) {
                        item { EmptyHint("这一版还没有 AI 检查结果。") }
                    } else {
                        items(findings, key = { it.id }) { finding ->
                            FindingCard(
                                finding = finding,
                                showActions = role != null,
                                onApply = {
                                    vm.recordAdoption(
                                        id = article.id,
                                        findingId = finding.id,
                                        mode = "ADOPT",
                                        paragraph = finding.paragraphIndex,
                                        quote = finding.quote,
                                        suggestion = finding.suggestions.firstOrNull()
                                    )
                                    onFlash("已采用，正文已改写")
                                },
                                onToggleIgnore = {
                                    vm.setFindingIgnored(article.id, finding.id, !finding.ignored)
                                },
                                onComment = { onAddCommentAt(finding.paragraphIndex) },
                                onJump = { onJumpParagraph(finding.paragraphIndex) },
                                adopted = article.isAdopted(finding.id),
                                onCopy = {
                                    val suggestion = finding.suggestions.joinToString("；")
                                        .ifBlank { finding.title }
                                    onCopySuggestion(suggestion)
                                    vm.recordAdoption(
                                        id = article.id,
                                        findingId = finding.id,
                                        mode = "COPY",
                                        paragraph = finding.paragraphIndex,
                                        quote = finding.quote,
                                        suggestion = finding.suggestions.firstOrNull()
                                    )
                                },
                                onUndo = {
                                    vm.recordAdoption(
                                        id = article.id,
                                        findingId = finding.id,
                                        mode = "UNDO",
                                        paragraph = finding.paragraphIndex,
                                        quote = finding.quote,
                                        suggestion = finding.suggestions.firstOrNull()
                                    )
                                    onFlash("已撤销采用")
                                }
                            )
                        }
                    }
                    val agreements = report?.agreements.orEmpty()
                    if (agreements.isNotEmpty()) {
                        item {
                            SectionCard(title = "已核对一致") {
                                Column { agreements.forEach { AgreementRow(it) } }
                            }
                        }
                    }
                }
            }
        }
    }
}
