package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.example.data.model.PrintThemeId

private const val THEME_TRANSITION_MS = 320

/**
 * 纸阵桌面根主题包装器。
 *
 * 将当前所选印刷主题的标准 Material 3 [ColorScheme] 与 [PrintThemePalette] 纸张/油墨层级
 * 均施加平滑色彩过渡动画（320ms），实现全局一键切换配色时纸面、投影与文字层级的丝滑切换。
 */
@Composable
fun PaperMatrixTheme(
    themeId: PrintThemeId = PrintThemeId.MATTE_WHITE,
    content: @Composable () -> Unit
) {
    val target = PrintThemeCatalog.byId(themeId)
    val animatedColorScheme = animateColorScheme(target.colorScheme)
    val animatedPalette = animatePrintPalette(target, animatedColorScheme)

    CompositionLocalProvider(LocalPrintPalette provides animatedPalette) {
        MaterialTheme(
            colorScheme = animatedColorScheme,
            typography = PaperTypography,
            content = content
        )
    }
}

@Composable
private fun animColor(target: Color, label: String): Color {
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = THEME_TRANSITION_MS),
        label = label
    )
    return color
}

@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme {
    return target.copy(
        primary = animColor(target.primary, "cs_primary"),
        onPrimary = animColor(target.onPrimary, "cs_onPrimary"),
        primaryContainer = animColor(target.primaryContainer, "cs_primaryContainer"),
        onPrimaryContainer = animColor(target.onPrimaryContainer, "cs_onPrimaryContainer"),
        secondary = animColor(target.secondary, "cs_secondary"),
        onSecondary = animColor(target.onSecondary, "cs_onSecondary"),
        secondaryContainer = animColor(target.secondaryContainer, "cs_secondaryContainer"),
        onSecondaryContainer = animColor(target.onSecondaryContainer, "cs_onSecondaryContainer"),
        tertiary = animColor(target.tertiary, "cs_tertiary"),
        onTertiary = animColor(target.onTertiary, "cs_onTertiary"),
        background = animColor(target.background, "cs_background"),
        onBackground = animColor(target.onBackground, "cs_onBackground"),
        surface = animColor(target.surface, "cs_surface"),
        onSurface = animColor(target.onSurface, "cs_onSurface"),
        surfaceVariant = animColor(target.surfaceVariant, "cs_surfaceVariant"),
        onSurfaceVariant = animColor(target.onSurfaceVariant, "cs_onSurfaceVariant"),
        surfaceContainerLowest = animColor(target.surfaceContainerLowest, "cs_scLowest"),
        surfaceContainerLow = animColor(target.surfaceContainerLow, "cs_scLow"),
        surfaceContainer = animColor(target.surfaceContainer, "cs_sc"),
        surfaceContainerHigh = animColor(target.surfaceContainerHigh, "cs_scHigh"),
        surfaceContainerHighest = animColor(target.surfaceContainerHighest, "cs_scHighest"),
        outline = animColor(target.outline, "cs_outline"),
        outlineVariant = animColor(target.outlineVariant, "cs_outlineVariant")
    )
}

@Composable
private fun animatePrintPalette(
    target: PrintThemePalette,
    animatedColorScheme: ColorScheme
): PrintThemePalette {
    return target.copy(
        colorScheme = animatedColorScheme,
        desktopBackdrop = animColor(target.desktopBackdrop, "p_backdrop"),
        coatedCardColors = target.coatedCardColors.mapIndexed { i, c -> animColor(c, "p_cc_$i") },
        coatedCardInks = target.coatedCardInks.mapIndexed { i, c -> animColor(c, "p_ci_$i") },
        coatedCardSecondaryInks = target.coatedCardSecondaryInks.mapIndexed { i, c -> animColor(c, "p_csi_$i") },
        coatedCardSpots = target.coatedCardSpots.mapIndexed { i, c -> animColor(c, "p_cs_$i") },
        coatedCardOnSpots = target.coatedCardOnSpots.mapIndexed { i, c -> animColor(c, "p_cos_$i") },
        kraftFolderColors = target.kraftFolderColors.mapIndexed { i, c -> animColor(c, "p_kf_$i") },
        kraftInk = animColor(target.kraftInk, "p_ki"),
        kraftSecondaryInk = animColor(target.kraftSecondaryInk, "p_ksi"),
        spotAccent = animColor(target.spotAccent, "p_spot"),
        onSpotAccent = animColor(target.onSpotAccent, "p_onSpot"),
        globalInk = animColor(target.globalInk, "p_gInk"),
        globalSecondaryInk = animColor(target.globalSecondaryInk, "p_gSubInk"),
        hairline = animColor(target.hairline, "p_hairline"),
        paperShadow = animColor(target.paperShadow, "p_shadow"),
        paperSheen = animColor(target.paperSheen, "p_sheen"),
        paperGrainTint = animColor(target.paperGrainTint, "p_grain"),
        dockSurface = animColor(target.dockSurface, "p_dock")
    )
}
