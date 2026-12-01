package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.theme.AppColors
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

    // 连接后端时，发布与词库维护这两个身份不走手机端，避免演示时误入。
    val roles = if (connected) Role.entries.filter { it != Role.PUBLISHER && it != Role.ADMIN }
    else Role.entries

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .verticalScroll(rememberScrollState())
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = AppSpacing.xl)
    ) {
        Spacer(Modifier.height(AppSpacing.huge))
        Text(
            "审稿工作台",
            style = MaterialTheme.typography.headlineSmall,
            color = AppColors.Ink,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            "学校网络平台宣传报道 · 三审流程工作台",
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
                        "内置样例，不联网也能走完整套流程：上传 Word → AI 检查 → 一审 → 二审 → 签发 → 导出。"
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
                "${roles.size} 个身份",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.InkFaint
            )
        }
        Spacer(Modifier.height(AppSpacing.sm))
        roles.forEach { role ->
            RoleCard(role = role, enabled = !state.busy, onClick = { enter(role) })
        }

        Spacer(Modifier.height(AppSpacing.xl))
        Text(
            "演示建议：先以「写稿人」进入，打开状态为「已退回」的开放日稿件，" +
                "看 AI 批注与二审的退改意见。",
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.InkFaint
        )
        Spacer(Modifier.height(AppSpacing.huge))
    }
}

/** 身份卡片：左侧身份与职责，右侧一个明确的「进入」。 */
@Composable
private fun RoleCard(role: Role, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(AppRadius.inner))
            .clickable(enabled = enabled, onClick = onClick),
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
