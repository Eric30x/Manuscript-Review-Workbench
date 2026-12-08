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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.data.ReviewerOption
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.ChainBand
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 动态送审 / 转交下一审选人页：
 * - 写稿人首次送审：可自由指定第一位审稿人（不再写死谁是一审）
 * - 退回后重提：默认高亮退回给你的审稿人，也可改选
 * - 审稿人转交下一审：可自由指定任意审稿人（自动按入链顺序动态编号，支持回流复核）
 * - 写稿人送审前若未完成 AI 检查，给出清晰引导按钮一键触发小审检查
 */
@Composable
fun PickReviewerScreen(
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

    var options by remember(articleId) { mutableStateOf<List<ReviewerOption>>(emptyList()) }
    var selected by remember(articleId) { mutableIntStateOf(-1) }
    var passNote by remember(articleId) { mutableStateOf("") }

    val role = state.role
    val passMode = "PASS" in article.allowedActions ||
        (role != null && role.isReviewer && article.status == ArticleStatus.IN_REVIEW && article.handlerRole == role)
    val resubmit = !passMode && article.status == ArticleStatus.RETURNED

    LaunchedEffect(articleId, options) {
        if (options.isEmpty()) {
            vm.reviewers { list ->
                options = list
                // 预选逻辑：重提预选退回人；转交预选除自己外的下一位；首次送审预选第一位
                val defaultIdx = when {
                    resubmit && !article.returnedBy.isNullOrBlank() ->
                        list.indexOfFirst { it.name == article.returnedBy }
                    passMode ->
                        list.indexOfFirst { it.role != role?.name }
                    else -> 0
                }
                if (defaultIdx >= 0) selected = defaultIdx
            }
        }
    }

    // 写稿人送审前需先跑过至少一次 AI 检查；审稿人转交不受拦截
    val needAiFirst = !passMode && !article.hasChecked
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = title,
            subtitle = metaLine(article.title),
            onBack = onBack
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
                                resubmit -> "退回重提将接续原审稿链，无需从头重审。"
                                passMode -> "每位审稿人均可自主决定转交下一审、退回修改或直接终审签发。"
                                else -> "审稿级次由实际入链顺序动态生成，终稿将自动排版真实署名行。"
                            },
                            style = AppType.meta,
                            color = AppColors.InkSoft
                        )
                    }
                }
            }

            if (needAiFirst) {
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
                                Text("送审前需先完成一次 AI 把关", style = AppType.rowTitle, color = AppColors.AiDeep)
                                Text("返回稿件页点击「启动 AI 审稿把关」即可秒出结果。", style = AppType.meta, color = AppColors.InkSoft)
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
                        "小审提示仍有 ${article.highFindingCount} 处高风险项尚未处置，建议核实后再送审（仍可带批注送审供审稿人复核）。",
                        accent = AppColors.Warn
                    )
                }
            }

            item {
                SectionCard(title = if (passMode) "选择下一位审稿人" else "选择审稿人") {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        if (options.isEmpty()) {
                            EmptyHint("正在读取审稿人实名名单…")
                        } else {
                            options.forEachIndexed { index, option ->
                                val active = index == selected
                                val isSelf = passMode && option.role == role?.name
                                val alreadyInChain = article.chain.firstOrNull { !it.isOwner && it.name == option.name }
                                val roleEnum = runCatching { Role.valueOf(option.role) }.getOrNull()
                                Surface(
                                    onClick = { selected = index },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(AppRadius.inner),
                                    color = if (active) AppColors.PrimaryContainer.copy(alpha = 0.5f) else AppColors.CardBg,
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
                                                .background(if (active) AppColors.Primary else AppColors.SurfaceSunken),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = option.name.take(1),
                                                style = AppType.rowTitle,
                                                color = if (active) Color.White else AppColors.Ink
                                            )
                                        }
                                        Spacer(Modifier.width(AppSpacing.md))
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(option.name, style = AppType.rowTitle, color = AppColors.Ink)
                                                roleEnum?.let { Tag(it.label, AppColors.SurfaceSunken, AppColors.InkSoft) }
                                                if (alreadyInChain != null) {
                                                    Tag("已在链 · ${alreadyInChain.levelLabel}", AppColors.AiBg, AppColors.Ai)
                                                }
                                                if (isSelf) {
                                                    Tag("当前自己", AppColors.WarnBg, AppColors.Warn)
                                                }
                                            }
                                            roleEnum?.let {
                                                Spacer(Modifier.height(2.dp))
                                                Text(it.duty, style = AppType.meta, color = AppColors.InkFaint)
                                            }
                                        }
                                        if (active) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = AppColors.Primary)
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
                val chosen = options.getOrNull(selected)
                val canSubmit = !state.busy && !needAiFirst && chosen != null
                Button(
                    onClick = {
                        if (chosen == null) {
                            vm.notify("请先选择一位审稿人")
                            return@Button
                        }
                        if (passMode) {
                            vm.passToNext(article.id, nextReviewer = chosen.name, note = passNote.trim(), onDone = onSent)
                        } else {
                            vm.submit(article.id, nextReviewer = chosen.name, onSent = onSent)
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
                        text = chosen?.let { "$confirmLabel · ${it.name}" } ?: confirmLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
