package com.newsreview.workbench.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.AddTeamMemberSheet
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.XiaoMoMascot
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 墨核 · 工作台首页（严格对齐极简参考排版，一屏呈现、呼吸感充足）：
 * 1. 极简顶栏：「工作台」标题 + 右侧动态消息铃铛
 * 2. 并排快捷按钮：亮蓝主按钮「导入 Word」 + 浅灰次按钮「新建稿件」
 * 3. 合体双列指标白卡：「待修改 / 送审」与「AI 待核项」（点击直达稿件 Tab 对应视图）
 * 4. 通栏「添加团队成员」按钮（唤起共用添加弹窗）
 * 5. 「小墨 AI · 审稿副驾驶」淡紫焦点卡（左侧状态与风险角标 + 右侧灵动大号小墨）
 * 6. 「待处理稿件」精简首条预览卡 + 「全部 N 篇 ›」入口
 */
@Composable
fun HomeScreen(
    vm: WorkbenchViewModel,
    onOpenArticle: (String) -> Unit,
    onOpenEdit: (String) -> Unit,
    onOpenTodo: (scope: Int, status: Int, sortByRisk: Boolean) -> Unit,
    onOpenInbox: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val role = state.role ?: Role.WRITER
    val isWriter = role == Role.WRITER && state.activeMember == null

    var showAddMemberSheet by remember { mutableStateOf(false) }

    val pickDocx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importDocx(uri) { id -> if (id != null) onOpenArticle(id) }
        }
    }

    val launchImportWord = {
        val mimeTypes = arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*")
        if (isWriter) {
            pickDocx.launch(mimeTypes)
        } else {
            vm.switchRole(Role.WRITER) { pickDocx.launch(mimeTypes) }
        }
    }

    val launchNewDraft = {
        if (isWriter) {
            val id = vm.createBlankArticle()
            onOpenEdit(id)
        } else {
            vm.switchRole(Role.WRITER) {
                val id = vm.createBlankArticle()
                onOpenEdit(id)
            }
        }
    }

    val todoList = state.pendingForMe
    // 首页指标口径按当前角色对齐：写稿人统计本人未签发稿件，审稿人统计轮到自己把关的待审稿件
    val roleScopeArticles = if (isWriter) {
        state.articles.filter { it.status != ArticleStatus.SIGNED }
    } else {
        todoList
    }
    val aiRiskArticles = roleScopeArticles.filter {
        !it.hasChecked || it.isCheckStale || it.openFindingCount > 0
    }
    val totalOpenIssues = roleScopeArticles.sumOf { it.openFindingCount }
    val aiSpotlight = todoList.firstOrNull { !it.hasChecked || it.isCheckStale || it.openFindingCount > 0 }
        ?: aiRiskArticles.firstOrNull()
        ?: todoList.firstOrNull()
        ?: if (isWriter) state.articles.firstOrNull() else state.mineOrParticipated.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.BentoPageBg)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(
                start = AppSpacing.xl,
                end = AppSpacing.xl,
                top = AppSpacing.md,
                bottom = AppSpacing.xl
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. 极简顶栏：「工作台」 + 通知铃铛
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "工作台",
                style = AppType.title,
                color = AppColors.Ink,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenInbox),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Notifications,
                    contentDescription = "消息动态",
                    tint = AppColors.Ink,
                    modifier = Modifier.size(24.dp)
                )
                if (state.inbox.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 7.dp, end = 7.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(AppColors.Danger)
                    )
                }
            }
        }

        // 2. 并排快捷按钮：亮蓝「导入 Word」 + 浅灰「新建稿件」
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            val btnShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = btnShape,
                        ambientColor = AppColors.Primary.copy(alpha = 0.22f),
                        spotColor = AppColors.Primary.copy(alpha = 0.28f)
                    )
                    .clip(btnShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(AppColors.PrimaryBright, AppColors.Primary)
                        )
                    )
                    .clickable(onClick = launchImportWord),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.UploadFile,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "导入 Word",
                        style = AppType.ctaTitle,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            Surface(
                onClick = launchNewDraft,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
                shape = btnShape,
                color = AppColors.SurfaceSunken
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = AppColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "新建稿件",
                        style = AppType.ctaTitle,
                        color = AppColors.Ink,
                        maxLines = 1
                    )
                }
            }
        }

        // 3. 合体双列数据白卡：「待修改 / 送审」与「AI 待核项」
        val metricShape = RoundedCornerShape(AppRadius.bentoCard)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 10.dp,
                    shape = metricShape,
                    ambientColor = AppColors.BentoShadowAmbient,
                    spotColor = AppColors.BentoShadowSpot
                ),
            shape = metricShape,
            color = AppColors.CardBg
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL, false) }
                        .padding(horizontal = 22.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = todoList.size.toString(),
                        style = AppType.bentoStat,
                        color = AppColors.Primary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isWriter) "待修改 / 送审" else "轮到我审稿",
                        style = AppType.meta,
                        color = AppColors.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(44.dp)
                        .background(AppColors.Line.copy(alpha = 0.7f))
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenTodo(if (isWriter) TODO_SCOPE_ALL else TODO_SCOPE_TODO, TODO_STATUS_ALL, true) }
                        .padding(horizontal = 22.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = totalOpenIssues.toString(),
                        style = AppType.bentoStat,
                        color = AppColors.Ai,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "AI 待核项",
                        style = AppType.meta,
                        color = AppColors.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4. 通栏「添加团队成员」按钮
        Surface(
            onClick = { showAddMemberSheet = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(16.dp),
            color = AppColors.SurfaceSunken
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.PersonAddAlt,
                    contentDescription = null,
                    tint = AppColors.Ink,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "添加团队成员",
                    style = AppType.rowTitle,
                    color = AppColors.Ink,
                    maxLines = 1
                )
            }
        }

        // 5. 「小墨 AI · 审稿副驾驶」焦点卡
        XiaoMoHeroCard(
            article = aiSpotlight,
            onClick = {
                if (aiSpotlight != null) onOpenArticle(aiSpotlight.id)
                else launchImportWord()
            }
        )

        // 6. 「待处理稿件」精简区块（对齐参考图：单卡速览 + 全部 N 篇入口）
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "待处理稿件",
                    style = AppType.h2,
                    color = AppColors.Ink,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL, false) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全部 ${todoList.size} 篇",
                        style = AppType.meta,
                        color = AppColors.Primary,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.Primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            val topTodo = todoList.firstOrNull()
            val previewShape = RoundedCornerShape(AppRadius.card)
            Surface(
                onClick = {
                    if (topTodo != null) onOpenArticle(topTodo.id)
                    else launchNewDraft()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 8.dp,
                        shape = previewShape,
                        ambientColor = AppColors.BentoShadowAmbient,
                        spotColor = AppColors.BentoShadowSpot
                    ),
                shape = previewShape,
                color = AppColors.CardBg
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = topTodo?.title ?: "当前待办已清零",
                            style = AppType.section,
                            color = AppColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (topTodo != null) pendingSubtitle(topTodo) else "点击上方导入 Word 或新建稿件开始创作",
                            style = AppType.meta,
                            color = AppColors.InkFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.InkFaint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (showAddMemberSheet) {
        AddTeamMemberSheet(
            vm = vm,
            onDismiss = { showAddMemberSheet = false }
        )
    }
}

/** 首页「小墨 AI · 审稿副驾驶」焦点卡（左侧状态+风险胶囊，右侧 114dp 灵动小墨）。 */
@Composable
private fun XiaoMoHeroCard(
    article: Article?,
    onClick: () -> Unit
) {
    val open = article?.openFindingCount ?: 0
    val high = article?.highFindingCount ?: 0
    val mood = when {
        article == null -> MascotMood.IDLE
        article.status == ArticleStatus.SIGNED -> MascotMood.SUCCESS
        !article.hasChecked -> MascotMood.IDLE
        open == 0 -> MascotMood.SUCCESS
        else -> MascotMood.ALERT
    }

    val shape = RoundedCornerShape(AppRadius.bentoHero)
    val heroBrush = Brush.linearGradient(
        colors = listOf(AppColors.BentoHeroStart, AppColors.AiBg)
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = shape,
                ambientColor = AppColors.Ai.copy(alpha = 0.12f),
                spotColor = AppColors.Ai.copy(alpha = 0.16f)
            ),
        shape = shape,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush)
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "小墨 AI",
                    style = AppType.page,
                    color = AppColors.Ink
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "审稿副驾驶",
                    style = AppType.section.copy(fontWeight = FontWeight.Normal),
                    color = AppColors.InkSoft
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = when {
                        article == null -> "随时待命把关"
                        !article.hasChecked -> "尚未做 AI 把关"
                        open > 0 -> "$open 处建议待核实"
                        else -> "核验已清零"
                    },
                    style = AppType.rowTitle,
                    color = AppColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                when {
                    article == null -> Tag("点我导入", AppColors.CardBg, AppColors.Ai)
                    high > 0 -> Tag("高风险 $high", AppColors.DangerBg, AppColors.Danger)
                    open > 0 -> Tag("待核 $open", AppColors.WarnBg, AppColors.Warn)
                    !article.hasChecked -> Tag("待首检", AppColors.CardBg, AppColors.Ai)
                    else -> Tag("全文稳健", AppColors.SuccessBg, AppColors.Success)
                }
            }

            Spacer(Modifier.width(12.dp))
            XiaoMoMascot(mood = mood, size = 114.dp)
        }
    }
}

private fun pendingSubtitle(article: Article): String {
    val openComments = article.comments.count { it.status == com.newsreview.workbench.domain.model.CommentStatus.OPEN }
    val detail = when {
        openComments > 0 -> "$openComments 条意见"
        article.openFindingCount > 0 -> "${article.openFindingCount} 处 AI 待核"
        !article.handlerName.isNullOrBlank() -> "当前处理：${article.handlerName}"
        else -> "${article.displayWordCount} 字"
    }
    return "${article.status.label}  ·  $detail"
}
