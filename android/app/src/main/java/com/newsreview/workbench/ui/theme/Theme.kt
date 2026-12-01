package com.newsreview.workbench.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 界面配色取自设计稿：白底、浅灰卡片、深蓝黑主色。 */
object AppColors {
    val Ink = Color(0xFF1B1D21)
    val InkSoft = Color(0xFF6B7280)
    val InkFaint = Color(0xFF98A1AD)
    val Primary = Color(0xFF1F3A5F)
    val PrimaryContainer = Color(0xFFDCE7F5)
    val Line = Color(0xFFE3E7EE)
    val CardBg = Color(0xFFFFFFFF)
    val PageBg = Color(0xFFF6F7F9)

    val Success = Color(0xFF2F9E68)
    val SuccessBg = Color(0xFFE4F4EC)
    val Warn = Color(0xFFB5761A)
    val WarnBg = Color(0xFFFDF3E2)
    val Danger = Color(0xFFC0453F)
    val DangerBg = Color(0xFFFBE9E7)
    val MarkRed = Color(0xFFD9534F)

    // 版面分层的补充色：主色仍是深蓝黑，下面几个用来把「原文区 / 批注区 / 操作区」分开。
    val PrimaryDeep = Color(0xFF16293F)
    val Accent = Color(0xFF2F6E8F)
    val AccentSoft = Color(0xFFE7F0F5)
    val SurfaceSunken = Color(0xFFEFF2F6)
    val NoteBg = Color(0xFFF2F6FA)
}

/**
 * 字号阶梯。设计稿的层次是：页标题 > 卡片标题 > 正文 > 辅助说明，四级就够，
 * 别再让每页自己写 fontSize，否则同一个「卡片标题」在不同页面会不一样大。
 */
private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
)

/** 圆角阶梯：卡片 16、内嵌块 10、胶囊 999。全站统一，避免 12/14 混用。 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

/** 间距阶梯：全站只用这几档（4 的倍数）。规范见 android/DESIGN.md。 */
object AppSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val huge = 32.dp
}

/**
 * 圆角阶梯：
 *  bar 3dp 标题前强调竖条 / chip 8dp 小色块 / inner 12dp 卡片内列表项 /
 *  card 16dp 页面级卡片 / sheet 22dp 底部弹层
 */
object AppRadius {
    val bar = 3.dp
    val chip = 8.dp
    val inner = 12.dp
    val card = 16.dp
    val sheet = 22.dp
}

private val LightColors = lightColorScheme(
    primary = AppColors.Primary,
    onPrimary = Color.White,
    primaryContainer = AppColors.PrimaryContainer,
    onPrimaryContainer = AppColors.Primary,
    secondary = AppColors.Accent,
    background = AppColors.PageBg,
    onBackground = AppColors.Ink,
    surface = AppColors.CardBg,
    onSurface = AppColors.Ink,
    surfaceVariant = AppColors.SurfaceSunken,
    secondaryContainer = AppColors.AccentSoft,
    onSecondaryContainer = AppColors.Accent,
    onSurfaceVariant = AppColors.InkSoft,
    outline = AppColors.Line,
    outlineVariant = AppColors.Line,
    error = AppColors.Danger
)

@Composable
fun NewsReviewTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // 演示阶段先固定浅色：刊物审稿讲究版面稳定，与设计稿一致
    MaterialTheme(colorScheme = LightColors, typography = AppTypography, shapes = AppShapes, content = content)
}
