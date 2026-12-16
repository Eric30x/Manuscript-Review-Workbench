package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ChainMember
import com.newsreview.workbench.domain.model.TeamMember
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.AddTeamMemberSheet
import com.newsreview.workbench.ui.components.ChainBand
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

private data class PickableReviewerItem(
    val member: TeamMember,
    val chainNode: ChainMember?,
    val disabledInChain: Boolean,
    val isReturnTarget: Boolean,
    val isNewlyAdded: Boolean
)

/**
 * 动态送审 / 转交下一审选人页：
 * - 数据源统一实时读取全局「团队通讯录」（任意入口增删成员，此处即时刷新）
 * - 自动防错过滤：排除当前登录用户本人（防自审），对已在当前稿件审核链中的成员置灰标注「已在审核链中」（防成环）
 * - 退回重提场景：默认高亮接续退回节点，已通过环节仍保持防成环置灰
 * - 现场补加闭环：顶部提供「+ 添加新成员」快捷入口，添加后无需退出流程，自动置顶并默认选中即可送审
 */
@Composable
fun PickReviewerScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onSent: () -> Unit,
    onEdit: () -> Unit = onBack
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }

    var selectedMemberId by remember(articleId) { mutableStateOf<String?>(null) }
    var passNote by remember(articleId) { mutableStateOf("") }
    var showAddMemberSheet by remember(articleId) { mutableStateOf(false) }
    var newlyAddedOrder by remember(articleId) { mutableStateOf<List<String>>(emptyList()) }

    val passMode = "PASS" in article.allowedActions || state.isHandledByMe(article)
    val resubmit = !passMode && article.status == ArticleStatus.RETURNED
    val returnToPreviousReviewer = state.connected && resubmit

    // 1. 统一读取全局团队通讯录；自动排除当前用户本人；标注已在审核链中的成员（防成环）
    val reviewerItems = remember(
        state.teamMembers,
        state.userName,
        state.userAccount,
        article.chain,
        article.returnedBy,
        passMode,
        resubmit,
        newlyAddedOrder,
        state.connected,
        state.currentMemberId
    ) {
        val raw = state.teamMembers
            .filter { member ->
                member.canReview && if (state.connected) member.id != state.currentMemberId
                else !state.isCurrentUser(member.name, member.account)
            }
            .map { member ->
                val chainNode = article.chain.firstOrNull { node ->
                    if (state.connected && node.memberId != null) node.memberId == member.id
                    else node.name == member.name
                }
                val isReturnTarget = resubmit && chainNode != null && chainNode.isReturned
                val disabledInChain = chainNode != null && !isReturnTarget
                PickableReviewerItem(
                    member = member,
                    chainNode = chainNode,
                    disabledInChain = disabledInChain,
                    isReturnTarget = isReturnTarget,
                    isNewlyAdded = member.id in newlyAddedOrder
                )
            }
        // 排序：本次现场新加的排最前（按添加逆序） → 退回重提目标 → 其余可选成员 → 已在审核链中（置灰）
        raw.sortedWith(
            compareBy<PickableReviewerItem> { it.disabledInChain }
                .thenBy { item ->
                    val idx = newlyAddedOrder.indexOf(item.member.id)
                    if (idx >= 0) idx else Int.MAX_VALUE
                }
                .thenByDescending { it.isReturnTarget }
        )
    }

    // 同步默认选中项（保留已选且仍可选的成员；否则自动预选退回人或首位可选成员）
    LaunchedEffect(reviewerItems, article.returnedBy, resubmit) {
        val selectable = reviewerItems.filterNot { it.disabledInChain }
        val stillValid = selectable.any { it.member.id == selectedMemberId }
        if (!stillValid) {
            selectedMemberId = when {
                resubmit && !article.returnedBy.isNullOrBlank() ->
                    selectable.firstOrNull { it.member.name == article.returnedBy }?.member?.id
                        ?: selectable.firstOrNull()?.member?.id
                else -> selectable.firstOrNull()?.member?.id
            }
        }
    }

    // 退回稿需先修改正文或上传新版；写稿人送审前需先跑过最新正文对应的 AI 检查；审稿人转交不受拦截
    val needRevisionFirst = !passMode && article.needsRevisionBeforeResubmit
    val needAiFirst = !passMode && !needRevisionFirst && article.needsFreshCheckForSubmit
    val highRiskWarn = !passMode && article.highFindingCount > 0

    val title = when {
        passMode -> "转交下一审"
        resubmit -> "重新送审"
        else -> "发起动态送审"
    }
    val confirmLabel = when {
        passMode -> "确认转交下一审"
        resubmit -> "确认重新送审"
        else -> "确认送审"
    }

    val chosenItem = reviewerItems.firstOrNull { !it.disabledInChain && it.member.id == selectedMemberId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = title,
            subtitle = metaLine(article.title),
            onBack = onBack,
            actions = {
                TextButton(
                    onClick = { showAddMemberSheet = true },
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        Icons.Outlined.PersonAddAlt,
                        contentDescription = null,
                        tint = AppColors.Primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("添加新成员", style = AppType.pill, color = AppColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            item {
                SectionCard(title = "当前动态审稿链") {
                    Column {
                        ChainBand(members = article.chain, fallbackText = "尚未发起送审，选定审稿人后将自动生成第 1 审。")
                        Spacer(Modifier.height(AppSpacing.sm))
                        Text(
                            text = when {
                                resubmit -> "退回重提将接续原审稿链，已通过环节无需重复审批。"
                                passMode -> "每位审稿人均可自主决定转交下一审、退回修改或直接终审签发。"
                                else -> "审稿级次由实际入链顺序动态生成，终稿将自动排版真实署名行。"
                            },
                            style = AppType.meta,
                            color = AppColors.InkSoft
                        )
                    }
                }
            }

            if (needRevisionFirst) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.DangerBg,
                        border = BorderStroke(1.dp, AppColors.Danger.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(AppSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("退回后需先修改正文再重提", style = AppType.rowTitle, color = AppColors.Danger)
                                Text(
                                    "直接在线编辑正文（或一键采纳小墨建议）即可生成新版，无需重新上传 Word。",
                                    style = AppType.meta,
                                    color = AppColors.InkSoft
                                )
                            }
                            TextButton(onClick = onEdit) {
                                Text("去修改", color = AppColors.Danger, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (needAiFirst) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.AiBg,
                        border = BorderStroke(1.dp, AppColors.Ai.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(AppSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = AppColors.Ai)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (article.isCheckStale) "正文已修改，需重新完成 AI 把关" else "送审前需先完成一次 AI 把关",
                                    style = AppType.rowTitle,
                                    color = AppColors.AiDeep
                                )
                                Text("点击右侧「去检查」，小墨将自动核验最新正文。", style = AppType.meta, color = AppColors.InkSoft)
                            }
                            TextButton(onClick = {
                                vm.runAiCheck(article.id)
                                onBack()
                            }) {
                                Text("去检查", color = AppColors.Ai, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (highRiskWarn) {
                item {
                    InfoBanner(
                        "小墨提示仍有 ${article.highFindingCount} 处高风险项尚未处置，建议核实后再送审（仍可带批注送审供审稿人复核）。",
                        accent = AppColors.Warn
                    )
                }
            }

            if (returnToPreviousReviewer) {
                item {
                    SectionCard(title = "返回原审核环节") {
                        Text(
                            article.returnedBy?.let { "新版将送回「$it」继续审核。" }
                                ?: "新版将送回原退回人继续审核。",
                            style = AppType.meta,
                            color = AppColors.InkSoft
                        )
                    }
                }
            } else item {
                SectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        // 标题栏 + 现场补加快捷按钮
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (passMode) "从团队通讯录选择下一位审稿人" else "从团队通讯录选择审稿人",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AppColors.Ink,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "已自动排除本人；已在审核链中的成员不可重复指派",
                                    style = AppType.ledger,
                                    color = AppColors.InkFaint
                                )
                            }
                            FilledTonalButton(
                                onClick = { showAddMemberSheet = true },
                                modifier = Modifier.height(34.dp),
                                shape = RoundedCornerShape(AppRadius.chip),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AppColors.PrimaryContainer,
                                    contentColor = AppColors.Primary
                                )
                            ) {
                                Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+ 添加新成员", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (reviewerItems.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AppRadius.inner),
                                color = AppColors.CardBg,
                                border = BorderStroke(1.dp, AppColors.Line)
                            ) {
                                Column(
                                    modifier = Modifier.padding(AppSpacing.xl),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                                ) {
                                    Text("通讯录中暂无可选审稿人", style = AppType.rowTitle, color = AppColors.Ink)
                                    Text(
                                        "无需退出当前送审流程，现场添加成员后即可直接选中送审。",
                                        style = AppType.meta,
                                        color = AppColors.InkSoft
                                    )
                                    Button(
                                        onClick = { showAddMemberSheet = true },
                                        shape = RoundedCornerShape(AppRadius.btn),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = AppColors.Primary,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("+ 添加新成员")
                                    }
                                }
                            }
                        } else {
                            reviewerItems.forEach { item ->
                                val member = item.member
                                val disabled = item.disabledInChain
                                val active = !disabled && member.id == selectedMemberId

                                Surface(
                                    onClick = { if (!disabled) selectedMemberId = member.id },
                                    enabled = !disabled,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (disabled) 0.56f else 1f),
                                    shape = RoundedCornerShape(AppRadius.inner),
                                    color = when {
                                        disabled -> AppColors.Surface2
                                        active -> AppColors.PrimaryContainer.copy(alpha = 0.5f)
                                        else -> AppColors.CardBg
                                    },
                                    border = BorderStroke(
                                        if (active) 1.5.dp else 1.dp,
                                        if (active) AppColors.Primary else AppColors.Line
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(AppSpacing.md),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        disabled -> AppColors.SurfaceSunken
                                                        active -> AppColors.Primary
                                                        else -> AppColors.PrimaryContainer
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = member.initial,
                                                style = AppType.rowTitle,
                                                color = when {
                                                    disabled -> AppColors.InkFaint
                                                    active -> Color.White
                                                    else -> AppColors.Primary
                                                }
                                            )
                                        }
                                        Spacer(Modifier.width(AppSpacing.md))
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = member.name,
                                                    style = AppType.rowTitle,
                                                    color = if (disabled) AppColors.InkSoft else AppColors.Ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Tag(member.role.label, AppColors.SurfaceSunken, AppColors.InkSoft)
                                                if (item.isNewlyAdded && !disabled) {
                                                    Tag("刚添加", AppColors.SuccessBg, AppColors.Success)
                                                }
                                                if (item.isReturnTarget) {
                                                    Tag("退回人 · 接续", AppColors.WarnBg, AppColors.Warn)
                                                }
                                                if (disabled && item.chainNode != null) {
                                                    Tag(
                                                        text = "已在审核链中 · ${item.chainNode.levelLabel}",
                                                        background = AppColors.SurfaceSunken,
                                                        foreground = AppColors.InkFaint
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "@${member.account} · ${member.deptAndTitle.ifBlank { member.role.duty }}",
                                                style = AppType.meta,
                                                color = AppColors.InkFaint,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (active) {
                                            Icon(
                                                Icons.Outlined.CheckCircle,
                                                contentDescription = "已选中",
                                                tint = AppColors.Primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (passMode) {
                item {
                    SectionCard(title = "转交附言（可选）") {
                        OutlinedTextField(
                            value = passNote,
                            onValueChange = { passNote = it },
                            placeholder = { Text("例如：文字与数据已复核，请终审把关导向") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.btn)
                        )
                    }
                }
            }
        }

        Hairline()
        Surface(color = AppColors.CardBg) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md)
            ) {
                val chosen = chosenItem?.member
                val canSubmit = !state.busy && !needRevisionFirst && !needAiFirst && (returnToPreviousReviewer || chosen != null)
                Button(
                    onClick = {
                        if (passMode) {
                            vm.passToNext(article.id, nextReviewer = chosen, note = passNote.trim(), onDone = onSent)
                        } else {
                            vm.submit(article.id, nextReviewer = chosen.takeUnless { returnToPreviousReviewer }, onSent = onSent)
                        }
                    },
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(AppRadius.btn),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.Primary,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = chosen?.takeUnless { returnToPreviousReviewer }?.let { "$confirmLabel · ${it.name}" } ?: confirmLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showAddMemberSheet) {
        AddTeamMemberSheet(
            vm = vm,
            onDismiss = { showAddMemberSheet = false },
            onMemberAdded = { added ->
                newlyAddedOrder = listOf(added.id) + newlyAddedOrder.filterNot { it == added.id }
                if (!state.isCurrentUser(added.name, added.account)) {
                    selectedMemberId = added.id
                }
            },
            closeAfterAdd = true
        )
    }
}
