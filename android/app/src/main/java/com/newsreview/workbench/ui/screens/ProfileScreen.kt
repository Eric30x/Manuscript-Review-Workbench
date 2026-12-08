package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 「我的」。v3 起登录不再选身份（文档 §1.3），所以这里承担旧登录页的收尾功能：
 * 亮出实名身份、后端连接状态，以及退出登录 / 换服务地址的唯一入口。
 */
@Composable
fun ProfileScreen(
    vm: WorkbenchViewModel,
    onLogout: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val role = state.role

    Column(modifier = Modifier.fillMaxSize().background(AppColors.PageBg)) {
        ScreenTopBar(title = "我的")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xl)
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(AppRadius.chip))
                            .background(AppColors.PrimaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.userName.take(1).ifBlank { "审" },
                            style = MaterialTheme.typography.titleMedium,
                            color = AppColors.Primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.width(AppSpacing.md))
                    Column {
                        Text(
                            text = state.userName.ifBlank { "未登录" },
                            style = MaterialTheme.typography.titleMedium,
                            color = AppColors.Ink,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(AppSpacing.xxs))
                        Text(
                            text = "所有流转记录都记实名与时间",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkFaint
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    role?.let { Tag(it.label, AppColors.SurfaceSunken, AppColors.InkSoft) }
                }
            }

            SectionCard(title = "服务连接") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("后端", style = MaterialTheme.typography.bodyMedium, color = AppColors.InkSoft)
                    Spacer(Modifier.weight(1f))
                    if (state.connected) {
                        Tag("已连通", AppColors.SuccessBg, AppColors.Success)
                    } else {
                        Tag("本地演示数据", AppColors.SurfaceSunken, AppColors.InkSoft)
                    }
                }
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    text = if (state.connected) {
                        "稿件、批注与流转记录都以后端为准，链成员变化会即时同步。"
                    } else {
                        "当前用内置数据演示：不改任何线上数据，也不依赖外部连接。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkFaint
                )
                if (state.connected) {
                    Spacer(Modifier.height(AppSpacing.xs))
                    TextButton(onClick = { vm.refresh() }, enabled = !state.busy) { Text("手动同步") }
                }
            }

            SectionCard(title = "留痕规则") {
                Text(
                    text = "链成员变化、退回、签发、词库增删改、AI 建议采纳，都会形成流转记录：" +
                        "动作 + 实名 + 时间 + 前后状态，所有链内成员可见。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
            }

            Hairline()
            TextButton(onClick = onLogout) {
                Text("退出登录", color = AppColors.Danger, fontWeight = FontWeight.Medium)
            }
        }
    }
}
