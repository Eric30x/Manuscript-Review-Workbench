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

/**
 * 界面配色。参照 `参考资料/设计规范参考/apple.md`：
 * 单一交互色 Action Blue #0066cc、近黑 ink #1d1d1f、parchment 画布 #f5f5f7、hairline #e0e0e0。
 * 色值只在这里定义，页面里不许写裸色值。语义见 android/DESIGN.md。
 */
object AppColors {
    val Ink = Color(0xFF1D1D1F)
    val InkSoft = Color(0xFF7A7A7A)
    val InkFaint = Color(0xFF8E8E93)
    val Primary = Color(0xFF0066CC)
    val PrimaryContainer = Color(0xFFE8F1FC)
    val Line = Color(0xFFE0E0E0)
    val CardBg = Color(0xFFFFFFFF)
    val PageBg = Color(0xFFF5F5F7)

    val Success = Color(0xFF2F9E68)
    val SuccessBg = Color(0xFFE4F4EC)
    val Warn = Color(0xFFB5761A)
    val WarnBg = Color(0xFFFDF3E2)
    val Danger = Color(0xFFC0453F)
    val DangerBg = Color(0xFFFBE9E7)
    val MarkRed = Color(0xFFD9534F)

    // 版面分层的补充色：层级默认靠留白与 hairline，这几个只在"需要把两块内容分开"时用。
    val PrimaryDeep = Color(0xFF00448A)
    val Accent = Color(0xFF2F6E8F)
    val AccentSoft = Color(0xFFE7F0F5)
    val SurfaceSunken = Color(0xFFEFEFF2)
    val NoteBg = Color(0xFFF7F7F9)
    // 进入页品牌区那一道装饰底纹的起点色（全站唯一授权渐变，见 DESIGN.md）。
    val HeroWash = Color(0xFFEAF2FC)
}

/**
 * 字号阶梯 v2：报头眉标 → 报头标题 → 章节 → 正文 → meta。
 *
 * 页面里不要再写裸的 fontSize，同一个「章节标题」在不同页面会不一样大。
 * 连续正文的行宽（中文 34–40 字）由容器宽度决定，字号只从这里取。
 */
object AppType {
    /** 报头眉标：栏目 · 类别。11px / +0.12em，配 InkFaint。 */
    val eyebrow = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.32.sp,
        fontFeatureSettings = "tnum"
    )

    /** 报头标题：30px / 1.28 / 700 / -0.01em。 */
    val title = TextStyle(
        fontSize = 30.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    )

    /** 章节标题：17px / 600。 */
    val section = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp
    )

    /** 台账时间列：12px，数字对齐（tabular-nums）。 */
    val ledger = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum"
    )

    /** 任何"用来对齐的数字"都套这一层：字数、段号、计数、时间。 */
    val numeral = TextStyle(fontFeatureSettings = "tnum")

    /**
     * 正文四档字号。只作用于连续正文，默认第 2 档（17sp）。
     * 字号调节只改正文，不动界面其它文字——否则调一次字号整页比例全乱。
     */
    val documentSizes = listOf(15.sp, 17.sp, 19.sp, 21.sp)
    const val documentDefaultIndex = 1
}

private val AppTypography = Typography(
    headlineSmall = AppType.title,
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = AppType.section,
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 31.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.2).sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
)

/** 圆角阶梯：主卡片 18、底部弹层 26、小标签 10。全站统一，避免 12/14 混用。 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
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
 * 圆角阶梯（对齐 apple.md 的 5 / 8 / 11 / 18）：
 *  bar 3dp 标题前强调竖条、chip 8dp 小色块、inner 14dp 卡片内列表项、
 *  card 18dp 页面级卡片、sheet 26dp 底部弹层。
 */
object AppRadius {
    /** paper 0dp：纸面是直的，只有面板/小件才带圆角。 */
    val paper = 0.dp
    val bar = 3.dp
    val chip = 8.dp
    val inner = 14.dp
    val card = 18.dp
    val sheet = 26.dp
}

/**
 * 阴影阶梯。Apple 的原文是 "no shadows on chrome"，整套系统只有一种阴影，
 * 而且只给"浮在内容之上"的层用（见 apple.md「Elevation & Depth」）。
 * 所以平面内容一律靠 hairline 边框分层，只有下面两种情况才允许 elevation：
 * 底部操作条 / Snackbar（floating）、底部弹层与对话框（sheet）。
 */
object AppElevation {
    val floating = 8.dp
    val sheet = 16.dp
    /** Apple 签名阴影 rgba(0, 0, 0, 0.22) 3px 5px 30px 的近似。 */
    val ambient = Color(0x1A000000)
    val spot = Color(0x38000000)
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
