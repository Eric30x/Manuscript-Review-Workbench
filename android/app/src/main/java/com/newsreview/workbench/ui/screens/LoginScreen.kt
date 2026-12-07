package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.components.ReviewerOrb
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 进入页（Figma v3 · P12「统一入口」）。
 *
 * v3 取消了"选择进入身份"：只有一个入口。登录后看到的是同一个工作台，
 * 你能对哪篇稿做什么，由这篇稿当前在谁手上决定，不由你在登录时挑的角色决定。
 *
 * 会话仍记一个"链上起点"（写稿人）—— 它是每条审核链都有的第 0 环，也是"我发起的"的定义来源。
 *
 * 进入方式保留两条：本地演示（不联网，内置样例走完整套流程）与连接后端（真实上传 + 真实 AI 检查）。
 * 条件不满足时按钮**不变灰**，只在按钮下方写一行为什么点不动 —— 演示现场最怕的就是点了没反应还猜不出原因。
 */
@Composable
fun LoginScreen(
    vm: WorkbenchViewModel,
    onEnter: (Role) -> Unit,
    onServerEnter: (Role, String, String) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by remember { mutableIntStateOf(0) }
    var address by remember { mutableStateOf(vm.serverAddress) }
    var password by remember { mutableStateOf("") }

    val connected = mode == 1
    val missingConfig = connected && (address.isBlank() || password.isBlank())
    val seat = Role.WRITER

    fun enter() {
        when {
            !connected -> onEnter(seat)
            missingConfig -> vm.notify("服务地址和演示口令都要填：地址形如 http://主机:端口，口令是编辑部给的演示口令。")
            else -> onServerEnter(seat, address.trim(), password)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
            .verticalScroll(rememberScrollState())
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = AppSpacing.xxl)
    ) {
        Spacer(Modifier.height(44.dp))
        ReviewerOrb(size = 72.dp)
        Spacer(Modifier.height(22.dp))
        Text(
            "审稿台",
            style = AppType.page.copy(fontSize = 34.sp, lineHeight = 41.sp),
            color = AppColors.Ink,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "同一个界面，不再选身份。所有人进同一个工作台；你能对哪篇稿做什么，由它当前在谁手上决定。",
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.InkSoft
        )
        Spacer(Modifier.height(28.dp))

        SegmentedRow(
            options = listOf("本地演示", "连接后端"),
            selected = mode,
            onSelect = { mode = it },
            contentPadding = PaddingValues(0.dp)
        )
        Spacer(Modifier.height(AppSpacing.md))

        if (connected) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("服务地址") },
                placeholder = { Text("http://192.168.1.10:8000") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppRadius.btn),
                enabled = !state.busy
            )
            Spacer(Modifier.height(AppSpacing.sm))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("演示口令") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppRadius.btn),
                enabled = !state.busy,
                visualTransformation = PasswordVisualTransformation()
            )
            Spacer(Modifier.height(AppSpacing.sm))
            Text(
                "稿件会上传到团队服务端，AI 检查用服务端的模型跑；地址只记在这台设备上。",
                style = AppType.cardLabel,
                color = AppColors.InkFaint
            )
        } else {
            Text(
                "内置样例，不联网也能走完整套流程：导入 Word → AI 检查 → 送审 → 送下一审 → 签发 → 导出。",
                style = AppType.cardLabel,
                color = AppColors.InkFaint
            )
        }

        Spacer(Modifier.height(AppSpacing.xxl))
        Button(
            onClick = { enter() },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .alpha(if (state.busy) AppMotion.disabledAlpha else 1f),
            shape = RoundedCornerShape(AppRadius.btn),
            colors = ButtonDefaults.buttonColors(
                containerColor = AppColors.Primary,
                contentColor = Color.White
            )
        ) {
            Text("进入工作台", style = MaterialTheme.typography.labelLarge)
        }
        if (missingConfig) {
            Spacer(Modifier.height(AppSpacing.sm))
            Text(
                "还差一项：服务地址和演示口令都填上，按钮才连得上后端（现在按下去只会提示这一句）。",
                style = AppType.cardLabel,
                color = AppColors.Warn
            )
        }

        Spacer(Modifier.height(36.dp))
        Hairline()
        Spacer(Modifier.height(AppSpacing.lg))
        Text(
            "稿件、批注与检查结论都留在编辑部自己的服务器上，不进第三方模型，也不外发。",
            style = AppType.cardLabel,
            color = AppColors.InkFaint
        )
        Spacer(Modifier.height(40.dp))
    }
}
