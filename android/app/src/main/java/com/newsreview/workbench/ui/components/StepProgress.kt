package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.flow.ReviewFlow
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion

/**
 * 初审 → 复审 → 签发 的进度条。
 * 绿色=已通过，蓝色=当前停留，灰色=还没走到。被退回时当前环节会重新变回蓝色。
 *
 * 动效：环节通过时圆点变绿、对勾弹出来、连线从左往右长出来；
 * 退回时这些动画倒着放，所以"稿子被退回到哪一级"是看得见的。
 */
@Composable
fun StepProgress(
    currentStep: ReviewStep?,
    passedSteps: Set<ReviewStep>,
    status: ArticleStatus,
    modifier: Modifier = Modifier
) {
    val finished = status == ArticleStatus.SIGNED || status == ArticleStatus.PUBLISHED
    Row(
        modifier = modifier
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ReviewFlow.order.forEachIndexed { index, step ->
            val done = finished || step in passedSteps
            val active = !done && currentStep == step
            val dotColor by animateColorAsState(
                targetValue = when {
                    done -> AppColors.Success
                    active -> AppColors.Primary
                    else -> AppColors.Line
                },
                animationSpec = tween(AppMotion.fast),
                label = "stepDot"
            )
            val labelColor by animateColorAsState(
                targetValue = if (done || active) AppColors.Ink else AppColors.InkSoft,
                animationSpec = tween(AppMotion.fast),
                label = "stepLabel"
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StepDot(done = done, active = active, index = index, color = dotColor)
                Text(
                    step.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor
                )
            }
            if (index < ReviewFlow.order.size - 1) {
                // 连线：底下永远有一条灰轨，通过时绿色从左边长到右边。
                val grow by animateFloatAsState(
                    targetValue = if (finished || ReviewFlow.order[index] in passedSteps) 1f else 0f,
                    animationSpec = tween(AppMotion.slow, easing = AppMotion.decelerate),
                    label = "stepLine"
                )
                Box(
                    Modifier
                        .padding(bottom = 16.dp)
                        .width(24.dp)
                        .height(2.dp)
                ) {
                    Box(Modifier.fillMaxSize().background(AppColors.Line))
                    Box(
                        Modifier
                            .width((24f * grow).dp)
                            .height(2.dp)
                            .background(AppColors.Success)
                    )
                }
            }
        }
    }
}

/**
 * 单个环节圆点。抽成独立函数不是为了复用，是因为直接写在 Column 里时
 * AnimatedVisibility 会被解析成 ColumnScope 的重载而编译不过。
 */
@Composable
private fun StepDot(done: Boolean, active: Boolean, index: Int, color: Color) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        // 对勾和序号都留着，靠动画互切，避免切换瞬间闪出一帧空白。
        AnimatedVisibility(
            visible = done,
            enter = fadeIn(tween(AppMotion.fast)) + scaleIn(tween(AppMotion.fast), initialScale = 0.4f),
            exit = fadeOut(tween(AppMotion.instant)) + scaleOut(tween(AppMotion.instant))
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
        AnimatedVisibility(
            visible = !done,
            enter = fadeIn(tween(AppMotion.fast)),
            exit = fadeOut(tween(AppMotion.instant))
        ) {
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = if (active) Color.White else AppColors.InkSoft,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
