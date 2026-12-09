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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 界面设计 Token（Linear / Notion 克制专业工具感 × 中文刊物印刷呼吸感）。
 *
 * 色彩体系：
 *  - 主操作色 Primary (#2B50EC) + AI 副驾驶专属色 Ai (#6E56CF)
 *  - 纸面白 (#FFFFFF) + 柔和底灰 (#F5F6F8) + 极细分隔线 (#E7E9EE)
 *  - 三档语义色（成功 / 警示 / 风险）一律「浅底 + 深字」或细下划线，克制不喧宾夺主。
 */
object AppColors {
    val Ink = Color(0xFF14161D)
    val InkSoft = Color(0xFF4C5566)
    val InkFaint = Color(0xFF8892A4)

    val Primary = Color(0xFF2B50EC)
    val PrimaryBright = Color(0xFF3B63FF)
    val PrimaryDeep = Color(0xFF1F3CC2)
    val PrimaryContainer = Color(0xFFEDF1FF)

    val Line = Color(0xFFE7E9EE)
    val LineStrong = Color(0xFFCBD1DC)
    val CardBg = Color(0xFFFFFFFF)
    val Surface2 = Color(0xFFFAFBFD)
    val PageBg = Color(0xFFF4F5F8)
    val BentoPageBg = Color(0xFFF6F8FC)
    val BentoHeroStart = Color(0xFFF3F0FF)
    val BentoHeroMid = Color(0xFFEEF3FF)
    val BentoHeroEnd = Color(0xFFFFFFFF)
    val BentoHeroSheen = Color(0xD9FFFFFF)
    val BentoShadowAmbient = Color(0x1014161D)
    val BentoShadowSpot = Color(0x1814161D)
    val SurfaceSunken = Color(0xFFECEFF4)
    val NoteBg = Color(0xFFF8F9FC)

    val Success = Color(0xFF12944B)
    val SuccessBg = Color(0xFFE8F7EE)
    val Warn = Color(0xFFB56900)
    val WarnBg = Color(0xFFFFF5E2)
    val Danger = Color(0xFFDC3E42)
    val DangerBg = Color(0xFFFDECEC)
    val MarkRed = Color(0xFFDC3E42)

    /** 小墨（AI 副驾驶）专属色系：紫罗兰机身 + 深邃电子面罩 + 青紫扫描光 + 校对红笔点缀。 */
    val Ai = Color(0xFF6E56CF)
    val AiDeep = Color(0xFF4C37A3)
    val AiBg = Color(0xFFF3F0FF)
    val AiVisor = Color(0xFF1F1938)
    val AiGlow = Color(0xFF9F8CFF)
    val AiScanBeam = Color(0xFF5EEAD4)
    val AiPupil = Color(0xFF3B2A7A)
    val AiSheen = Color(0xFF9279FB)
    val AiBlush = Color(0xFFFF8FAB)
    val AiPenRed = Color(0xFFEF4444)
    val AiGold = Color(0xFFF59E0B)

    // 语义兼容别名
    val Accent = Primary
    val AccentSoft = PrimaryContainer
    val HeroWash = PrimaryContainer

    // 正文马克笔浅底色
    val MarkWarn = WarnBg
    val MarkAi = AiBg
    val MarkLex = PrimaryContainer
    val MarkDanger = DangerBg
    val MarkOk = SuccessBg

    // Diff 对比色
    val DiffAddBg = Color(0xFFE6F8ED)
    val DiffAddText = Color(0xFF0E7A3D)
    val DiffDelBg = Color(0xFFFCE8E8)
    val DiffDelText = Color(0xFFC02D31)
}

/**
 * 字号与排版阶梯：全站统一使用 token，正文使用衬线体呈现“稿纸阅读感”，界面元素用无衬线保持利落。
 */
object AppType {
    val eyebrow = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.1.sp,
        fontFeatureSettings = "tnum"
    )

    val title = TextStyle(
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    )

    val section = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp
    )

    val page = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    )

    val docTitle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 23.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        textAlign = TextAlign.Center
    )

    val docSerif = FontFamily.Serif

    val h2 = TextStyle(
        fontSize = 18.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    )

    val statNumber = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum"
    )

    val bentoStat = TextStyle(
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum"
    )

    val ctaTitle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    )

    val bentoBtn = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    )

    val cardLabel = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )

    val pill = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold
    )

    val navLabel = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )

    val rowTitle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    )

    val meta = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum"
    )

    val ledger = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum"
    )

    val numeral = TextStyle(fontFeatureSettings = "tnum")

    /** 正文四档字号（默认 17sp），仅作用于连续正文。 */
    val documentSizes = listOf(15.sp, 17.sp, 19.sp, 21.sp)
    const val documentDefaultIndex = 1
}

private val AppTypography = Typography(
    headlineSmall = AppType.title,
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = AppType.section,
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 30.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.1).sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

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

object AppRadius {
    val paper = 0.dp
    val bar = 3.dp
    val tile = 10.dp
    val chip = 10.dp
    val inner = 14.dp
    val card = 18.dp
    val btn = 12.dp
    val bentoCard = 22.dp
    val bentoHero = 26.dp
    val sheet = 24.dp
}

object AppElevation {
    val floating = 8.dp
    val sheet = 16.dp
    val ambient = Color(0x14000000)
    val spot = Color(0x28000000)
}

private val LightColors = lightColorScheme(
    primary = AppColors.Primary,
    onPrimary = Color.White,
    primaryContainer = AppColors.PrimaryContainer,
    onPrimaryContainer = AppColors.Primary,
    secondary = AppColors.Ai,
    onSecondary = Color.White,
    secondaryContainer = AppColors.AiBg,
    onSecondaryContainer = AppColors.Ai,
    background = AppColors.PageBg,
    onBackground = AppColors.Ink,
    surface = AppColors.CardBg,
    onSurface = AppColors.Ink,
    surfaceVariant = AppColors.SurfaceSunken,
    onSurfaceVariant = AppColors.InkSoft,
    outline = AppColors.Line,
    outlineVariant = AppColors.Line,
    error = AppColors.Danger,
    surfaceContainerLowest = AppColors.CardBg,
    surfaceContainerLow = AppColors.Surface2,
    surfaceContainer = AppColors.SurfaceSunken,
    surfaceContainerHigh = AppColors.SurfaceSunken,
    surfaceContainerHighest = AppColors.SurfaceSunken,
    surfaceBright = AppColors.CardBg,
    surfaceDim = AppColors.SurfaceSunken
)

@Composable
fun NewsReviewTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
