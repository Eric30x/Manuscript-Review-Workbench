package com.newsreview.workbench.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 界面配色 v3。口径来自 Figma 页 `规范 | 色彩与字体`（file GsfisXq06eVbZBHjBA6a8k / 31:3）：
 * 一个主色 #3355FF + 一个 AI 色 #7A5AF8 + 三档语义色（通过 / 警示 / 驳回），
 * 状态一律「浅底 + 深字」，不用纯色实底。色值只在这里定义，页面里不许写裸色值。
 */
object AppColors {
    val Ink = Color(0xFF16181F)
    val InkSoft = Color(0xFF4B5563)
    val InkFaint = Color(0xFF8A93A3)
    val Primary = Color(0xFF3355FF)
    val PrimaryContainer = Color(0xFFEEF1FF)
    val Line = Color(0xFFE9EBEF)
    /** 比 Line 深一档，用在竖向分隔符上（正文行内的 | ）。 */
    val LineStrong = Color(0xFFC9CFDA)
    val CardBg = Color(0xFFFFFFFF)
    /** 纸面之下的浅底，用于引文框 / 行内轻面板。 */
    val Surface2 = Color(0xFFFAFBFC)
    val PageBg = Color(0xFFF4F5F7)

    val Success = Color(0xFF12A150)
    val SuccessBg = Color(0xFFE9F7EF)
    val Warn = Color(0xFFB26A00)
    val WarnBg = Color(0xFFFFF6E5)
    val Danger = Color(0xFFE5484D)
    val DangerBg = Color(0xFFFDEDED)
    val MarkRed = Color(0xFFE5484D)

    /** 小审（AI）专用紫。只出现在 AI 相关的元素上，不参与普通业务配色。 */
    val Ai = Color(0xFF7A5AF8)
    val AiBg = Color(0xFFF2EFFF)
    /** 小审的瞳孔色（Figma P1 实测 #3B2A7A）：比主色深，戴在白色眼球里才有神。 */
    val AiPupil = Color(0xFF3B2A7A)
    /** 小审额头的扁平高光（Figma 规范页 32:67 实测 #9279FB）。是一块纯色椭圆，不是白色渐变。 */
    val AiSheen = Color(0xFF9279FB)

    // 版面分层的补充色：层级默认靠留白与 hairline，这几个只在"需要把两块内容分开"时用。
    val PrimaryDeep = Color(0xFF2440CC)
    val Accent = Color(0xFF3355FF)
    val AccentSoft = Color(0xFFEEF1FF)
    val SurfaceSunken = Color(0xFFF0F2F5)
    val NoteBg = Color(0xFFFAFBFC)
    // 进入页品牌区那一道装饰底纹的起点色（全站唯一授权渐变，见 DESIGN.md）。
    val HeroWash = Color(0xFFEEF1FF)

    // 马克笔标注（用户点名的效果）：浅底 + 深字，文字本身仍是彩色但不刺眼。
    val MarkWarn = WarnBg
    val MarkAi = AiBg
    val MarkLex = PrimaryContainer
    val MarkDanger = DangerBg
    val MarkOk = SuccessBg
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

    /**
     * 页面名（工作台 / 稿件 / 我的）：26sp / 700。
     * 口径来自 Figma v3 实测（P1「工作台」P2「稿件」的标题都是 26px），比报头标题小一档，
     * 只用在页面首屏的标题上。
     */
    val page = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    )

    /**
     * 纸面里的文档标题：衬线 24sp / 700 / 居中（Noto Serif SC，Android 泛 Serif 族）。
     * 口径来自 Figma v3 P3 / P5 —— 稿件当成一张纸来读，标题必须是"印刷品"的样子；
     * 用界面里那种无衬线粗体会让整页退回"App 里的一段文字"。
     */
    val docTitle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = 24.sp,
        lineHeight = 33.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        textAlign = TextAlign.Center
    )

    /** 文档衬线族：正文、图注、表题共用。 */
    val docSerif = FontFamily.Serif

    /** 分区块大标题（接着处理 / 待我处理）：19sp / 700。 */
    val h2 = TextStyle(
        fontSize = 19.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    )

    /** 计数卡的大数字：32sp / 700 / tabular-nums（Figma 规范页写 32px tabular-nums）。 */
    val statNumber = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum"
    )

    /** 卡内引导标签（「继续处理」这类）：11.5sp / 500，配 InkSoft。 */
    val cardLabel = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )

    /** 状态胶囊 / 小标签里的字：12sp / 600。比界面正文小半档，胶囊高度才收得住。 */
    val pill = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 底部胶囊导航的文字：10.5sp / 500（Figma P1 实测 10.5px）。 */
    val navLabel = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )

    /** 列表行的标题：15sp / 600。 */
    val rowTitle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 小字 meta（日期、计数、说明）：12.5sp。 */
    val meta = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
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
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(24.dp)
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
 * 圆角阶梯 v3（对齐 Figma 规范 --r-card:20 / --r-row:16 / --r-tile:12 / --r-btn:14 / --r-sheet:24）：
 *  bar 3dp 标题前强调竖条、chip 12dp 状态胶囊、inner 16dp 卡片内列表项、
 *  card 20dp 页面级卡片、sheet 24dp 底部弹层。
 */
object AppRadius {
    /** paper 0dp：纸面是直的，只有面板/小件才带圆角。 */
    val paper = 0.dp
    val bar = 3.dp
    /** 计数卡的方形图标徽标：30dp 见方配 9dp 圆角（v3 工作台）。 */
    val tile = 9.dp
    val chip = 12.dp
    val inner = 16.dp
    val card = 20.dp
    val btn = 14.dp
    val sheet = 24.dp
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
    error = AppColors.Danger,
    // Material3 自带的 surfaceContainer 系列是淡紫底（#F7F2FA 一类）。
    // 不覆盖的话，ModalBottomSheet / AlertDialog 会悄悄弹出一块紫底，跟我们这套中性灰不搭。
    // 这里全部收回到自己的中性色：弹层 = 纸面白，分隔面 = 浅灰。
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
    // 演示阶段先固定浅色：刊物审稿讲究版面稳定，与设计稿一致
    MaterialTheme(colorScheme = LightColors, typography = AppTypography, shapes = AppShapes, content = content)
}
