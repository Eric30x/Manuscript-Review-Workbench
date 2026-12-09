package com.newsreview.workbench.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.newsreview.workbench.ui.theme.AppMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 「小墨」的五种情绪/工作状态（保留完整状态体系，状态切换丝滑缓动衔接）：
 * - IDLE：亲和可爱的待机态 —— 圆润大眼高光 + 温柔腮红 + 轻柔悬浮呼吸 + 不定期单眨/俏皮双眨 + 偶尔好奇微歪头
 * - SCANNING：专注巡视 + 面罩青紫扫描光束 + 天线脉冲 + 灵动小放大镜
 * - ALERT：机灵提醒 + 标志性圆瞪好奇眼 + 俏皮挑眉 + 可爱小圆嘴 + 金琥珀天线灯
 * - SUCCESS：开心 ^ ^ 笑眼 + 粉嫩腮红 + 轻快弹跳 + 四周星光
 * - ERROR：温和安抚态（柔和小叉眼 + 轻摆）
 */
enum class MascotMood {
    IDLE,
    SCANNING,
    ALERT,
    SUCCESS,
    ERROR
}

/**
 * 墨核原创 AI 审稿副驾驶形象「小墨」（纯矢量 Canvas 绘制，24dp 迷你陪伴到 120dp 首页大舞台同样锐利）。
 */
@Composable
fun XiaoMoMascot(
    mood: MascotMood = MascotMood.IDLE,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "xiaomo")

    // 7.2 秒有机大周期，支撑待机态自然单眨、俏皮双眨、呼吸与偶尔歪头好奇等不刻板微动作
    val idleCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "idleCycle"
    )

    // 活跃状态周期（扫描 / 提醒 / 庆祝 / 错误）
    val activePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1750, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "activePhase"
    )

    // 状态切换时的微弹跳过渡（丝滑衔接不生硬）
    var popTarget by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(mood) {
        popTarget = 1.07f
        delay(150)
        popTarget = 1f
    }
    val transitionScale by animateFloatAsState(
        targetValue = popTarget,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "moodScale"
    )

    // 基础歪头角平滑插值（各状态间丝滑过渡）
    val targetBaseTilt = when (mood) {
        MascotMood.ALERT -> -5.2f
        MascotMood.IDLE -> 0f
        MascotMood.SCANNING -> 0f
        MascotMood.SUCCESS -> 0f
        MascotMood.ERROR -> 0f
    }
    val smoothBaseTilt by animateFloatAsState(
        targetValue = targetBaseTilt,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "baseTilt"
    )

    // 天线光球色平滑渐变
    val targetOrbColor = when (mood) {
        MascotMood.SCANNING -> AppColors.AiScanBeam
        MascotMood.ALERT -> AppColors.AiGold
        MascotMood.SUCCESS -> AppColors.Success
        MascotMood.ERROR -> AppColors.Danger
        MascotMood.IDLE -> AppColors.AiGold
    }
    val smoothOrbColor by animateColorAsState(
        targetValue = targetOrbColor,
        animationSpec = tween(AppMotion.medium),
        label = "orbColor"
    )

    // 待机好奇歪头包络（在 0.36..0.58 之间平滑抬起再回正）
    val curiousEnvelope = if (mood == MascotMood.IDLE && idleCycle in 0.36f..0.58f) {
        sin(((idleCycle - 0.36f) / 0.22f) * PI.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val breathWave = sin(idleCycle * 4f * PI.toFloat())
    val bobDp = when (mood) {
        MascotMood.IDLE -> breathWave * 1.6f - curiousEnvelope * 0.9f
        MascotMood.SCANNING -> sin(activePhase * 4f * PI.toFloat()) * 1.1f
        MascotMood.ALERT -> sin(activePhase * 2f * PI.toFloat()) * 1.1f
        MascotMood.SUCCESS -> -abs(sin(activePhase * 2f * PI.toFloat())) * 3.4f
        MascotMood.ERROR -> sin(activePhase * 2f * PI.toFloat()) * 0.5f
    }

    val dynamicTilt = when (mood) {
        MascotMood.IDLE -> breathWave * 1.2f - curiousEnvelope * 5.8f
        MascotMood.SCANNING -> sin(activePhase * 2f * PI.toFloat()) * 3.2f
        MascotMood.ALERT -> sin(activePhase * 2f * PI.toFloat()) * 1.8f
        MascotMood.SUCCESS -> sin(activePhase * 2f * PI.toFloat()) * 4.8f
        MascotMood.ERROR -> sin(activePhase * 2f * PI.toFloat()) * 3.6f
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                translationY = bobDp * density
                rotationZ = smoothBaseTilt + dynamicTilt
                scaleX = transitionScale
                scaleY = transitionScale
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // 1. 底部柔和悬浮影
            val shadowScale = when (mood) {
                MascotMood.SUCCESS -> 0.80f + 0.16f * (1f - abs(sin(activePhase * 2f * PI.toFloat())))
                else -> 0.92f + 0.06f * (-breathWave)
            }
            drawOval(
                color = AppColors.Ai.copy(alpha = 0.13f),
                topLeft = Offset(w * (0.5f - 0.29f * shadowScale), h * 0.89f),
                size = Size(w * 0.58f * shadowScale, h * 0.08f)
            )

            // 2. 顶部信号天线 + 柔和金/语义光球
            val antennaTip = Offset(w * 0.50f, h * 0.115f)
            val antennaBase = Offset(w * 0.50f, h * 0.245f)
            drawLine(
                color = AppColors.AiDeep,
                start = antennaBase,
                end = antennaTip,
                strokeWidth = w * 0.050f,
                cap = StrokeCap.Round
            )

            // 柔和外圈光晕（待机轻呼吸，扫描/提醒/成功脉冲扩散）
            if (mood == MascotMood.SCANNING || mood == MascotMood.ALERT || mood == MascotMood.SUCCESS) {
                val ringRadius = w * (0.062f + 0.088f * activePhase)
                drawCircle(
                    color = smoothOrbColor.copy(alpha = (1f - activePhase) * 0.50f),
                    radius = ringRadius,
                    center = antennaTip,
                    style = Stroke(width = w * 0.022f)
                )
            } else if (mood == MascotMood.IDLE) {
                val glowAlpha = 0.18f + 0.14f * (0.5f + 0.5f * breathWave)
                drawCircle(
                    color = smoothOrbColor.copy(alpha = glowAlpha),
                    radius = w * 0.095f,
                    center = antennaTip
                )
            }

            drawCircle(
                color = smoothOrbColor,
                radius = w * 0.064f,
                center = antennaTip
            )
            // 晶莹高光点
            drawCircle(
                color = Color.White.copy(alpha = 0.82f),
                radius = w * 0.022f,
                center = Offset(antennaTip.x - w * 0.018f, antennaTip.y - h * 0.018f)
            )

            // 3. 圆润可爱小耳麦
            val earWidth = w * 0.082f
            val earHeight = h * 0.19f
            val earY = h * 0.43f
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.075f, earY),
                size = Size(earWidth, earHeight),
                cornerRadius = CornerRadius(w * 0.045f, w * 0.045f)
            )
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.843f, earY),
                size = Size(earWidth, earHeight),
                cornerRadius = CornerRadius(w * 0.045f, w * 0.045f)
            )

            // 4. 俏皮短圆小脚
            val footOffset = if (mood == MascotMood.SUCCESS) sin(activePhase * 4f * PI.toFloat()) * h * 0.026f else 0f
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.285f, h * 0.775f + footOffset),
                size = Size(w * 0.145f, h * 0.105f),
                cornerRadius = CornerRadius(w * 0.055f, w * 0.055f)
            )
            drawRoundRect(
                color = AppColors.AiDeep,
                topLeft = Offset(w * 0.57f, h * 0.775f - footOffset),
                size = Size(w * 0.145f, h * 0.105f),
                cornerRadius = CornerRadius(w * 0.055f, w * 0.055f)
            )

            // 5. 圆润饱满方盒机身（软糯高级的紫罗兰渐变）
            val bodyLeft = w * 0.13f
            val bodyTop = h * 0.22f
            val bodyW = w * 0.74f
            val bodyH = h * 0.60f
            val bodyRadius = w * 0.21f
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
            // 额头柔和高光条
            drawRoundRect(
                color = AppColors.AiGlow.copy(alpha = 0.44f),
                topLeft = Offset(w * 0.26f, h * 0.258f),
                size = Size(w * 0.30f, h * 0.042f),
                cornerRadius = CornerRadius(w * 0.025f, w * 0.025f)
            )

            // 6. 深邃圆角电子面罩屏
            val visorLeft = w * 0.20f
            val visorTop = h * 0.325f
            val visorW = w * 0.60f
            val visorH = h * 0.39f
            val visorRadius = w * 0.13f
            drawRoundRect(
                color = AppColors.AiVisor,
                topLeft = Offset(visorLeft, visorTop),
                size = Size(visorW, visorH),
                cornerRadius = CornerRadius(visorRadius, visorRadius)
            )

            // 7. 面罩表情与微动效
            drawXiaoMoExpression(
                mood = mood,
                idleCycle = idleCycle,
                activePhase = activePhase,
                curiousEnvelope = curiousEnvelope,
                visorLeft = visorLeft,
                visorTop = visorTop,
                visorW = visorW,
                visorH = visorH,
                w = w
            )

            // 8. 右耳旁小红校对笔（随好奇歪头微晃）或扫描小放大镜
            if (mood == MascotMood.SCANNING) {
                drawScanningLoupe(w = w, h = h, phase = activePhase)
            } else {
                drawEditorRedPen(w = w, h = h, mood = mood, curiousEnvelope = curiousEnvelope)
            }

            // 9. SUCCESS 庆祝星光
            if (mood == MascotMood.SUCCESS) {
                drawCelebrationSparkles(w = w, h = h, phase = activePhase)
            }
        }
    }
}

private fun DrawScope.drawXiaoMoExpression(
    mood: MascotMood,
    idleCycle: Float,
    activePhase: Float,
    curiousEnvelope: Float,
    visorLeft: Float,
    visorTop: Float,
    visorW: Float,
    visorH: Float,
    w: Float
) {
    val leftEyeX = visorLeft + visorW * 0.30f
    val rightEyeX = visorLeft + visorW * 0.70f
    val eyeY = visorTop + visorH * 0.44f
    val mouthCenterX = visorLeft + visorW * 0.50f
    val mouthY = visorTop + visorH * 0.73f

    when (mood) {
        MascotMood.IDLE -> {
            // 不定期自然眨眼（0.21..0.245）+ 俏皮快速双眨（0.69..0.715 & 0.73..0.755）
            val blinking = (idleCycle in 0.21f..0.245f) ||
                (idleCycle in 0.69f..0.715f) ||
                (idleCycle in 0.73f..0.755f)
            // 好奇歪头时眼球微偏、轻盈灵动
            val gazeX = curiousEnvelope * visorW * 0.048f + sin(idleCycle * 2f * PI.toFloat()) * visorW * 0.018f
            val gazeY = -curiousEnvelope * visorH * 0.025f
            val warmGoldEye = Color(0xFFFFE082)

            if (blinking) {
                // 弯弯的可爱闭眼小弧线（比生硬横线更有亲和力）
                listOf(leftEyeX, rightEyeX).forEach { cx ->
                    val blinkArc = Path().apply {
                        moveTo(cx - visorW * 0.088f, eyeY + visorH * 0.02f)
                        quadraticTo(cx, eyeY - visorH * 0.09f, cx + visorW * 0.088f, eyeY + visorH * 0.02f)
                    }
                    drawPath(blinkArc, warmGoldEye, style = Stroke(width = w * 0.032f, cap = StrokeCap.Round))
                }
            } else {
                // 标志性圆润大眼（参考图温暖灵动风：柔和暖金光晕圆眼 + 灵动瞳孔 + 双高光星点）
                val leftR = visorW * (0.092f + 0.010f * curiousEnvelope)
                val rightR = visorW * 0.086f
                listOf(leftEyeX to leftR, rightEyeX to rightR).forEach { (cx, r) ->
                    val center = Offset(cx + gazeX * 0.45f, eyeY + gazeY * 0.45f)
                    drawCircle(color = warmGoldEye, radius = r, center = center)
                    // 深邃小瞳孔（随视线微移）
                    val pupilCenter = Offset(center.x + gazeX * 0.55f, center.y + gazeY * 0.55f)
                    drawCircle(color = AppColors.AiVisor, radius = r * 0.46f, center = pupilCenter)
                    // 灵动白色高光点，瞬间赋予生命力
                    drawCircle(
                        color = Color.White,
                        radius = r * 0.24f,
                        center = Offset(pupilCenter.x - r * 0.22f, pupilCenter.y - r * 0.24f)
                    )
                }
                // 好奇歪头时右眼轻轻挑起一点小眉弧
                if (curiousEnvelope > 0.15f) {
                    drawLine(
                        color = warmGoldEye.copy(alpha = curiousEnvelope * 0.92f),
                        start = Offset(rightEyeX - visorW * 0.075f, eyeY - visorH * 0.23f),
                        end = Offset(rightEyeX + visorW * 0.075f, eyeY - visorH * 0.17f),
                        strokeWidth = w * 0.024f,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 淡粉可爱腮红
            drawOval(
                color = AppColors.AiBlush.copy(alpha = 0.52f),
                topLeft = Offset(visorLeft + visorW * 0.09f, eyeY + visorH * 0.15f),
                size = Size(visorW * 0.13f, visorH * 0.11f)
            )
            drawOval(
                color = AppColors.AiBlush.copy(alpha = 0.52f),
                topLeft = Offset(visorLeft + visorW * 0.78f, eyeY + visorH * 0.15f),
                size = Size(visorW * 0.13f, visorH * 0.11f)
            )

            // 平时温柔甜笑，好奇歪头峰值时变成可爱小圆嘴 'o'
            if (curiousEnvelope > 0.55f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.94f),
                    radius = visorW * 0.044f,
                    center = Offset(mouthCenterX, mouthY),
                    style = Stroke(width = w * 0.025f)
                )
            } else {
                val smile = Path().apply {
                    moveTo(mouthCenterX - visorW * 0.105f, mouthY - visorH * 0.02f)
                    quadraticTo(mouthCenterX, mouthY + visorH * 0.12f, mouthCenterX + visorW * 0.105f, mouthY - visorH * 0.02f)
                }
                drawPath(smile, Color.White.copy(alpha = 0.94f), style = Stroke(width = w * 0.028f, cap = StrokeCap.Round))
            }
        }

        MascotMood.SCANNING -> {
            val scanPos = 0.15f + 0.70f * (0.5f - 0.5f * cos(activePhase * 2f * PI.toFloat()))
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
            val lookX = sin(activePhase * 4f * PI.toFloat()) * visorW * 0.07f
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                drawRoundRect(
                    color = AppColors.AiScanBeam,
                    topLeft = Offset(cx - visorW * 0.08f + lookX, eyeY - visorH * 0.09f),
                    size = Size(visorW * 0.16f, visorH * 0.18f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                )
            }
            drawLine(
                color = Color.White.copy(alpha = 0.85f),
                start = Offset(mouthCenterX - visorW * 0.08f, mouthY),
                end = Offset(mouthCenterX + visorW * 0.08f, mouthY),
                strokeWidth = w * 0.026f,
                cap = StrokeCap.Round
            )
        }

        MascotMood.ALERT -> {
            // 标志性机灵提醒表情（对齐参考图：圆润大眼 + 右侧俏皮挑眉 + 可爱惊讶小圆嘴）
            val alertBlink = idleCycle in 0.88f..0.91f
            val alertEyeColor = Color(0xFFFFD166)
            if (alertBlink) {
                listOf(leftEyeX, rightEyeX).forEach { cx ->
                    drawLine(
                        color = alertEyeColor,
                        start = Offset(cx - visorW * 0.075f, eyeY),
                        end = Offset(cx + visorW * 0.075f, eyeY),
                        strokeWidth = w * 0.03f,
                        cap = StrokeCap.Round
                    )
                }
            } else {
                drawCircle(color = alertEyeColor, radius = visorW * 0.092f, center = Offset(leftEyeX, eyeY))
                drawCircle(color = AppColors.AiVisor, radius = visorW * 0.038f, center = Offset(leftEyeX + visorW * 0.016f, eyeY))
                drawCircle(color = Color.White, radius = visorW * 0.018f, center = Offset(leftEyeX - visorW * 0.024f, eyeY - visorH * 0.04f))

                drawCircle(color = alertEyeColor, radius = visorW * 0.078f, center = Offset(rightEyeX, eyeY + visorH * 0.02f))
                drawCircle(color = AppColors.AiVisor, radius = visorW * 0.032f, center = Offset(rightEyeX + visorW * 0.014f, eyeY + visorH * 0.02f))
                drawCircle(color = Color.White, radius = visorW * 0.015f, center = Offset(rightEyeX - visorW * 0.02f, eyeY - visorH * 0.015f))
            }
            // 俏皮挑起的小眉毛
            drawLine(
                color = alertEyeColor,
                start = Offset(rightEyeX - visorW * 0.085f, eyeY - visorH * 0.22f),
                end = Offset(rightEyeX + visorW * 0.085f, eyeY - visorH * 0.14f),
                strokeWidth = w * 0.028f,
                cap = StrokeCap.Round
            )
            // 可爱小圆嘴
            drawCircle(
                color = Color.White,
                radius = visorW * 0.052f,
                center = Offset(mouthCenterX, mouthY),
                style = Stroke(width = w * 0.028f)
            )
        }

        MascotMood.SUCCESS -> {
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                val arch = Path().apply {
                    moveTo(cx - visorW * 0.095f, eyeY + visorH * 0.05f)
                    quadraticTo(cx, eyeY - visorH * 0.17f, cx + visorW * 0.095f, eyeY + visorH * 0.05f)
                }
                drawPath(arch, Color(0xFF6EE7B7), style = Stroke(width = w * 0.034f, cap = StrokeCap.Round))
            }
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
            val happyMouth = Path().apply {
                moveTo(mouthCenterX - visorW * 0.13f, mouthY - visorH * 0.04f)
                quadraticTo(mouthCenterX, mouthY + visorH * 0.16f, mouthCenterX + visorW * 0.13f, mouthY - visorH * 0.04f)
            }
            drawPath(happyMouth, Color.White, style = Stroke(width = w * 0.03f, cap = StrokeCap.Round))
        }

        MascotMood.ERROR -> {
            val r = visorW * 0.065f
            listOf(leftEyeX, rightEyeX).forEach { cx ->
                drawLine(Color(0xFFFCA5A5), Offset(cx - r, eyeY - r), Offset(cx + r, eyeY + r), w * 0.028f, StrokeCap.Round)
                drawLine(Color(0xFFFCA5A5), Offset(cx + r, eyeY - r), Offset(cx - r, eyeY + r), w * 0.028f, StrokeCap.Round)
            }
            val wavy = Path().apply {
                moveTo(mouthCenterX - visorW * 0.12f, mouthY)
                quadraticTo(mouthCenterX - visorW * 0.04f, mouthY - visorH * 0.09f, mouthCenterX, mouthY)
                quadraticTo(mouthCenterX + visorW * 0.04f, mouthY + visorH * 0.09f, mouthCenterX + visorW * 0.12f, mouthY)
            }
            drawPath(wavy, Color.White.copy(alpha = 0.85f), style = Stroke(width = w * 0.026f, cap = StrokeCap.Round))
        }
    }
}

/** 夹在小墨右耳旁的极简小红校对笔，象征中文编审红笔校对文化。 */
private fun DrawScope.drawEditorRedPen(w: Float, h: Float, mood: MascotMood, curiousEnvelope: Float) {
    val pivot = Offset(w * 0.86f, h * 0.36f)
    val deg = when (mood) {
        MascotMood.ALERT -> 28f
        MascotMood.IDLE -> 22f + curiousEnvelope * 7f
        else -> 22f
    }
    rotate(degrees = deg, pivot = pivot) {
        drawRoundRect(
            color = AppColors.AiPenRed,
            topLeft = Offset(w * 0.82f, h * 0.19f),
            size = Size(w * 0.084f, h * 0.285f),
            cornerRadius = CornerRadius(w * 0.032f, w * 0.032f)
        )
        drawRect(
            color = Color(0xFFFDE68A),
            topLeft = Offset(w * 0.82f, h * 0.25f),
            size = Size(w * 0.084f, h * 0.036f)
        )
        val tip = Path().apply {
            moveTo(w * 0.82f, h * 0.46f)
            lineTo(w * 0.904f, h * 0.46f)
            lineTo(w * 0.862f, h * 0.545f)
            close()
        }
        drawPath(tip, Color(0xFFFDE68A))
        val nib = Path().apply {
            moveTo(w * 0.846f, h * 0.51f)
            lineTo(w * 0.878f, h * 0.51f)
            lineTo(w * 0.862f, h * 0.55f)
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
    drawLine(
        color = AppColors.AiGold,
        start = Offset(center.x + radius * 0.72f, center.y + radius * 0.72f),
        end = Offset(center.x + radius * 1.45f, center.y + radius * 1.45f),
        strokeWidth = w * 0.048f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = AppColors.AiScanBeam.copy(alpha = 0.28f),
        radius = radius,
        center = center
    )
    drawCircle(
        color = AppColors.AiGold,
        radius = radius,
        center = center,
        style = Stroke(width = w * 0.036f, join = StrokeJoin.Round)
    )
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

/** 兼容旧调用点：默认以 IDLE 态渲染小墨。 */
@Composable
fun ReviewerOrb(
    size: Dp = 40.dp,
    mood: MascotMood = MascotMood.IDLE,
    modifier: Modifier = Modifier
) {
    XiaoMoMascot(mood = mood, size = size, modifier = modifier)
}
