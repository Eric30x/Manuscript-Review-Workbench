package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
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
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.XiaoShenMascot
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 「我的」工作台设置与角色切换页：
 * - 当前实名身份卡 + 小审搭档
 * - 一键切换全部 4 个协作角色（写稿人 / 编辑 / 指导老师 / 负责人）
 * - 后端同步状态 + 一键重置 6 篇演示测试稿件 + 退出登录
 */
@Composable
fun ProfileScreen(
    vm: WorkbenchViewModel,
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

        // 当前身份与小审卡片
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
                XiaoShenMascot(mood = MascotMood.IDLE, size = 54.dp)
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(state.userName.ifBlank { "未登录" }, style = AppType.h2, color = AppColors.Ink)
                        Tag(state.userTitle.ifBlank { "成员" }, AppColors.PrimaryContainer, AppColors.Primary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = state.currentAccount?.duty ?: "全流程操作均留痕实名与时间戳",
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
            }
        }

        // 快速多角色切换（演示与真实协作双便利）
        SectionCard(title = "切换体验角色") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                state.accounts.forEach { acc ->
                    val active = acc.role == state.role
                    Surface(
                        onClick = { vm.switchRole(acc.role) },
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
                                }
                                Text(acc.duty, style = AppType.ledger, color = AppColors.InkFaint)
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
            text = { Text("将恢复开箱即用的全状态测试稿件（草稿/待检/审核中/退回/已签发）与默认词库。") },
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
