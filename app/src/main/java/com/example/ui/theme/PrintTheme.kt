package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.model.PrintThemeId

/**
 * 纸张卡片内的语义化文字层级令牌：
 * - [primaryInk]：标题、点阵大时钟、应用名称等核心高对比油墨
 * - [secondaryInk]：日期、副标题、摘要、辅助参数等次级油墨
 * - [mutedInk]：序号、分隔标注、禁用态微墨
 * - [spotInk]：印刷专色强调（未读点阵、脉冲坐标、激活指示）
 * - [onSpotInk]：覆盖在 [spotInk] 专色底上的高对比反白/深黑油墨
 */
@Immutable
data class CardInkHierarchy(
    val paperSurface: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val mutedInk: Color,
    val spotInk: Color,
    val onSpotInk: Color
)

/**
 * 纸阵桌面（PaperMatrix）印刷级配色令牌。
 *
 * 将 Material 3 [colorScheme] 与三阶铜版纸、三阶牛皮纸及逐卡油墨层级统一封装，
 * 支持 4 套预设印刷配色主题的一键全局切换。
 */
@Immutable
data class PrintThemePalette(
    val id: PrintThemeId,
    val displayName: String,
    val shortBadge: String,
    val subtitle: String,
    val isDarkCanvas: Boolean,
    /** 对应的标准 Material 3 ColorScheme */
    val colorScheme: ColorScheme,
    /** 底层桌面画布背景色 */
    val desktopBackdrop: Color,
    /** 铜版纸三阶纸面色（对应 3 张首屏卡片） */
    val coatedCardColors: List<Color>,
    /** 对应每张铜版纸卡片的主油墨色（三原色专版中每张卡独立高对比） */
    val coatedCardInks: List<Color>,
    /** 对应每张铜版纸卡片的次级油墨色 */
    val coatedCardSecondaryInks: List<Color>,
    /** 对应每张铜版纸卡片的专色点缀 */
    val coatedCardSpots: List<Color>,
    /** 对应每张铜版纸卡片专色底上的反色油墨（防止黄底白字低对比） */
    val coatedCardOnSpots: List<Color>,
    /** 牛皮纸档案袋三阶纸面色（NO.01 ~ NO.03） */
    val kraftFolderColors: List<Color>,
    /** 牛皮纸主油墨色 */
    val kraftInk: Color,
    /** 牛皮纸次级油墨色 */
    val kraftSecondaryInk: Color,
    /** 全局印刷专色（未读点阵、脉冲坐标、印章强调） */
    val spotAccent: Color,
    /** 覆盖在全局专色底上的高对比油墨 */
    val onSpotAccent: Color,
    /** 全局主油墨（页眉、目录页、设置面板） */
    val globalInk: Color,
    /** 全局次级油墨 */
    val globalSecondaryInk: Color,
    /** 铜版纸边框与印刷细线 */
    val hairline: Color,
    /** 纸张斜向投影基色 */
    val paperShadow: Color,
    /** 纸面扫光高光色 */
    val paperSheen: Color,
    /** 纸面微粒着色 */
    val paperGrainTint: Color,
    /** 底部 Dock 容器底色 */
    val dockSurface: Color
) {
    /** 根据卡片索引（0..2）获取完整的纸面 + 四级文字层级令牌 */
    fun coatedCardHierarchyAt(cardIndex: Int): CardInkHierarchy {
        val idx = cardIndex.coerceIn(0, 2)
        val primary = coatedCardInks[idx]
        val secondary = coatedCardSecondaryInks[idx]
        return CardInkHierarchy(
            paperSurface = coatedCardColors[idx],
            primaryInk = primary,
            secondaryInk = secondary,
            mutedInk = secondary.copy(alpha = 0.68f),
            spotInk = coatedCardSpots[idx],
            onSpotInk = coatedCardOnSpots[idx]
        )
    }

    /** 根据卡片索引（0..2）安全获取铜版纸面色 */
    fun coatedSurfaceAt(cardIndex: Int): Color = coatedCardColors[cardIndex.coerceIn(0, 2)]

    /** 根据卡片索引（0..2）安全获取该卡片高对比主油墨色 */
    fun coatedInkAt(cardIndex: Int): Color = coatedCardInks[cardIndex.coerceIn(0, 2)]

    /** 根据卡片索引（0..2）安全获取该卡片次级油墨色 */
    fun coatedSecondaryInkAt(cardIndex: Int): Color = coatedCardSecondaryInks[cardIndex.coerceIn(0, 2)]

    /** 根据卡片索引（0..2）安全获取该卡片专色 */
    fun coatedSpotAt(cardIndex: Int): Color = coatedCardSpots[cardIndex.coerceIn(0, 2)]

    /** 根据卡片索引（0..2）安全获取该卡片专色底上的反色油墨 */
    fun coatedOnSpotAt(cardIndex: Int): Color = coatedCardOnSpots[cardIndex.coerceIn(0, 2)]

    /** 根据档案袋索引（0..2）安全获取牛皮纸面色 */
    fun kraftSurfaceAt(folderIndex: Int): Color = kraftFolderColors[folderIndex.coerceIn(0, 2)]
}

/**
 * 内置 4 套精选印刷配色主题定义，严格遵循设计规范色值并与 Material 3 [ColorScheme] 双向绑定。
 */
object PrintThemeCatalog {

    /** 1. 哑粉白铜版（默认）：暖白三阶铜版 + 朱红专色 + 原色牛皮纸 */
    val MatteWhite = PrintThemePalette(
        id = PrintThemeId.MATTE_WHITE,
        displayName = "哑粉白铜版",
        shortBadge = "白铜",
        subtitle = "COATED WHITE // VERMILION SPOT",
        isDarkCanvas = false,
        colorScheme = MatteWhiteColorScheme,
        desktopBackdrop = MatteWhiteBackdrop,
        coatedCardColors = listOf(MatteWhitePaper1, MatteWhitePaper2, MatteWhitePaper3),
        coatedCardInks = listOf(MatteWhiteInk, MatteWhiteInk, MatteWhiteInk),
        coatedCardSecondaryInks = listOf(Color(0xFF5D5A54), Color(0xFF58554F), Color(0xFF514E48)),
        coatedCardSpots = listOf(MatteWhiteSpot, MatteWhiteSpot, MatteWhiteSpot),
        coatedCardOnSpots = listOf(MatteWhiteOnSpot, MatteWhiteOnSpot, MatteWhiteOnSpot),
        kraftFolderColors = listOf(MatteWhiteKraft1, MatteWhiteKraft2, MatteWhiteKraft3),
        kraftInk = MatteWhiteKraftInk,
        kraftSecondaryInk = Color(0xFF584330),
        spotAccent = MatteWhiteSpot,
        onSpotAccent = MatteWhiteOnSpot,
        globalInk = MatteWhiteInk,
        globalSecondaryInk = MatteWhiteSecondaryInk,
        hairline = Color(0x281A1A1A),
        paperShadow = Color(0xFF1E1B16),
        paperSheen = Color(0xFFFFFFFF),
        paperGrainTint = Color(0xFF2B2720),
        dockSurface = Color(0xFFF0EDE6)
    )

    /** 2. 覆膜黑卡：深炭黑三阶覆膜纸 + 琥珀专色 + 深焙炭褐牛皮纸 */
    val LaminatedBlack = PrintThemePalette(
        id = PrintThemeId.LAMINATED_BLACK,
        displayName = "覆膜黑卡",
        shortBadge = "黑卡",
        subtitle = "LAMINATED NOIR // AMBER INK",
        isDarkCanvas = true,
        colorScheme = LaminatedBlackColorScheme,
        desktopBackdrop = LaminatedBlackBackdrop,
        coatedCardColors = listOf(LaminatedBlackPaper1, LaminatedBlackPaper2, LaminatedBlackPaper3),
        coatedCardInks = listOf(LaminatedBlackInk, LaminatedBlackInk, LaminatedBlackInk),
        coatedCardSecondaryInks = listOf(Color(0xFFA2A09A), Color(0xFFA7A59F), Color(0xFFAEACA6)),
        coatedCardSpots = listOf(LaminatedBlackSpot, LaminatedBlackSpot, LaminatedBlackSpot),
        coatedCardOnSpots = listOf(LaminatedBlackOnSpot, LaminatedBlackOnSpot, LaminatedBlackOnSpot),
        kraftFolderColors = listOf(LaminatedBlackKraft1, LaminatedBlackKraft2, LaminatedBlackKraft3),
        kraftInk = LaminatedBlackKraftInk,
        kraftSecondaryInk = Color(0xFFB4A491),
        spotAccent = LaminatedBlackSpot,
        onSpotAccent = LaminatedBlackOnSpot,
        globalInk = LaminatedBlackInk,
        globalSecondaryInk = LaminatedBlackSecondaryInk,
        hairline = Color(0x2AECEAE4),
        paperShadow = Color(0xFF000000),
        paperSheen = Color(0xFFEAF0FF),
        paperGrainTint = Color(0xFFFFFFFF),
        dockSurface = Color(0xFF1D1F23)
    )

    /** 3. 灰粉印刷志：莫兰迪灰粉/米灰/雾蓝三阶 + 复古暗红专色 + 浅麦牛皮纸 */
    val DustyRoseZine = PrintThemePalette(
        id = PrintThemeId.DUSTY_ROSE_ZINE,
        displayName = "灰粉印刷志",
        shortBadge = "灰粉",
        subtitle = "EDITORIAL ZINE // CRIMSON STAMP",
        isDarkCanvas = false,
        colorScheme = DustyRoseZineColorScheme,
        desktopBackdrop = DustyRoseBackdrop,
        coatedCardColors = listOf(DustyRosePaper1, DustyRosePaper2, DustyRosePaper3),
        coatedCardInks = listOf(DustyRoseInk, DustyRoseInk, DustyRoseInk),
        coatedCardSecondaryInks = listOf(Color(0xFF5D504E), Color(0xFF5E5752), Color(0xFF4B555E)),
        coatedCardSpots = listOf(DustyRoseSpot, DustyRoseSpot, DustyRoseSpot),
        coatedCardOnSpots = listOf(DustyRoseOnSpot, DustyRoseOnSpot, DustyRoseOnSpot),
        kraftFolderColors = listOf(DustyRoseKraft1, DustyRoseKraft2, DustyRoseKraft3),
        kraftInk = DustyRoseKraftInk,
        kraftSecondaryInk = Color(0xFF5D4C3B),
        spotAccent = DustyRoseSpot,
        onSpotAccent = DustyRoseOnSpot,
        globalInk = DustyRoseInk,
        globalSecondaryInk = DustyRoseSecondaryInk,
        hairline = Color(0x281F1B1A),
        paperShadow = Color(0xFF261D1C),
        paperSheen = Color(0xFFFFF8F5),
        paperGrainTint = Color(0xFF2B201F),
        dockSurface = Color(0xFFE9E2DC)
    )

    /** 4. 三原色专版：印刷蓝 / 铬黄 / 专红高饱和专版纸面 + 高对比黑白油墨 + 经典牛皮纸 */
    val PrimarySpotEdition = PrintThemePalette(
        id = PrintThemeId.PRIMARY_SPOT_EDITION,
        displayName = "三原色专版",
        shortBadge = "专版",
        subtitle = "CMYK PRESS // PRIMARY EDITION",
        isDarkCanvas = false,
        colorScheme = PrimarySpotEditionColorScheme,
        desktopBackdrop = PrimarySpotBackdrop,
        coatedCardColors = listOf(PrimarySpotBlue, PrimarySpotYellow, PrimarySpotRed),
        coatedCardInks = listOf(PrimarySpotWhiteInk, PrimarySpotBlackInk, PrimarySpotWhiteInk),
        coatedCardSecondaryInks = listOf(Color(0xFFD7E8F5), Color(0xFF473A12), Color(0xFFF5D5D7)),
        coatedCardSpots = listOf(PrimarySpotYellow, PrimarySpotRed, PrimarySpotYellow),
        coatedCardOnSpots = listOf(PrimarySpotBlackInk, PrimarySpotWhiteInk, PrimarySpotBlackInk),
        kraftFolderColors = listOf(PrimarySpotKraft1, PrimarySpotKraft2, PrimarySpotKraft3),
        kraftInk = PrimarySpotKraftInk,
        kraftSecondaryInk = Color(0xFF523E29),
        spotAccent = PrimarySpotRed,
        onSpotAccent = PrimarySpotWhiteInk,
        globalInk = PrimarySpotBlackInk,
        globalSecondaryInk = PrimarySpotSecondaryBlackInk,
        hairline = Color(0x30141414),
        paperShadow = Color(0xFF15120E),
        paperSheen = Color(0xFFFFFFFF),
        paperGrainTint = Color(0xFF141414),
        dockSurface = Color(0xFFF3EFE6)
    )

    val allThemes: List<PrintThemePalette> = listOf(
        MatteWhite,
        LaminatedBlack,
        DustyRoseZine,
        PrimarySpotEdition
    )

    fun byId(id: PrintThemeId): PrintThemePalette = when (id) {
        PrintThemeId.MATTE_WHITE -> MatteWhite
        PrintThemeId.LAMINATED_BLACK -> LaminatedBlack
        PrintThemeId.DUSTY_ROSE_ZINE -> DustyRoseZine
        PrintThemeId.PRIMARY_SPOT_EDITION -> PrimarySpotEdition
    }

    /** 按顺序返回下一套预设印刷主题，供全局一键切换按钮使用 */
    fun nextThemeId(current: PrintThemeId): PrintThemeId {
        val list = PrintThemeId.entries
        val idx = list.indexOf(current)
        return list[(idx + 1) % list.size]
    }
}

val LocalPrintPalette = staticCompositionLocalOf { PrintThemeCatalog.MatteWhite }
