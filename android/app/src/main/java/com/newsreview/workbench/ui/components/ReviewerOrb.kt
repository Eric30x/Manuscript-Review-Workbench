package com.newsreview.workbench.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.ui.theme.AppColors

/**
 * 「小审」—— AI 形象，逐像素对照 Figma v3（file GsfisXq06eVbZBHjBA6a8k，规范页 node 32:67 那一组 / P1 node 34:56）。
 *
 * 下面每个数字都是从 96px 原稿量出来的**比例**，所以 34dp 的头像和 96dp 的头像长得一模一样：
 *  - 头：方圆，圆角 = 边长 27%（在 96px 原稿上量的：首行首个不透明像素落在 0.2708）。
 *  - 额头高光：#9279FB 的**纯色**椭圆，心 (0.340, 0.250)、半径 (0.187, 0.113)。原稿是硬边平涂，不是白色渐变。
 *  - 眼：白色**竖椭圆**（宽 0.102、高 0.136），心在 (0.313, 0.4205) 与 (0.631, 0.4205)。
 *  - 瞳：#3B2A7A 的竖椭圆，与眼同高、比眼球中线左 0.003 —— 小审是"看着你"，不是瞪着。
 *  - 嘴：白色细弧，从 (0.372,0.600) 经 (0.4465,0.682) 到 (0.521,0.600)，线宽 0.028。
 *
 * 呼吸：2s 一个来回，缩放 1 → 1.04 → 1，ease-in-out，无回弹。
 */
@Composable
fun ReviewerOrb(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "reviewerBreath")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(AppColors.Ai, RoundedCornerShape(size * 0.27f))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // 椭圆统一走 drawOval：给中心点和两个半径（都按比例），不缩放画布。
            fun oval(cx: Float, cy: Float, rx: Float, ry: Float, color: Color) {
                drawOval(
                    color = color,
                    topLeft = Offset((cx - rx) * w, (cy - ry) * h),
                    size = Size(rx * 2f * w, ry * 2f * h)
                )
            }

            // 额头高光：一块硬边的浅紫椭圆，压在上半个头的左上。
            oval(0.340f, 0.250f, 0.187f, 0.113f, AppColors.AiSheen)

            // 眼睛：先白眼球，再与它同心的深紫瞳孔。
            listOf(0.313f to 0.3097f, 0.631f to 0.6278f).forEach { (eyeCx, pupilCx) ->
                oval(eyeCx, 0.4205f, 0.0511f, 0.0682f, Color.White)
                oval(pupilCx, 0.4205f, 0.0256f, 0.0341f, AppColors.AiPupil)
            }

            // 嘴：一道很浅的白色弧，圆头收尾。
            val mouth = Path().apply {
                moveTo(w * 0.362f, h * 0.598f)
                quadraticBezierTo(w * 0.4465f, h * 0.680f, w * 0.531f, h * 0.598f)
            }
            drawPath(mouth, Color.White, style = Stroke(width = w * 0.028f, cap = StrokeCap.Round))
        }
    }
}
