package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.components.XiaoMoMascot
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 入口页：
 * - 原创 AI 小搭档「小墨」带鲜活待机动画迎宾
 * - 支持直接选择进入身份（写稿人 / 编辑 / 指导老师 / 负责人），进应用后也可随时一键切换
 * - 支持「连接后端（实时 DeepSeek + 动态流转）」与「本地演示（零配置开箱体验）」双模式
 */
@Composable
fun LoginScreen(
    vm: WorkbenchViewModel,
    onEnter: (Role) -> Unit,
    onServerEnter: (Role?, String, String, String?) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by remember { mutableIntStateOf(0) }
    var selectedRole by remember { mutableStateOf(Role.WRITER) }
    var address by remember { mutableStateOf(vm.serverAddress.ifBlank { "http://10.0.2.2:8000" }) }
    var password by remember { mutableStateOf(vm.serverPasswordSaved) }

    var memberAccount by remember { mutableStateOf("") }
    var memberPassword by remember { mutableStateOf("") }
    val memberMode = mode == 1
    val connectedMode = mode != 2
    val missingConfig = connectedMode && (
        address.isBlank() || if (memberMode) memberAccount.isBlank() || memberPassword.isBlank() else password.isBlank()
    )

    fun enter() {
        vm.consumeNotice()
        when {
            !connectedMode -> onEnter(selectedRole)
            missingConfig -> vm.notify("请填写服务地址和登录信息")
            memberMode -> onServerEnter(null, address.trim(), memberPassword, memberAccount.trim())
            else -> onServerEnter(selectedRole, address.trim(), password, null)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .verticalScroll(rememberScrollState())
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = AppSpacing.xl)
    ) {
        Spacer(Modifier.height(28.dp))

        // 品牌头 + 小墨迎宾
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            XiaoMoMascot(
                mood = if (state.busy) MascotMood.SCANNING else MascotMood.IDLE,
                size = 66.dp
            )
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                ) {
                    Text(
                        text = "墨核",
                        style = AppType.page.copy(fontSize = 26.sp),
                        color = AppColors.Ink
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "动态审稿链 × 小墨 AI 审稿副驾驶",
                    style = AppType.meta,
                    color = AppColors.InkSoft
                )
            }
        }

        Spacer(Modifier.height(AppSpacing.xl))

        if (!memberMode) {
            // 角色选择网格
            Text("选择体验视角（进入后可随时切换）", style = AppType.cardLabel, color = AppColors.InkFaint)
            Spacer(Modifier.height(AppSpacing.sm))
            val roles = Role.entries
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                roles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        pair.forEach { role ->
                            val active = role == selectedRole
                            Surface(
                                onClick = { selectedRole = role },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(AppRadius.inner),
                                color = if (active) AppColors.CardBg else AppColors.Surface2,
                                border = BorderStroke(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) AppColors.Primary else AppColors.Line
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (active) AppColors.Primary else AppColors.SurfaceSunken),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = role.initial,
                                            style = AppType.rowTitle,
                                            color = if (active) Color.White else AppColors.InkSoft
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = role.displayName,
                                            style = AppType.rowTitle,
                                            color = AppColors.Ink
                                        )
                                        Text(
                                            text = role.label,
                                            style = AppType.ledger,
                                            color = if (active) AppColors.Primary else AppColors.InkFaint
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(AppSpacing.lg))

        }
        SegmentedRow(
            options = listOf("联机演示", "成员登录", "本地演示"),
            selected = mode,
            onSelect = { mode = it },
            contentPadding = PaddingValues(0.dp)
        )
        Spacer(Modifier.height(AppSpacing.md))

        if (connectedMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppRadius.card),
                color = AppColors.CardBg,
                border = BorderStroke(1.dp, AppColors.Line)
            ) {
                Column(
                    modifier = Modifier.padding(AppSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                ) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("后端服务地址") },
                        placeholder = { Text("http://10.0.2.2:8000") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.btn),
                        enabled = !state.busy
                    )
                    if (memberMode) {
                        OutlinedTextField(
                            value = memberAccount,
                            onValueChange = { memberAccount = it },
                            label = { Text("成员账号") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.btn),
                            enabled = !state.busy
                        )
                    }
                    OutlinedTextField(
                        value = if (memberMode) memberPassword else password,
                        onValueChange = { if (memberMode) memberPassword = it else password = it },
                        label = { Text(if (memberMode) "成员口令" else "演示口令") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.btn),
                        enabled = !state.busy,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text(
                        text = "联机模式启用完整规则引擎 + DeepSeek 深度核验、实时协作流转与 6 篇开箱测试稿件。",
                        style = AppType.meta,
                        color = AppColors.InkFaint
                    )
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppRadius.card),
                color = AppColors.CardBg,
                border = BorderStroke(1.dp, AppColors.Line)
            ) {
                Column(modifier = Modifier.padding(AppSpacing.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag("离线可用", AppColors.SuccessBg, AppColors.Success)
                        Text("无需配置服务器即可体验完整流程", style = AppType.meta, color = AppColors.Ink)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "内置样例稿件与本地规则引擎：起草/导入 Word → 小墨 AI 扫描 → 一键改入正文 → 动态送审与签发导出。",
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
            }
        }

        Spacer(Modifier.height(AppSpacing.xl))
        Button(
            onClick = { enter() },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .alpha(if (state.busy) AppMotion.disabledAlpha else 1f),
            shape = RoundedCornerShape(AppRadius.btn),
            colors = ButtonDefaults.buttonColors(
                containerColor = AppColors.Primary,
                contentColor = Color.White
            )
        ) {
            Text(
                text = when {
                    state.busy -> "正在进入工作台…"
                    memberMode -> "登录工作台"
                    else -> "以「${selectedRole.displayName} · ${selectedRole.label}」进入"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
        state.notice?.let { message ->
            Spacer(Modifier.height(AppSpacing.xs))
            Text(message, style = AppType.meta, color = AppColors.Danger)
        }
        if (missingConfig) {
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                text = "请填写服务地址及当前登录方式所需的信息。",
                style = AppType.meta,
                color = AppColors.Warn
            )
        }

        Spacer(Modifier.height(24.dp))
        Hairline()
        Spacer(Modifier.height(AppSpacing.md))
        Text(
            text = "所有稿件、AI 核验证据与动态署名均保留在团队自有服务中，全程留痕可追溯。",
            style = AppType.meta,
            color = AppColors.InkFaint
        )
        Spacer(Modifier.height(32.dp))
    }
}
