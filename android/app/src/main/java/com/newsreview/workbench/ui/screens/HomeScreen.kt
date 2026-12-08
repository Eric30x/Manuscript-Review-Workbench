package com.newsreview.workbench.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.*
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import java.time.LocalDate

/**
 * 工作台首页（Linear / Notion 专业质感）：
 * 1. 顶栏：问候与日期 + 一键角色切换胶囊（写稿人/编辑/指导老师/负责人）+ 动态收件箱铃铛
 * 2. 强突出「新建稿件」创作主舞台：一进应用零摩擦直达「在线起草」「导入 Word」「模板速建」
 * 3. 三张精准数字概览卡（待我处理 / AI 风险项 / 已签发）
 * 4. 小审 AI 副驾驶状态雷达卡：一眼看到最需要小审把关的稿件，一键直达核验主战场
 * 5. 当前角色精准待办清单 + 近期动态稿件
 */
@Composable
fun HomeScreen(
    vm: WorkbenchViewModel,
    onOpenArticle: (String) -> Unit,
    onOpenEdit: (String) -> Unit,
    onOpenTodo: (scope: Int, status: Int) -> Unit,
    onOpenAi: (String) -> Unit,
    onOpenInbox: () -> Unit,
    onOpenProfile: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val role = state.role ?: Role.WRITER
    val isWriter = role == Role.WRITER

    var showRoleSheet by remember { mutableStateOf(false) }
    var showCreateSheet by remember { mutableStateOf(false) }

    val pickDocx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importDocx(uri) { id -> if (id != null) onOpenArticle(id) }
        }
    }

    val todoList = state.pendingForMe
    val signedCount = state.articles.count { it.status == ArticleStatus.SIGNED }
    val aiRiskArticles = state.articles.filter {
        it.status != ArticleStatus.SIGNED && (!it.hasChecked || it.openFindingCount > 0)
    }
    val totalOpenIssues = state.articles
        .filter { it.status != ArticleStatus.SIGNED }
        .sumOf { it.openFindingCount }
    val aiSpotlight = todoList.firstOrNull { !it.hasChecked || it.openFindingCount > 0 }
        ?: aiRiskArticles.firstOrNull()
        ?: state.articles.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg),
        contentPadding = PaddingValues(
            start = AppSpacing.lg,
            end = AppSpacing.lg,
            top = 0.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
    ) {
        // 1. 顶栏 + 一键角色切换胶囊 + 收件箱铃铛
        item {
            HomeHeader(
                userName = state.userName,
                userTitle = state.userTitle,
                inboxCount = state.inbox.size,
                connected = state.connected,
                onSwitchRole = { showRoleSheet = true },
                onBell = onOpenInbox
            )
        }

        // 2. 强突出「新建稿件」主舞台（写稿人最醒目；审稿人同样可快速起草或直奔待审）
        item {
            CreateManuscriptHeroCard(
                isWriter = isWriter,
                pendingCount = todoList.size,
                onNewDraft = {
                    if (isWriter) {
                        val id = vm.createBlankArticle()
                        onOpenEdit(id)
                    } else {
                        vm.switchRole(Role.WRITER) {
                            val id = vm.createBlankArticle()
                            onOpenEdit(id)
                        }
                    }
                },
                onImportWord = {
                    if (isWriter) {
                        pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                    } else {
                        vm.switchRole(Role.WRITER) {
                            pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                        }
                    }
                },
                onOpenMoreCreate = { showCreateSheet = true },
                onJumpPending = {
                    val first = todoList.firstOrNull()
                    if (first != null) onOpenArticle(first.id)
                    else onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL)
                }
            )
        }

        // 3. 三张指标卡
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                MetricCard(
                    icon = Icons.Outlined.Schedule,
                    iconTint = AppColors.Primary,
                    iconBg = AppColors.PrimaryContainer,
                    value = todoList.size,
                    label = if (isWriter) "待我修改/送审" else "轮到我审稿",
                    valueColor = if (todoList.isNotEmpty()) AppColors.Primary else AppColors.Ink,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL) }
                )
                MetricCard(
                    icon = Icons.Outlined.AutoAwesome,
                    iconTint = AppColors.Ai,
                    iconBg = AppColors.AiBg,
                    value = totalOpenIssues,
                    label = "AI 待核项",
                    valueColor = if (totalOpenIssues > 0) AppColors.Ai else AppColors.Ink,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (aiSpotlight != null) onOpenArticle(aiSpotlight.id)
                        else onOpenTodo(TODO_SCOPE_ALL, TODO_STATUS_ALL)
                    }
                )
                MetricCard(
                    icon = Icons.Outlined.VerifiedUser,
                    iconTint = AppColors.Success,
                    iconBg = AppColors.SuccessBg,
                    value = signedCount,
                    label = "已终审签发",
                    valueColor = AppColors.Ink,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTodo(TODO_SCOPE_ALL, TODO_STATUS_SIGNED) }
                )
            }
        }

        // 4. 小审 AI 审稿副驾驶雷达卡（把小审做成首页最有生命力的交互入口）
        if (aiSpotlight != null) {
            item {
                XiaoShenHomeRadarCard(
                    article = aiSpotlight,
                    onClick = { onOpenArticle(aiSpotlight.id) }
                )
            }
        }

        // 5. 待我处理区块
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isWriter) "待我推进的稿件" else "轮到我把关的稿件",
                    style = AppType.h2,
                    color = AppColors.Ink,
                    modifier = Modifier.weight(1f)
                )
                if (todoList.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("全部 ${todoList.size} 篇", style = AppType.meta, color = AppColors.Primary)
                        Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = AppColors.Primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (todoList.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = AppColors.CardBg,
                    border = BorderStroke(1.dp, AppColors.Line)
                ) {
                    Row(
                        modifier = Modifier.padding(AppSpacing.lg),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        XiaoShenMascot(mood = MascotMood.SUCCESS, size = 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text("当前身份待办已清零", style = AppType.rowTitle, color = AppColors.Ink)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (isWriter) "所有稿件都在流转或已签发，点上方「新建稿件」开始下一篇。"
                                else "暂时没有转交给你的稿件，可点顶部角色胶囊切换视角查看其他环节。",
                                style = AppType.meta,
                                color = AppColors.InkSoft
                            )
                        }
                    }
                }
            }
        } else {
            items(todoList.take(4), key = { it.id }) { article ->
                ArticleRow(
                    article = article,
                    currentRole = role,
                    onClick = { onOpenArticle(article.id) }
                )
            }
        }

        // 6. 近期流转与已签发速览
        val others = state.articles.filter { it.id !in todoList.map { t -> t.id }.toSet() }
            .sortedByDescending { it.updatedAt }
            .take(3)
        if (others.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("全部稿件动态", style = AppType.section, color = AppColors.InkSoft, modifier = Modifier.weight(1f))
                    Text(
                        text = "查看全部",
                        style = AppType.meta,
                        color = AppColors.InkFaint,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenTodo(TODO_SCOPE_ALL, TODO_STATUS_ALL) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
            items(others, key = { "recent-${it.id}" }) { article ->
                ArticleRow(
                    article = article,
                    currentRole = role,
                    onClick = { onOpenArticle(article.id) }
                )
            }
        }
    }

    if (showRoleSheet) {
        RoleSwitcherSheet(
            currentRole = role,
            accounts = state.accounts,
            articles = state.articles,
            connected = state.connected,
            onPick = { picked ->
                showRoleSheet = false
                vm.switchRole(picked)
            },
            onDismiss = { showRoleSheet = false }
        )
    }

    if (showCreateSheet) {
        NewManuscriptSheet(
            connected = state.connected,
            onCreateBlank = {
                showCreateSheet = false
                val startCreate = {
                    val id = vm.createBlankArticle()
                    onOpenEdit(id)
                }
                if (isWriter) startCreate() else vm.switchRole(Role.WRITER) { startCreate() }
            },
            onImportDocx = {
                showCreateSheet = false
                if (isWriter) {
                    pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                } else {
                    vm.switchRole(Role.WRITER) {
                        pickDocx.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"))
                    }
                }
            },
            onImportSample = {
                showCreateSheet = false
                val doImport = {
                    vm.importSampleDocx { id -> if (id != null) onOpenArticle(id) }
                }
                if (isWriter) doImport() else vm.switchRole(Role.WRITER) { doImport() }
            },
            onPickTemplate = { tpl ->
                showCreateSheet = false
                val doCreate = {
                    vm.createFromTemplate(tpl) { id -> onOpenEdit(id) }
                }
                if (isWriter) doCreate() else vm.switchRole(Role.WRITER) { doCreate() }
            },
            onDismiss = { showCreateSheet = false }
        )
    }
}

@Composable
private fun HomeHeader(
    userName: String,
    userTitle: String,
    inboxCount: Int,
    connected: Boolean,
    onSwitchRole: () -> Unit,
    onBell: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = AppSpacing.md, bottom = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = todayLabel() + if (connected) " · 联机同步" else " · 本地演示",
                style = AppType.cardLabel,
                color = AppColors.InkFaint
            )
            Spacer(Modifier.height(2.dp))
            Text("工作台", style = AppType.page, color = AppColors.Ink)
        }

        // 一键角色切换胶囊
        Surface(
            onClick = onSwitchRole,
            shape = RoundedCornerShape(20.dp),
            color = AppColors.CardBg,
            border = BorderStroke(1.dp, AppColors.Line)
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(AppColors.PrimaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = userName.take(1).ifBlank { "审" },
                        style = AppType.pill,
                        color = AppColors.Primary
                    )
                }
                Column {
                    Text(userName.ifBlank { "写稿人" }, style = AppType.pill, color = AppColors.Ink)
                    Text(userTitle, style = AppType.navLabel, color = AppColors.InkFaint)
                }
                Icon(
                    Icons.Outlined.UnfoldMore,
                    contentDescription = "切换角色",
                    tint = AppColors.InkFaint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // 消息收件箱铃铛
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(AppColors.CardBg)
                .clickable(onClick = onBell),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.Notifications,
                contentDescription = "消息动态",
                tint = AppColors.Ink,
                modifier = Modifier.size(20.dp)
            )
            if (inboxCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AppColors.Danger)
                )
            }
        }
    }
}

/**
 * 强突出「新建稿件」主舞台卡片：
 * 写稿人打开第一眼零摩擦就能直接起草、导入 Word 或选用采编模板；
 * 审稿人同样有醒目的快速审稿入口 + 随时新建稿件通道。
 */
@Composable
private fun CreateManuscriptHeroCard(
    isWriter: Boolean,
    pendingCount: Int,
    onNewDraft: () -> Unit,
    onImportWord: () -> Unit,
    onOpenMoreCreate: () -> Unit,
    onJumpPending: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.CardBg,
        border = BorderStroke(1.2.dp, AppColors.Primary.copy(alpha = 0.22f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isWriter) "开始新稿创作" else "审稿工作台就绪",
                        style = AppType.h2,
                        color = AppColors.Ink
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (isWriter) "在线稿纸防丢暂存 · 导入 Word · 小审实时把关"
                        else if (pendingCount > 0) "当前有 $pendingCount 篇稿件等你把关，支持直改正文、转交或签发"
                        else "当前暂无待审积压，可随时新建稿件或查阅稿件库",
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                if (isWriter || pendingCount == 0) {
                    Button(
                        onClick = onNewDraft,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.Primary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("新建稿件", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onImportWord,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        border = BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.35f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Primary)
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("导入 Word", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Button(
                        onClick = onJumpPending,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.Primary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Outlined.RateReview, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("立即审稿 ($pendingCount)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onOpenMoreCreate,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(AppRadius.btn),
                        border = BorderStroke(1.dp, AppColors.Line),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Ink)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建稿件", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (isWriter || pendingCount == 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("模板速建：", style = AppType.ledger, color = AppColors.InkFaint)
                    listOf("新闻通稿", "通知公文", "人物专访").forEach { label ->
                        Surface(
                            onClick = onOpenMoreCreate,
                            shape = RoundedCornerShape(8.dp),
                            color = AppColors.SurfaceSunken
                        ) {
                            Text(
                                text = label,
                                style = AppType.pill,
                                color = AppColors.InkSoft,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    value: Int,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(value.toString(), style = AppType.statNumber, color = valueColor)
            Spacer(Modifier.height(2.dp))
            Text(label, style = AppType.ledger, color = AppColors.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 首页小审雷达卡：展示小审情绪 + 最需要 AI 审稿把关的那篇稿件，一键直达 AI 审稿主战场。 */
@Composable
private fun XiaoShenHomeRadarCard(
    article: Article,
    onClick: () -> Unit
) {
    val open = article.openFindingCount
    val high = article.highFindingCount
    val mood = when {
        article.status == ArticleStatus.SIGNED -> MascotMood.SUCCESS
        !article.hasChecked -> MascotMood.IDLE
        open == 0 -> MascotMood.SUCCESS
        else -> MascotMood.ALERT
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.AiBg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, AppColors.Ai.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            XiaoShenMascot(mood = mood, size = 50.dp)
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("小审 AI 审稿副驾驶", style = AppType.rowTitle, color = AppColors.AiDeep)
                    if (high > 0) Tag("高风险 $high", AppColors.DangerBg, AppColors.Danger)
                    else if (open > 0) Tag("待核 $open", AppColors.WarnBg, AppColors.Warn)
                    else if (!article.hasChecked) Tag("待首检", AppColors.CardBg, AppColors.Ai)
                    else Tag("稳健", AppColors.SuccessBg, AppColors.Success)
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        !article.hasChecked -> "《${article.title}》尚未做 AI 把关，点我开始扫描"
                        open > 0 -> "《${article.title}》有 $open 处建议待核实，点我逐条处理"
                        else -> "《${article.title}》核验清零，可放心进入下一步流转"
                    },
                    style = AppType.meta,
                    color = AppColors.InkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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

private fun todayLabel(): String {
    val today = LocalDate.now()
    val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val wd = weekdays[(today.dayOfWeek.value - 1).coerceIn(0, 6)]
    return "${today.monthValue}月${today.dayOfMonth}日 · $wd"
}
