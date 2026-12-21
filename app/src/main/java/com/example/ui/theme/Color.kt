package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 纸阵桌面（PaperMatrix）四套预设印刷色彩主题完整色值令牌与 Material 3 [ColorScheme] 定义。
 *
 * 每套主题均将 Material 3 Surface Container 三阶映射至铜版纸三阶纸面色，
 * 将 Primary / Secondary / Tertiary 分别映射至印刷专色、牛皮纸色与纸面微调色，
 * 确保组件既可通过 [MaterialTheme.colorScheme] 读取标准层级，也可通过 [LocalPrintPalette]
 * 获取单卡级铜版纸与牛皮纸专属色值。
 */

// ==================== 1. 哑粉白铜版（默认） ====================
val MatteWhiteBackdrop = Color(0xFFCBC6BC)
val MatteWhitePaper1 = Color(0xFFF4F2EC)
val MatteWhitePaper2 = Color(0xFFE8E4DA)
val MatteWhitePaper3 = Color(0xFFDCD8CE)
val MatteWhiteInk = Color(0xFF1A1A1A)
val MatteWhiteSecondaryInk = Color(0xFF5A5751)
val MatteWhiteSpot = Color(0xFFD9381E)
val MatteWhiteOnSpot = Color(0xFFFAF9F5)
val MatteWhiteKraft1 = Color(0xFFD8BC94)
val MatteWhiteKraft2 = Color(0xFFC7A373)
val MatteWhiteKraft3 = Color(0xFFB48D5C)
val MatteWhiteKraftInk = Color(0xFF231A12)

val MatteWhiteColorScheme: ColorScheme = lightColorScheme(
    primary = MatteWhiteSpot,
    onPrimary = MatteWhiteOnSpot,
    primaryContainer = Color(0xFFF6D9D3),
    onPrimaryContainer = Color(0xFF4A0E05),
    secondary = MatteWhiteKraft2,
    onSecondary = MatteWhiteKraftInk,
    secondaryContainer = MatteWhiteKraft1,
    onSecondaryContainer = MatteWhiteKraftInk,
    tertiary = MatteWhiteKraft3,
    onTertiary = MatteWhiteOnSpot,
    background = MatteWhiteBackdrop,
    onBackground = MatteWhiteInk,
    surface = MatteWhitePaper1,
    onSurface = MatteWhiteInk,
    surfaceVariant = MatteWhitePaper2,
    onSurfaceVariant = MatteWhiteSecondaryInk,
    surfaceContainerLowest = Color(0xFFFAF8F3),
    surfaceContainerLow = MatteWhitePaper1,
    surfaceContainer = MatteWhitePaper2,
    surfaceContainerHigh = MatteWhitePaper3,
    surfaceContainerHighest = Color(0xFFD0CCC1),
    outline = Color(0x381A1A1A),
    outlineVariant = Color(0x201A1A1A)
)

// ==================== 2. 覆膜黑卡 ====================
val LaminatedBlackBackdrop = Color(0xFF0E0F12)
val LaminatedBlackPaper1 = Color(0xFF18191C)
val LaminatedBlackPaper2 = Color(0xFF222428)
val LaminatedBlackPaper3 = Color(0xFF2C2F35)
val LaminatedBlackInk = Color(0xFFECEAE4)
val LaminatedBlackSecondaryInk = Color(0xFFA5A39D)
val LaminatedBlackSpot = Color(0xFFE88B38)
val LaminatedBlackOnSpot = Color(0xFF18120B)
val LaminatedBlackKraft1 = Color(0xFF2B241E)
val LaminatedBlackKraft2 = Color(0xFF362D25)
val LaminatedBlackKraft3 = Color(0xFF43372D)
val LaminatedBlackKraftInk = Color(0xFFEDE6DA)

val LaminatedBlackColorScheme: ColorScheme = darkColorScheme(
    primary = LaminatedBlackSpot,
    onPrimary = LaminatedBlackOnSpot,
    primaryContainer = Color(0xFF4F2F12),
    onPrimaryContainer = Color(0xFFFFDFC2),
    secondary = LaminatedBlackKraft2,
    onSecondary = LaminatedBlackKraftInk,
    secondaryContainer = LaminatedBlackKraft1,
    onSecondaryContainer = LaminatedBlackKraftInk,
    tertiary = LaminatedBlackKraft3,
    onTertiary = LaminatedBlackKraftInk,
    background = LaminatedBlackBackdrop,
    onBackground = LaminatedBlackInk,
    surface = LaminatedBlackPaper1,
    onSurface = LaminatedBlackInk,
    surfaceVariant = LaminatedBlackPaper2,
    onSurfaceVariant = LaminatedBlackSecondaryInk,
    surfaceContainerLowest = Color(0xFF121316),
    surfaceContainerLow = LaminatedBlackPaper1,
    surfaceContainer = LaminatedBlackPaper2,
    surfaceContainerHigh = LaminatedBlackPaper3,
    surfaceContainerHighest = Color(0xFF363A42),
    outline = Color(0x3AECEAE4),
    outlineVariant = Color(0x22ECEAE4)
)

// ==================== 3. 灰粉印刷志 ====================
val DustyRoseBackdrop = Color(0xFFBFC0BE)
val DustyRosePaper1 = Color(0xFFDFCBC7)
val DustyRosePaper2 = Color(0xFFECE6DF)
val DustyRosePaper3 = Color(0xFFCED6DC)
val DustyRoseInk = Color(0xFF1F1B1A)
val DustyRoseSecondaryInk = Color(0xFF5A514F)
val DustyRoseSpot = Color(0xFFA62C2B)
val DustyRoseOnSpot = Color(0xFFFCF7F6)
val DustyRoseKraft1 = Color(0xFFD9C4A7)
val DustyRoseKraft2 = Color(0xFFC9AF8E)
val DustyRoseKraft3 = Color(0xFFB89B76)
val DustyRoseKraftInk = Color(0xFF231C16)

val DustyRoseZineColorScheme: ColorScheme = lightColorScheme(
    primary = DustyRoseSpot,
    onPrimary = DustyRoseOnSpot,
    primaryContainer = Color(0xFFEBD0CE),
    onPrimaryContainer = Color(0xFF420D0D),
    secondary = DustyRoseKraft2,
    onSecondary = DustyRoseKraftInk,
    secondaryContainer = DustyRoseKraft1,
    onSecondaryContainer = DustyRoseKraftInk,
    tertiary = DustyRosePaper3,
    onTertiary = DustyRoseInk,
    background = DustyRoseBackdrop,
    onBackground = DustyRoseInk,
    surface = DustyRosePaper1,
    onSurface = DustyRoseInk,
    surfaceVariant = DustyRosePaper2,
    onSurfaceVariant = DustyRoseSecondaryInk,
    surfaceContainerLowest = Color(0xFFF3EEE9),
    surfaceContainerLow = DustyRosePaper1,
    surfaceContainer = DustyRosePaper2,
    surfaceContainerHigh = DustyRosePaper3,
    surfaceContainerHighest = Color(0xFFC1C9D0),
    outline = Color(0x361F1B1A),
    outlineVariant = Color(0x1E1F1B1A)
)

// ==================== 4. 三原色专版 ====================
val PrimarySpotBackdrop = Color(0xFFE2DDD3)
val PrimarySpotBlue = Color(0xFF0F6BAE)
val PrimarySpotYellow = Color(0xFFF4C94E)
val PrimarySpotRed = Color(0xFFA8242D)
val PrimarySpotWhiteInk = Color(0xFFFAF9F5)
val PrimarySpotBlackInk = Color(0xFF141414)
val PrimarySpotSecondaryBlackInk = Color(0xFF4B463F)
val PrimarySpotKraft1 = Color(0xFFD8BC94)
val PrimarySpotKraft2 = Color(0xFFC7A373)
val PrimarySpotKraft3 = Color(0xFFB48D5C)
val PrimarySpotKraftInk = Color(0xFF181410)

val PrimarySpotEditionColorScheme: ColorScheme = lightColorScheme(
    primary = PrimarySpotRed,
    onPrimary = PrimarySpotWhiteInk,
    primaryContainer = PrimarySpotYellow,
    onPrimaryContainer = PrimarySpotBlackInk,
    secondary = PrimarySpotBlue,
    onSecondary = PrimarySpotWhiteInk,
    secondaryContainer = PrimarySpotKraft1,
    onSecondaryContainer = PrimarySpotKraftInk,
    tertiary = PrimarySpotYellow,
    onTertiary = PrimarySpotBlackInk,
    background = PrimarySpotBackdrop,
    onBackground = PrimarySpotBlackInk,
    surface = Color(0xFFF5F1E8),
    onSurface = PrimarySpotBlackInk,
    surfaceVariant = Color(0xFFEBE5D8),
    onSurfaceVariant = PrimarySpotSecondaryBlackInk,
    surfaceContainerLowest = Color(0xFFFAF7F0),
    surfaceContainerLow = PrimarySpotBlue,
    surfaceContainer = PrimarySpotYellow,
    surfaceContainerHigh = PrimarySpotRed,
    surfaceContainerHighest = Color(0xFFD5CEBF),
    outline = Color(0x3A141414),
    outlineVariant = Color(0x22141414)
)
