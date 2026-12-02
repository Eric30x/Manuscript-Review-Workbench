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
    /** 按压缩放比例。 */
    const val pressScale = 0.97f
    /** 进场时新页面横向位移占屏宽的比例。 */
    const val slideFraction = 4

    /** 标准缓动：起手快、收尾稳，默认用它。 */
    val standard: Easing = FastOutSlowInEasing
    /** 减速缓动：只做"到达"的动画，例如连线长出来。 */
    val decelerate: Easing = LinearOutSlowInEasing
    /** 强调缓动：有明确方向的位移，例如页面左右滑入。 */
    val emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}
