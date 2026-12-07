package com.newsreview.workbench.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius

/**
 * 「小审」的形象：紫色圆角方块 + 两点眼 + 弧线嘴，2s 呼吸一次（幅度很小，别抢注意力）。
 *
 * 登录页和工作台用的是同一枚，所以放在 components 里，不再各画一份 ——
 * 同一个 AI 在哪儿都得是同一张脸。
 */
@Composable
fun ReviewerOrb(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "reviewerBreath")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = AppMotion.standard),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )
    val lift by transition.animateFloat(
        initialValue = 0f,
        targetValue = -2f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = AppMotion.standard),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbLift"
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = lift
            }
            .background(AppColors.Ai, RoundedCornerShape(AppRadius.chip))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val eye = w * 0.048f
            val eyeY = h * 0.40f
            drawCircle(Color.White, eye, Offset(w * 0.34f, eyeY))
            drawCircle(Color.White, eye, Offset(w * 0.66f, eyeY))
            val mouth = Path().apply {
                moveTo(w * 0.30f, h * 0.56f)
                quadraticBezierTo(w * 0.50f, h * 0.78f, w * 0.70f, h * 0.56f)
            }
            drawPath(mouth, Color.White, style = Stroke(width = w * 0.075f, cap = StrokeCap.Round))
        }
    }
}
