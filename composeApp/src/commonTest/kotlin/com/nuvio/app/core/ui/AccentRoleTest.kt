package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccentRoleTest {
    private val enhanced = listOf(AppTheme.MESSENGER, AppTheme.AMETHYST, AppTheme.BLOSSOM, AppTheme.LAGOON, AppTheme.SUNSET)

    @Test
    fun fiveEnhancedThemesKeepReadableRoleStopsAcrossInterpolation() {
        assertEquals(enhanced, AppTheme.entries.filter { it.usesEnhancedAccent })
        for (theme in enhanced) {
            val palette = ThemeColors.getColorPalette(theme)
            val tokens = defaultNuvioThemeTokens(palette, amoled = false, colorScheme = null).colors
            val surfaces = listOf(
                Color.Black,
                tokens.background,
                tokens.surfaceElevated,
                tokens.surfaceCard,
                tokens.focusBackground,
                lerp(tokens.surfaceSheet, tokens.textPrimary, 0.07f), // Episode page button
                tokens.playerControlsBackground.compositeOver(Color.White),
            )
            for ((role, minimum) in listOf(AccentRole.Fill to 4.5, AccentRole.Foreground to 4.5, AccentRole.Indicator to 3.0)) {
                val stops = palette.accentStops(role)
                assertEquals(palette.accentGradient.size, stops.size)
                assertTrue(stops.distinct().size > 1, "$theme $role")
                val backdrops = if (role == AccentRole.Fill) listOf(Color.Black) else surfaces
                for (surface in backdrops) {
                    for (stop in interpolate(stops)) {
                        assertTrue(contrast(stop, surface) >= minimum, "$theme $role $stop on $surface")
                    }
                }
            }
        }
    }

    @Test
    fun selectedWashKeepsTextAndEssentialIconsReadableOnCompositedSurfaces() {
        for (theme in enhanced) {
            val palette = ThemeColors.getColorPalette(theme)
            val surfaces = listOf(
                Color.Black,
                palette.focusBackground,
                palette.background,
                palette.backgroundElevated,
                palette.backgroundCard,
                palette.backgroundElevated.copy(alpha = 0.82f).compositeOver(palette.backgroundCard),
            )
            val foreground = interpolate(palette.accentStops(AccentRole.Foreground))
            val indicator = interpolate(palette.accentStops(AccentRole.Indicator))
            for (surface in surfaces) {
                for (wash in interpolate(palette.accentStops(AccentRole.Wash))) {
                    val selected = wash.copy(alpha = NuvioTokens.Opacity.selected).compositeOver(surface)
                    assertTrue(contrast(Color(0xFFF5F7F8), selected) >= 4.5, "$theme selected label on $selected")
                    assertTrue(foreground.all { contrast(it, selected) >= 4.5 }, "$theme accent text on $selected")
                    assertTrue(indicator.all { contrast(it, selected) >= 3.0 }, "$theme accent indicator on $selected")
                }
            }
        }
    }

    private fun interpolate(colors: List<Color>) = colors.zipWithNext().flatMap { (a, b) ->
        (0..24).map { lerp(a, b, it / 24f) }
    }

    private fun contrast(foreground: Color, background: Color): Double {
        val a = foreground.compositeOver(background).luminance().toDouble()
        val b = background.luminance().toDouble()
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
}
