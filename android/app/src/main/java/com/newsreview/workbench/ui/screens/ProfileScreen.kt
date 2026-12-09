package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.BuildConfig
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.XiaoMoMascot
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 「我的」工作台设置与身份管理页：
 * - 顶部当前实名身份卡（姓名、账号、部门/职务 + 小墨搭档）
 * - 「团队通讯录」入口（实时显示成员人数，点击进入完整管理页）
 * - 一键切换全部协作体验账号（含内置 4 角色 + 通讯录新增/新建成员，便于演示完整收发闭环）
 * - 后端同步状态 + 一键重置演示稿件 + 退出登录
 */
@Composable
fun ProfileScreen(
    vm: WorkbenchViewModel,
    onOpenTeamContacts: () -> Unit,
    onLogout: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(start = AppSpacing.lg, end = AppSpacing.lg, top = AppSpacing.md, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.lg)
    ) {
        Text("我的", style = AppType.page, color = AppColors.Ink)

        // 当前身份与小墨卡片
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
                XiaoMoMascot(mood = MascotMood.IDLE, size = 56.dp)
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(state.userName.ifBlank { "未登录" }, style = AppType.h2, color = AppColors.Ink)
                        Tag(state.userTitle.ifBlank { "成员" }, AppColors.PrimaryContainer, AppColors.Primary)
                    }
                    if (state.userAccount.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "@${state.userAccount} · ${state.userDepartment.ifBlank { "本校融媒体中心" }}",
                            style = AppType.ledger,
                            color = AppColors.InkFaint
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = state.userDuty.ifBlank { "全流程操作均留痕实名与时间戳" },
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
            }
        }

        // 团队通讯录入口（实时显示人数）
        Surface(
            onClick = onOpenTeamContacts,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AppRadius.card),
            color = AppColors.CardBg,
            border = BorderStroke(1.dp, AppColors.Line)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(AppRadius.tile))
                        .background(AppColors.PrimaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Groups,
                        contentDescription = null,
                        tint = AppColors.Primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("团队通讯录", style = AppType.rowTitle, color = AppColors.Ink)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "添加或管理协作成员，实时同步至送审与转交选人",
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
                Tag("${state.teamMembers.size} 人", AppColors.PrimaryContainer, AppColors.Primary)
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = "进入团队通讯录",
                    tint = AppColors.InkFaint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 快速多角色 / 团队成员测试账号切换（支持直接验证 A 添加 B -> A 送审给 B -> 切到 B 看待办）
        if (state.switchableIdentities.isNotEmpty()) SectionCard(title = "切换体验账号") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                state.switchableIdentities.forEach { acc ->
                    val active = acc.name == state.userName
                    val pending = state.pendingCountFor(acc)
                    Surface(
                        onClick = { vm.switchToIdentity(acc) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = if (active) AppColors.PrimaryContainer.copy(alpha = 0.5f) else AppColors.Surface2,
                        border = BorderStroke(
                            if (active) 1.5.dp else 1.dp,
                            if (active) AppColors.Primary else AppColors.Line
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
                                Text(acc.initial, style = AppType.rowTitle, color = if (active) Color.White else AppColors.Ink)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(acc.name, style = AppType.rowTitle, color = AppColors.Ink)
                                    Tag(acc.title, AppColors.CardBg, AppColors.InkSoft)
                                    if (acc.teamMember != null) {
                                        Tag("通讯录", AppColors.PrimaryContainer, AppColors.Primary)
                                    }
                                    if (pending > 0) {
                                        Tag("待办 $pending", AppColors.WarnBg, AppColors.Warn)
                                    }
                                }
                                Text(
                                    text = if (acc.account.isNotBlank()) "@${acc.account} · ${acc.duty}" else acc.duty,
                                    style = AppType.ledger,
                                    color = AppColors.InkFaint
                                )
                            }
                            if (active) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = AppColors.Primary)
                            }
                        }
                    }
                }
            }
        }

        // 后端连接与演示环境管理
        SectionCard(title = "服务与测试环境") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("运行模式", style = MaterialTheme.typography.bodyMedium, color = AppColors.InkSoft)
                    Spacer(Modifier.weight(1f))
                    if (state.connected) {
                        Tag("已连后端 · DeepSeek", AppColors.SuccessBg, AppColors.Success)
                    } else {
                        Tag("离线本地演示", AppColors.SurfaceSunken, AppColors.InkSoft)
                    }
                }
                if (state.connected && state.serverUrl.isNotBlank()) {
                    Text("服务地址：${state.serverUrl}", style = AppType.ledger, color = AppColors.InkFaint)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("关于应用", style = MaterialTheme.typography.bodyMedium, color = AppColors.InkSoft)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "墨核 · v${BuildConfig.VERSION_NAME}",
                        style = AppType.meta,
                        color = AppColors.Ink,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    if (state.connected) {
                        OutlinedButton(
                            onClick = { vm.refresh() },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(AppRadius.btn)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("立即同步")
                        }
                    }
                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        enabled = !state.busy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(AppRadius.btn)
                    ) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重置演示数据")
                    }
                }
            }
        }

        Hairline()
        TextButton(
            onClick = onLogout,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("退出登录 / 更换服务地址", color = AppColors.Danger, fontWeight = FontWeight.Medium)
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = AppColors.CardBg,
            title = { Text("重置测试演示数据？") },
            text = { Text("将恢复开箱即用的全状态测试稿件（草稿/待检/审核中/退回/已签发）与默认词库，不会清空团队通讯录。") },
            confirmButton = {
                Button(onClick = {
                    showResetConfirm = false
                    vm.resetDemoData()
                }) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("取消") }
            }
        )
    }
}
