package com.newsreview.workbench.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 进入页。两条进入方式，一条主线：
 *  本地演示 —— 不连服务端，用内置样例走完整套流程（默认，答辩现场最稳）。
 *  连接后端 —— 填团队服务地址与演示口令，稿件走真实上传与真实 AI 检查。
 *
 * 身份卡片任何时候都能点。条件不满足时把原因说清楚（卡片下方提示 + 点一下给 Snackbar），
 * 不再把卡片变灰让人猜为什么点不动 —— 这正是演示现场最容易卡住的地方。
 */
@Composable
fun LoginScreen(
    vm: WorkbenchViewModel,
    onEnter: (Role) -> Unit,
    onServerEnter: (Role, String, String) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(0) }
    var address by remember { mutableStateOf(vm.serverAddress) }
    var password by remember { mutableStateOf("") }
    val connected = mode == 1
    val missingConfig = connected && (address.isBlank() || password.isBlank())

    fun enter(role: Role) {
        when {
            !connected -> onEnter(role)
            missingConfig -> vm.notify("先把后端地址和演示口令填完，再选身份进入。")
            else -> onServerEnter(role, address.trim(), password)
        }
    }

    // v2 只有写稿人与审稿人两类身份（签发即终点，没有发布/管理员账号）。
    // §3.1：级次不在这里指定 —— 登录只选"身份 + 账号"，"第几审"由审核链在运行时生成。
    val identityGroups = listOf(
        "写稿人" to listOf(Role.WRITER),
        "审稿人" to listOf(Role.REVIEW_L1, Role.REVIEW_L2, Role.FINAL)
    )
    val accountCount = identityGroups.sumOf { it.second.size }

    // 首帧之后再让身份卡进场，否则动画和首帧一起渲染，看起来就是"它本来就在那儿"。
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 品牌区渐变：全站唯一一处。顶部一层淡蓝洗下来，到表单区已经淡回页面底色。
            .background(
                Brush.verticalGradient(
                    0f to AppColors.HeroWash,
                    0.38f to AppColors.PageBg,
                    1f to AppColors.PageBg
                )
            )
            .verticalScroll(rememberScrollState())
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = AppSpacing.xl)
    ) {
        Spacer(Modifier.height(AppSpacing.huge))
        Text(
            "审稿工作台",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 34.sp,
                lineHeight = 41.sp,
                letterSpacing = (-0.4).sp
            ),
            color = AppColors.Ink,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            "学校网络平台宣传报道 · 稿件审核链工作台",
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.InkSoft
        )
        Spacer(Modifier.height(AppSpacing.xl))

        SectionCard(title = "进入方式") {
            Column {
                SegmentedRow(
                    options = listOf("本地演示", "连接后端"),
                    selected = mode,
                    onSelect = { mode = it },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                )
                Spacer(Modifier.height(AppSpacing.md))
                if (connected) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("后端地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("演示口令") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    if (missingConfig) {
                        InfoBanner("两项都填完才能用后端身份进入。只填地址不填口令，连接会失败。", AppColors.Warn)
                    } else {
                        InfoBanner("稿件会上传到团队服务端，AI 检查用服务端的模型跑。")
                    }
                } else {
                    InfoBanner(
                        "内置样例，不联网也能走完整套流程：上传 Word → AI 检查 → 送审 → 送下一审 → 签发 → 导出。"
                    )
                }
            }
        }
        Spacer(Modifier.height(AppSpacing.xl))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "选择进入身份",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.Ink,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                "2 类身份 · $accountCount 个账号",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.InkFaint
            )
        }
        Spacer(Modifier.height(AppSpacing.sm))
        var cardIndex = 0
        identityGroups.forEach { (groupTitle, accounts) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    groupTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(AppSpacing.sm))
                Text(
                    if (accounts.size > 1) "${accounts.size} 个账号 · 级次入链后生成" else "1 个账号",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint
                )
            }
            accounts.forEach { role ->
                val delay = cardIndex * AppMotion.stagger
                cardIndex += 1
                AnimatedVisibility(
                    visible = shown,
                    enter = fadeIn(tween(AppMotion.medium, delayMillis = delay)) +
                        slideInVertically(
                            animationSpec = tween(
                                AppMotion.medium,
                                delayMillis = delay,
                                easing = AppMotion.emphasized
                            )
                        ) { it / 3 }
                ) {
                    RoleCard(role = role, enabled = !state.busy, onClick = { enter(role) })
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
        }

        Spacer(Modifier.height(AppSpacing.xl))
        Text(
            "演示建议：先以「写稿人」进入，打开状态为「已退回」的开放日稿件，" +
                "看 AI 批注与上一环的退改意见。",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint
        )
        Spacer(Modifier.height(AppSpacing.huge))
    }
}

/** 身份卡片：左侧身份与职责，右侧一个明确的「进入」。 */
@Composable
private fun RoleCard(role: Role, enabled: Boolean, onClick: () -> Unit) {
    // 按下时整张卡缩到 0.97，松手弹回。这是全站"可点"的统一反馈。
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) AppMotion.pressScale else 1f,
        animationSpec = tween(AppMotion.instant),
        label = "rolePress"
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Row(
            modifier = Modifier.padding(AppSpacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    role.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.Ink,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    role.duty,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
            }
            Spacer(Modifier.width(AppSpacing.md))
            Tag("进入", AppColors.PrimaryContainer, AppColors.Primary)
        }
    }
}
