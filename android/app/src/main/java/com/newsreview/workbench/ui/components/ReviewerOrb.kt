package com.newsreview.workbench.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.ui.theme.AppColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 「小审」的五种情绪/工作状态：
 * - IDLE：轻盈呼吸 + 偶尔眨眼 + 轻微悬浮，耳旁夹着小红校对笔
 * - SCANNING：专注巡视 + 面罩青紫扫描光束 + 天线脉冲 + 小放大镜微动
 * - ALERT：机灵歪头 + 专注大眼 + 琥珀/红警示天线灯
 * - SUCCESS：开心 ^ ^ 笑眼 + 淡粉腮红 + 轻快小跳 + 四周极简星光
 * - ERROR：温和安抚态（斜杠困惑眼 + 轻摆）
 */
enum class MascotMood {
    IDLE,
    SCANNING,
    ALERT,
    SUCCESS,
    ERROR
}

/**
 * 原创 AI 校对小搭档「小审」（参考 Claude Code 极简小机器人的神韵，纯矢量 Canvas 自适应绘制）。
 *
 * 设计亮点：
 * 1. 圆角方盒机身 + 顶部信号天线 + 深邃电子面罩屏 + 右耳旁极简红笔/放大镜配件，克制高级不幼稚；
 * 2. 所有坐标基于画布宽高归一化，28dp 图标到 96dp 主舞台同样锐利；
 * 3. 状态切换自带差异化微动效，让 AI 检查与结果反馈有温度、有记忆点。
 */
@Composable
fun XiaoShenMascot(
    mood: MascotMood = MascotMood.IDLE,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "xiaoshen")

    // 主循环时钟（0f..1f），用于呼吸、眨眼、扫描、庆祝弹跳
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mood) {
                    MascotMood.SCANNING -> 1600
                    MascotMood.SUCCESS -> 1400
                    MascotMood.ALERT -> 1800
                    MascotMood.ERROR -> 2200
                    MascotMood.IDLE -> 3600
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    // 呼吸/弹跳偏移
    val breathWave = sin(phase * 2f * PI.toFloat())
    val bobDp = when (mood) {
        MascotMood.IDLE -> breathWave * 1.2f
        MascotMood.SCANNING -> sin(phase * 4f * PI.toFloat()) * 1.0f
        MascotMood.ALERT -> breathWave * 0.8f
        MascotMood.SUCCESS -> -kotlin.math.abs(sin(phase * 2f * PI.toFloat())) * 3.2f
        MascotMood.ERROR -> 0f
    }
    val tiltDeg = when (mood) {
        MascotMood.IDLE -> breathWave * 1.5f
        MascotMood.SCANNING -> sin(phase * 2f * PI.toFloat()) * 3.5f
        MascotMood.ALERT -> -5.5f + breathWave * 1.5f
        MascotMood.SUCCESS -> sin(phase * 2f * PI.toFloat()) * 5.0f
        MascotMood.ERROR -> sin(phase * 2f * PI.toFloat()) * 4.0f
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                translationY = bobDp * density
                rotationZ = tiltDeg
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // 1. 底部柔和悬浮影（克制，不抢眼）
            val shadowScale = when (mood) {
                MascotMood.SUCCESS -> 0.82f + 0.14f * (1f - kotlin.math.abs(sin(phase * 2f * PI.toFloat())))
                else -> 0.92f + 0.06f * (-breathWave)
            }
            drawOval(
                color = AppColors.Ai.copy(alpha = 0.14f),
                topLeft = Offset(w * (0.5f - 0.28f * shadowScale), h * 0.89f),
                size = Size(w * 0.56f * shadowScale, h * 0.08f)
            )

            // 2. 顶部信号天线
            val antennaTip = Offset(w * 0.50f, h * 0.11f)
            val antennaBase = Offset(w * 0.50f, h * 0.24f)
            drawLine(
                color = AppColors.AiDeep,
                start = antennaBase,
                end = antennaTip,
                strokeWidth = w * 0.048f,
                cap = StrokeCap.Round
            )
            // 天线球颜色随状态变化
            val orbColor = when (mood) {
                MascotMood.SCANNING -> AppColors.AiScanBeam
                MascotMood.ALERT -> AppColors.Warn
                MascotMood.SUCCESS -> AppColors.Success
                MascotMood.ERROR -> AppColors.Danger
                MascotMood.IDLE -> AppColors.AiGlow
            }
            // 扫描/警告/庆祝时的脉冲光环
            if (mood == MascotMood.SCANNING || mood == MascotMood.ALERT || mood == MascotMood.SUCCESS) {
                val pulse = phase
                val ringRadius = w * (0.055f + 0.095f * pulse)
                drawCircle(
                    color = orbColor.copy(alpha = (1f - pulse) * 0.55f),
                    radius = ringRadius,
                    center = antennaTip,
                    style = Stroke(width = w * 0.022f)
                )
            }
            drawCircle(
                color = orbColor,
                radius = w * 0.055f,
                center = antennaTip
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.7f),
                radius = w * 0.02f,
                center = Offset(antennaTip.x - w * 0.015f, antennaTip.y - h * 0.015f)
            )

            // 3. 左右小耳麦凸起
            val earWidth = w * 0.075f
            val earHeight = h * 0.18f
            val earY = h * 0.44f
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.09f, earY),
                size = Size(earWidth, earHeight),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
            )
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.835f, earY),
                size = Size(earWidth, earHeight),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
            )

            // 4. 小脚（Claude Code 风格两只俏皮短脚）
            val footOffset = if (mood == MascotMood.SUCCESS) sin(phase * 4f * PI.toFloat()) * h * 0.025f else 0f
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.30f, h * 0.78f + footOffset),
                size = Size(w * 0.13f, h * 0.095f),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
            )
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.57f, h * 0.78f - footOffset),
                size = Size(w * 0.13f, h * 0.095f),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
            )

            // 5. 圆角方盒机身（轻微上亮下沉的细腻体积感）
            val bodyLeft = w * 0.14f
            val bodyTop = h * 0.22f
            val bodyW = w * 0.72f
            val bodyH = h * 0.60f
            val bodyRadius = w * 0.18f
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(AppColors.Ai, AppColors.AiDeep),
                    startY = bodyTop,
                    endY = bodyTop + bodyH
                ),
                topLeft = Offset(bodyLeft, bodyTop),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(bodyRadius, bodyRadius)
            )
            // 顶部额头精致高光条
            drawRoundRect(
                color = AppColors.AiGlow.copy(alpha = 0.42f),
                topLeft = Offset(w * 0.26f, h * 0.255f),
                size = Size(w * 0.32f, h * 0.045f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
            )

            // 6. 深色电子面罩屏（高级感的核心）
            val visorLeft = w * 0.21f
            val visorTop = h * 0.33f
            val visorW = w * 0.58f
            val visorH = h * 0.38f
            val visorRadius = w * 0.11f
            drawRoundRect(
                color = AppColors.AiVisor,
                topLeft = Offset(visorLeft, visorTop),
                size = Size(visorW, visorH),
                cornerRadius = CornerRadius(visorRadius, visorRadius)
            )

            // 7. 面罩内的表情与扫描动效
            drawFaceExpression(
                mood = mood,
                phase = phase,
                visorLeft = visorLeft,
                visorTop = visorTop,
                visorW = visorW,
                visorH = visorH,
                w = w
            )

            // 8. 右耳旁极简小红校对笔（IDLE/ALERT/SUCCESS）或小放大镜（SCANNING）
            if (mood == MascotMood.SCANNING) {
                drawScanningLoupe(w = w, h = h, phase = phase)
            } else {
                drawEditorRedPen(w = w, h = h, mood = mood)
            }

            // 9. SUCCESS 庆祝星光
            if (mood == MascotMood.SUCCESS) {
                drawCelebrationSparkles(w = w, h = h, phase = phase)
            }
        }
    }
}

private fun DrawScope.drawFaceExpression(
    mood: MascotMood,
    phase: Float,
    visorLeft: Float,
    visorTop: Float,
    visorW: Float,
    visorH: Float,
    w: Float
) {
    val leftEyeX = visorLeft + visorW * 0.30f
    val rightEyeX = visorLeft + visorW * 0.70f
    val eyeY = visorTop + visorH * 0.45f
    val mouthCenterX = visorLeft + visorW * 0.50f
    val mouthY = visorTop + visorH * 0.73f

    when (mood) {
        MascotMood.IDLE -> {
            // 每周期约 88%-94% 瞬间自然眨眼
            val blinking = phase in 0.88f..0.94f
            // 偶尔轻微左右环顾
            val gazeX = sin(phase * 2f * PI.toFloat()) * visorW * 0.03f
            val eyeColor = Color.White
            if (blinking) {
                listOf(leftEyeX, rightEyeX).forEach { cx ->
                    drawLine(
                        color = eyeColor,
                        start = Offset(cx - visorW * 0.075f, eyeY),
                        end = Offset(cx + visorW * 0.075f, eyeY),
                        strokeWidth = w * 0.032f,
                        cap = StrokeCap.Round
                    )
                }
            } else {
                listOf(leftEyeX, rightEyeX).forEach { cx ->
                    drawRoundRect(
                        color = eyeColor,
                        topLeft = Offset(cx - visorW * 0.068f + gazeX, eyeY - visorH * 0.16f),
                        size = Size(visorW * 0.136f, visorH * 0.32f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                    )
                    // 眼神高光点
                    drawCircle(
                        color = AppColors.AiScanBeam.copy(alpha = 0.85f),
                        radius = w * 0.015f,
                        center = Offset(cx - visorW * 0.02f + gazeX, eyeY - visorH * 0.06f)
                    )
                }
            }
            // 柔和微笑弧
            val smile = Path().apply {
                moveTo(mouthCenterX - visorW * 0.11f, mouthY - visorH * 0.03f)
                quadraticTo(mouthCenterX, mouthY + visorH * 0.11f, mouthCenterX + visorW * 0.11f, mouthY - visorH * 0.03f)
            }
            drawPath(smile, Color.White.copy(alpha = 0.92f), style = Stroke(width = w * 0.028f, cap = StrokeCap.Round))
        }

        MascotMood.SCANNING -> {
            // 青紫色扫描光束在面罩内上下往复
            val scanPos = 0.15f + 0.70f * (0.5f - 0.5f * cos(phase * 2f * PI.toFloat()))
            val beamY = visorTop + visorH * scanPos
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        AppColors.AiScanBeam.copy(alpha = 0.28f),
                        Color.Transparent
                    ),
                    startY = beamY - visorH * 0.18f,
                    endY = beamY + visorH * 0.18f
                ),
                topLeft = Offset(visorLeft + w * 0.02f, (beamY - visorH * 0.18f).coerceAtLeast(visorTop)),
                size = Size(visorW - w * 0.04f, (visorH * 0.36f).coerceAtMost(visorH))
            )
            drawLine(
                color = AppColors.AiScanBeam,
                start = Offset(visorLeft + w * 0.03f, beamY),
                end = Offset(visorLeft + visorW - w * 0.03f, beamY),
                strokeWidth = w * 0.022f,
                cap = StrokeCap.Round
            )
            // 专注左右巡视的横向扫描眼
            val lookX = sin(phase * 4f * PI.toFloat()) * visorW * 0.07f
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                drawRoundRect(
                    color = AppColors.AiScanBeam,
                    topLeft = Offset(cx - visorW * 0.08f + lookX, eyeY - visorH * 0.09f),
                    size = Size(visorW * 0.16f, visorH * 0.18f),
                    cornerRadius = CornerRadius(w * 0.035f, w * 0.035f)
                )
            }
            // 认真抿嘴（短横线）
            drawLine(
                color = Color.White.copy(alpha = 0.85f),
                start = Offset(mouthCenterX - visorW * 0.08f, mouthY),
                end = Offset(mouthCenterX + visorW * 0.08f, mouthY),
                strokeWidth = w * 0.026f,
                cap = StrokeCap.Round
            )
        }

        MascotMood.ALERT -> {
            // 机灵提醒：左眼略大 + 右眼挑眉弧 + 认真小圆嘴
            drawCircle(
                color = Color(0xFFFFD166),
                radius = visorW * 0.082f,
                center = Offset(leftEyeX, eyeY)
            )
            drawCircle(
                color = AppColors.AiVisor,
                radius = visorW * 0.032f,
                center = Offset(leftEyeX + visorW * 0.018f, eyeY)
            )
            drawCircle(
                color = Color(0xFFFFD166),
                radius = visorW * 0.068f,
                center = Offset(rightEyeX, eyeY + visorH * 0.02f)
            )
            drawCircle(
                color = AppColors.AiVisor,
                radius = visorW * 0.026f,
                center = Offset(rightEyeX + visorW * 0.015f, eyeY + visorH * 0.02f)
            )
            // 挑起的小眉毛
            drawLine(
                color = Color(0xFFFFD166),
                start = Offset(rightEyeX - visorW * 0.08f, eyeY - visorH * 0.22f),
                end = Offset(rightEyeX + visorW * 0.08f, eyeY - visorH * 0.14f),
                strokeWidth = w * 0.026f,
                cap = StrokeCap.Round
            )
            // 小惊讶圆嘴
            drawCircle(
                color = Color.White,
                radius = visorW * 0.05f,
                center = Offset(mouthCenterX, mouthY),
                style = Stroke(width = w * 0.026f)
            )
        }

        MascotMood.SUCCESS -> {
            // 开心 ^ ^ 笑眼
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                val arch = Path().apply {
                    moveTo(cx - visorW * 0.095f, eyeY + visorH * 0.05f)
                    quadraticTo(cx, eyeY - visorH * 0.17f, cx + visorW * 0.095f, eyeY + visorH * 0.05f)
                }
                drawPath(arch, Color(0xFF6EE7B7), style = Stroke(width = w * 0.034f, cap = StrokeCap.Round))
            }
            // 两点温柔腮红
            drawOval(
                color = AppColors.AiBlush.copy(alpha = 0.65f),
                topLeft = Offset(visorLeft + visorW * 0.09f, eyeY + visorH * 0.12f),
                size = Size(visorW * 0.13f, visorH * 0.12f)
            )
            drawOval(
                color = AppColors.AiBlush.copy(alpha = 0.65f),
                topLeft = Offset(visorLeft + visorW * 0.78f, eyeY + visorH * 0.12f),
                size = Size(visorW * 0.13f, visorH * 0.12f)
            )
            // 灿烂大微笑
            val happyMouth = Path().apply {
                moveTo(mouthCenterX - visorW * 0.13f, mouthY - visorH * 0.04f)
                quadraticTo(mouthCenterX, mouthY + visorH * 0.16f, mouthCenterX + visorW * 0.13f, mouthY - visorH * 0.04f)
            }
            drawPath(happyMouth, Color.White, style = Stroke(width = w * 0.03f, cap = StrokeCap.Round))
        }

        MascotMood.ERROR -> {
            // 温和困惑小叉眼
            val r = visorW * 0.065f
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                drawLine(Color(0xFFFCA5A5), Offset(cx - r, eyeY - r), Offset(cx + r, eyeY + r), w * 0.028f, StrokeCap.Round)
                drawLine(Color(0xFFFCA5A5), Offset(cx + r, eyeY - r), Offset(cx - r, eyeY + r), w * 0.028f, StrokeCap.Round)
            }
            // 小波浪嘴
            val wavy = Path().apply {
                moveTo(mouthCenterX - visorW * 0.12f, mouthY)
                quadraticTo(mouthCenterX - visorW * 0.04f, mouthY - visorH * 0.09f, mouthCenterX, mouthY)
                quadraticTo(mouthCenterX + visorW * 0.04f, mouthY + visorH * 0.09f, mouthCenterX + visorW * 0.12f, mouthY)
            }
            drawPath(wavy, Color.White.copy(alpha = 0.85f), style = Stroke(width = w * 0.026f, cap = StrokeCap.Round))
        }
    }
}

/** 夹在小审右耳旁的极简小红校对笔，象征中文编审的红笔校对文化。 */
private fun DrawScope.drawEditorRedPen(w: Float, h: Float, mood: MascotMood) {
    val pivot = Offset(w * 0.86f, h * 0.36f)
    rotate(degrees = if (mood == MascotMood.ALERT) 28f else 22f, pivot = pivot) {
        // 笔杆
        drawRoundRect(
            color = AppColors.AiPenRed,
            topLeft = Offset(w * 0.82f, h * 0.19f),
            size = Size(w * 0.082f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
        )
        // 金属笔环
        drawRect(
            color = Color(0xFFFDE68A),
            topLeft = Offset(w * 0.82f, h * 0.25f),
            size = Size(w * 0.082f, h * 0.035f)
        )
        // 笔尖三角
        val tip = Path().apply {
            moveTo(w * 0.82f, h * 0.46f)
            lineTo(w * 0.902f, h * 0.46f)
            lineTo(w * 0.861f, h * 0.54f)
            close()
        }
        drawPath(tip, Color(0xFFFDE68A))
        val nib = Path().apply {
            moveTo(w * 0.845f, h * 0.51f)
            lineTo(w * 0.877f, h * 0.51f)
            lineTo(w * 0.861f, h * 0.545f)
            close()
        }
        drawPath(nib, AppColors.AiPenRed)
    }
}

/** 扫描态右侧灵动小放大镜。 */
private fun DrawScope.drawScanningLoupe(w: Float, h: Float, phase: Float) {
    val dx = sin(phase * 2f * PI.toFloat()) * w * 0.04f
    val dy = cos(phase * 2f * PI.toFloat()) * h * 0.03f
    val center = Offset(w * 0.81f + dx, h * 0.66f + dy)
    val radius = w * 0.115f
    // 手柄
    drawLine(
        color = AppColors.AiGold,
        start = Offset(center.x + radius * 0.72f, center.y + radius * 0.72f),
        end = Offset(center.x + radius * 1.45f, center.y + radius * 1.45f),
        strokeWidth = w * 0.048f,
        cap = StrokeCap.Round
    )
    // 镜片浅青底
    drawCircle(
        color = AppColors.AiScanBeam.copy(alpha = 0.28f),
        radius = radius,
        center = center
    )
    // 镜框
    drawCircle(
        color = AppColors.AiGold,
        radius = radius,
        center = center,
        style = Stroke(width = w * 0.036f, join = StrokeJoin.Round)
    )
    // 镜片反光
    drawLine(
        color = Color.White.copy(alpha = 0.85f),
        start = Offset(center.x - radius * 0.45f, center.y - radius * 0.25f),
        end = Offset(center.x - radius * 0.15f, center.y - radius * 0.55f),
        strokeWidth = w * 0.022f,
        cap = StrokeCap.Round
    )
}

/** 庆祝态四周极简星光闪烁。 */
private fun DrawScope.drawCelebrationSparkles(w: Float, h: Float, phase: Float) {
    val stars = listOf(
        Triple(0.10f, 0.18f, AppColors.AiGold),
        Triple(0.89f, 0.16f, AppColors.Success),
        Triple(0.08f, 0.72f, AppColors.AiGlow)
    )
    stars.forEachIndexed { idx, (fx, fy, color) ->
        val local = (phase + idx * 0.33f) % 1f
        val alpha = sin(local * PI.toFloat()).coerceIn(0f, 1f)
        val r = w * (0.042f + 0.025f * alpha)
        val cx = w * fx
        val cy = h * fy
        val star = Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx, cy, cx + r, cy)
            quadraticTo(cx, cy, cx, cy + r)
            quadraticTo(cx, cy, cx - r, cy)
            quadraticTo(cx, cy, cx, cy - r)
            close()
        }
        drawPath(star, color.copy(alpha = 0.3f + 0.7f * alpha))
    }
}

/** 兼容旧调用点：默认以 IDLE 态渲染小审。 */
@Composable
fun ReviewerOrb(
    size: Dp = 40.dp,
    mood: MascotMood = MascotMood.IDLE,
    modifier: Modifier = Modifier
) {
    XiaoShenMascot(mood = mood, size = size, modifier = modifier)
}
