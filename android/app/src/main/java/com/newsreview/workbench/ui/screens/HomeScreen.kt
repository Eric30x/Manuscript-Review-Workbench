package com.newsreview.workbench.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.flow.ReviewFlow
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.components.ArticleRow
import com.newsreview.workbench.ui.components.ReviewerOrb
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import java.time.LocalDate

/**
 * 工作台（Figma P1「工作台 390×844」的实现）。
 *
 * 结构照设计稿从上到下：日期 + 工作台 → 三张计数卡 → 快捷动作 → 接着处理（进度条 + 唯一主按钮）
 * → 小审 → 待我处理（右侧状态胶囊）→ 我发起的 → 工具。
 * 所有身份共用这一套版式，只有数据不同：写稿人看到的是"被退回要改"的稿子，
 * 审稿人看到的是"轮到我这一级"的稿子；两者的判断都由 [WorkbenchState] 给出。
 */
@Composable
fun HomeScreen(
    vm: WorkbenchViewModel,
    onOpenArticle: (String) -> Unit,
    onOpenTodo: (scope: Int, status: Int) -> Unit,
    onOpenAi: (String) -> Unit = onOpenArticle,
    onOpenFlow: (String) -> Unit = onOpenArticle,
    onOpenProfile: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    // v3 起没有"身份"这回事，只有"这篇稿现在在谁手上"。所以「待我处理」= 所有需要有人动手的：
    // 审核中（轮到某一级复核）+ 已退回（要写稿人改）。合起来正好是 P1 里那张清单。
    val todoList = state.articles
        .filter { it.status == ArticleStatus.IN_REVIEW || it.status == ArticleStatus.RETURNED }
        .sortedByDescending { it.updatedAt }
    // 「我发起的」= 自己名下、当前不在别人手上的（草稿与已签发）。
    val mineCount = state.articles.count {
        it.status == ArticleStatus.DRAFT || it.status == ArticleStatus.SIGNED
    }
    val signedCount = state.articles.count { it.status == ArticleStatus.SIGNED }
    val focus = todoList.firstOrNull() ?: state.articles.firstOrNull()
    // 小审这张卡在 P1 里是**常驻**的：只要手上有一篇稿，它就出现。
    // 之前写成"有 findings 才画"，结果没查过的稿子让整张卡凭空消失 —— 看着像把这版 AI 去掉了。
    val todoJump: () -> Unit = { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL) }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg),
        contentPadding = PaddingValues(
            start = AppSpacing.lg,
            end = AppSpacing.lg,
            top = 0.dp,
            bottom = AppSpacing.xxl
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
    ) {
        item {
            HomeHeader(
                pending = todoList.size,
                userName = state.userName,
                onBell = { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL) },
                onAvatar = onOpenProfile
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // 三张卡各跳各的：待我处理 / 我发起的 / 已完成 —— 点哪张就落在哪一档，不再一律进"待我处理"。
                StatCard(
                    icon = Icons.Outlined.Schedule,
                    iconTint = AppColors.Primary,
                    iconBg = AppColors.PrimaryContainer,
                    value = todoList.size,
                    label = "待我处理",
                    valueColor = AppColors.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTodo(TODO_SCOPE_TODO, TODO_STATUS_ALL) }
                )
                StatCard(
                    icon = Icons.Outlined.Description,
                    iconTint = AppColors.InkSoft,
                    iconBg = AppColors.SurfaceSunken,
                    value = mineCount,
                    label = "我发起的",
                    valueColor = AppColors.Ink,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenTodo(TODO_SCOPE_MINE, TODO_STATUS_ALL) }
                )
                StatCard(
                    icon = Icons.Outlined.VerifiedUser,
                    iconTint = AppColors.Success,
                    iconBg = AppColors.SuccessBg,
                    value = signedCount,
                    label = "已完成",
                    valueColor = AppColors.Ink,
                    modifier = Modifier.weight(1f),
                    // 已完成 = 全部范围 + 已签发筛选：进去看到的就是那 N 篇，而不是一张长列表。
                    onClick = { onOpenTodo(TODO_SCOPE_ALL, TODO_STATUS_SIGNED) }
                )
            }
        }

        if (focus != null) {
            item {
                ContinueBlock(
                    article = focus,
                    // 有待办时这张卡是"接着干活"；没有待办时它只是"最近一篇"。
                    // 标题写死"继续处理"会把一篇已签发终稿说成待办，是骗人的。
                    label = if (todoList.isNotEmpty()) "继续处理" else "最近一篇",
                    onOpen = { onOpenArticle(focus.id) }
                )
            }
        }

        if (focus != null) {
            item {
                AiBlock(
                    article = focus,
                    // 「查过没有」不能只看 findings：查完没问题的稿子同样是"查过"。
                    everChecked = vm.reportOf(focus.id) != null || focus.findings.isNotEmpty(),
                    onOpen = { onOpenAi(focus.id) }
                )
            }
        }

        item {
            SectionHead(
                title = "待我处理",
                trailing = "${todoList.size} 项",
                // 空的时候不给箭头也不给主色：它不再是一条能走的路，点进去只会看到一张空列表。
                onTrailing = if (todoList.isEmpty()) null else todoJump
            )
        }
        if (todoList.isEmpty()) {
            item {
                EmptyNote("现在没有轮到你动手的稿子 —— 发起送审之后，轮到你的那篇会出现在这里。")
            }
        } else {
            items(todoList.take(3)) { article ->
                ArticleRow(
                    article = article,
                    onClick = { onOpenArticle(article.id) }
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 页头

/** 日期 + 工作台 +（待处理角标 / 铃铛 / 头像）。头像用当前身份的首字，不显示完整姓名。 */
@Composable
private fun HomeHeader(
    pending: Int,
    userName: String,
    onBell: () -> Unit,
    onAvatar: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = AppSpacing.md, bottom = AppSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(todayLabel(), style = AppType.cardLabel, color = AppColors.InkFaint)
            Spacer(Modifier.height(6.dp))
            Text("工作台", style = AppType.page, color = AppColors.Ink)
        }
        // 铃铛：P1 里就是一枚 22dp 的线性图标，没有白底方块，也没有"待办角标"。
        Box {
            Icon(
                Icons.Outlined.Notifications,
                contentDescription = "待我处理",
                tint = AppColors.Ink,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBell)
                    .padding(9.dp)
            )
            if (pending > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 7.dp)
                        .size(7.dp)
                        .background(AppColors.Danger, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Surface(
            onClick = onAvatar,
            modifier = Modifier.size(32.dp),
            shape = CircleShape,
            color = AppColors.Primary
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = userName.take(1).ifBlank { "我" },
                    style = AppType.pill,
                    color = Color.White
                )
            }
        }
    }
}

/** 2026-12-06 周三。 */
private fun todayLabel(): String {
    val now = LocalDate.now()
    val week = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[now.dayOfWeek.value - 1]
    return "${now.year}-%02d-%02d".format(now.monthValue, now.dayOfMonth) + " " + week
}

// ------------------------------------------------------------------ 通用小件

/** 白卡：20 圆角 + 轻阴影，全站唯一的"卡片"外观（v3 --sh）。 */
@Composable
private fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(AppRadius.card)
    if (onClick == null) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = AppColors.CardBg,
            shadowElevation = 6.dp
        ) {
            Column(Modifier.padding(AppSpacing.lg), content = content)
        }
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = AppColors.CardBg,
            shadowElevation = 6.dp
        ) {
            Column(Modifier.padding(AppSpacing.lg), content = content)
        }
    }
}
/** 计数卡：一枚方形图标徽标 + 大数字 + 一行小灰标签。 */
@Composable
private fun StatCard(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    value: Int,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // P1 实测：卡片 110×108，图标瓦片 32×32 圆角 9，左右内边距 14。
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(AppRadius.card),
        color = AppColors.CardBg,
        shadowElevation = 6.dp
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(iconBg, RoundedCornerShape(AppRadius.tile)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(value.toString(), style = AppType.statNumber, color = valueColor)
            Text(label, style = AppType.cardLabel, color = AppColors.InkFaint, maxLines = 1)
        }
    }
}

/** 分区块标题：标题在左，计数在右（P1 的「待我处理 …… 3 项」）。右侧整体可点，直达那一档列表。 */
@Composable
private fun SectionHead(
    title: String,
    trailing: String? = null,
    onTrailing: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.xs)
            .clickable(enabled = onTrailing != null) { onTrailing?.invoke() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = AppType.h2, color = AppColors.Ink)
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Text(
                trailing,
                style = AppType.cardLabel,
                color = if (onTrailing != null) AppColors.Primary else AppColors.InkFaint
            )
            if (onTrailing != null) {
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = AppColors.Primary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** 卡内的小主按钮：P1 实测 82×28、圆角 14、白字 12.5sp。 */
@Composable
private fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(28.dp),
        shape = RoundedCornerShape(AppRadius.btn),
        colors = ButtonDefaults.buttonColors(
            containerColor = AppColors.Primary,
            contentColor = Color.White,
            disabledContainerColor = AppColors.Primary,
            disabledContentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        Text(text, style = AppType.pill)
    }
}

// ------------------------------------------------------------------ 接着处理

/**
 * 「接着处理」大卡（P1 逐节点）：卡内第一行是小灰标签，然后标题、元信息，
 * 最后一行是进度条 + 唯一的主按钮。整张卡可点，点哪儿都进这篇稿。
 */
@Composable
private fun ContinueBlock(article: Article, label: String, onOpen: () -> Unit) {
    Card(onClick = onOpen) {
        Text(label, style = AppType.cardLabel, color = AppColors.InkSoft)
        Spacer(Modifier.height(4.dp))
        Text(
            article.title,
            style = AppType.section,
            color = AppColors.Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = metas(waitingWord(article), waitDetail(article)),
            style = AppType.meta,
            color = AppColors.InkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { chainProgress(article) },
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = AppColors.Primary,
                trackColor = AppColors.Line
            )
            Spacer(Modifier.width(14.dp))
            PrimaryButton(text = primaryActionLabel(article), onClick = onOpen)
        }
    }
}

/**
 * 小审卡：紫色圆角方块 + 一句话结论 + 说明 + 右箭头。
 *
 * 三种状态都要写清楚「小审到现在为止做了什么」，而不是用同一句话糊过去：
 * 没查过就请它跑一遍；查完没剩下问题就如实说"查过了"；有问题才给可直接采纳 / 需核对的分账。
 */
@Composable
private fun AiBlock(article: Article, everChecked: Boolean, onOpen: () -> Unit) {
    val open = article.findings.filter { !it.ignored && !it.resolved }
    val adoptable = open.count { it.suggestions.isNotEmpty() && !it.needsConfirm }
    val verify = (open.size - adoptable).coerceAtLeast(0)
    val round = article.checkRound ?: 1
    val title: String
    val caption: String
    when {
        !everChecked -> {
            title = "小审还没查过这篇"
            caption = "点一下让它跑一遍规则，看看哪儿能改"
        }
        open.isEmpty() -> {
            title = "小审查过了，这一版没有待核实的"
            caption = "第 $round 轮 · ${article.findings.size} 条历史意见都已处理"
        }
        else -> {
            title = "小审已在这篇里找出 ${open.size} 处可改进"
            caption = "$adoptable 条建议可直接采纳，$verify 条需你核对"
        }
    }
    Card(onClick = onOpen) {
        Row(verticalAlignment = Alignment.Top) {
            ReviewerOrb()
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = AppType.rowTitle, color = AppColors.Ink)
                Spacer(Modifier.height(5.dp))
                Text(caption, style = AppType.meta, color = AppColors.InkFaint)
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = AppColors.InkFaint,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(18.dp)
            )
        }
    }
}

/** 一段安静的说明，用在本该有内容、当下却没有的地方 —— 白着比写着更让人犯嘀咕。 */
@Composable
private fun EmptyNote(text: String) {
    Text(
        text,
        style = AppType.meta,
        color = AppColors.InkFaint,
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.CardBg, RoundedCornerShape(AppRadius.card))
            .padding(AppSpacing.md)
    )
}

// ------------------------------------------------------------------ 文案推导

/** 三级审核的短称呼：初审 / 复审 / 终审。界面上一律用短的，全称只留在流转记录里。 */
private fun stepShort(step: ReviewStep?): String = when (step) {
    ReviewStep.FIRST -> "初审"
    ReviewStep.SECOND -> "复审"
    ReviewStep.FINAL -> "终审"
    null -> "处理"
}

/** 状态词：退回 → 「已退回」；轮到我 → 「等你初审」。 */
private fun waitingWord(article: Article): String = when {
    article.status == ArticleStatus.RETURNED -> "已退回"
    article.status == ArticleStatus.SIGNED -> "已签发"
    article.status == ArticleStatus.DRAFT -> "草稿"
    else -> "等你" + stepShort(article.currentStep)
}

/** 主按钮文字：退回 → 去修改；审核中 → 去初审 / 去复审 / 去终审。 */
private fun primaryActionLabel(article: Article): String = when {
    article.status == ArticleStatus.RETURNED -> "去修改"
    article.status == ArticleStatus.SIGNED -> "看签发版"
    article.status == ArticleStatus.DRAFT -> "继续写"
    article.status == ArticleStatus.IN_REVIEW -> "去" + stepShort(article.currentStep)
    else -> "打开"
}

/** 「第 2 轮 │ 已等待 2 天」这类补充信息。 */
private fun waitDetail(article: Article): String {
    val round = "第 ${article.checkRound ?: 1} 轮"
    val wait = ((System.currentTimeMillis() - article.updatedAt) / 86_400_000L).toInt()
    val waited = if (wait >= 1) "已等待 $wait 天" else "今天更新"
    return "$round │ $waited"
}

/**
 * 「继续处理」卡里的进度条。把"正在办的这一环"也算进分子，所以第一轮就有 1/3 ——
 * 一眼能看出稿子走到三审的哪一段（对齐 Figma P1：等你初审时进度条约 1/3）。
 * 分母取「链上审稿人数」与三审标准长度里的较大值，链再短也不会一上来就满格。
 */
private fun chainProgress(article: Article): Float {
    val reviewers = article.chain.count { it.role != Role.WRITER }
    val total = maxOf(reviewers, ReviewFlow.order.size).coerceAtLeast(1)
    val passed = article.passedSteps.size
    val inFlight = if (article.status == ArticleStatus.IN_REVIEW) 1 else 0
    return ((passed + inFlight).toFloat() / total).coerceIn(0f, 1f)
}
