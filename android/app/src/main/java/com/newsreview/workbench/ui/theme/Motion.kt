package com.newsreview.workbench.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing

/**
 * 动效 token。apple.md 没有写动效（Apple 的规矩是"只做功能性动画，不做装饰性动画"），
 * 所以这里的三档时长按 Apple 手感定：反馈要立刻看到，页面切换要看得清来路，但都不拖。
 * 全站动画一律从这里取时长和缓动，页面里不要写裸的 tween(500)。
 */
object AppMotion {
    /** 微反馈：按压缩放、图标淡入淡出。 */
    const val instant = 120
    /** 状态切换：选中态、步骤点变绿、页脚计数。 */
    const val fast = 200
    /** 页面切换、卡片入场。 */
    const val medium = 320
    /** 有方向的位移：步骤连线长出来、进度条。 */
    const val slow = 420

    /** 列表错峰入场时，每一项之间的间隔。 */
    const val stagger = 45
    /**
     * 中央轻反馈（送审成功 / 开始核验）停留时长。
     * 它是一次"动作已提交"的确认，不是装饰动画，所以不进 120/200/320/420 这四档。
     */
    const val flash = 600
    /** 按压缩放比例。 */
    const val pressScale = 0.97f
    /** 进场时新页面横向位移占屏宽的比例。 */
    const val slideFraction = 4

    /**
     * 交互四态的统一口径（default / focus / pressed / disabled），见 DESIGN.md v2。
     * 页面里不要各写一套：焦点外框宽度与外扩、禁用透明度、按下缩放全部从这三个 token 取。
     */
    /** focus：2dp 外框，向外偏移 2dp。 */
    const val focusWidth = 2
    const val focusOffset = 2
    /** disabled：透明度 0.55，且必须配一句"为什么点不动"的说明。 */
    const val disabledAlpha = 0.55f

    /** 标准缓动：起手快、收尾稳，默认用它。 */
    val standard: Easing = FastOutSlowInEasing
    /** 减速缓动：只做"到达"的动画，例如连线长出来。 */
    val decelerate: Easing = LinearOutSlowInEasing
    /** 强调缓动：有明确方向的位移，例如页面左右滑入。 */
    val emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}
