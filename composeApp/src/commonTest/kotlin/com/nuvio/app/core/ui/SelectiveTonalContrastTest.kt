package com.nuvio.app.core.ui

import kotlin.test.assertEquals
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.nuvio.app.features.settings.settingsTonalFill
import com.nuvio.app.features.settings.episodeCardStyleFill
import kotlin.test.Test
import kotlin.test.assertTrue

class SelectiveTonalContrastTest {
    @Test
    fun tonalOptionsKeepTextReadableOnEveryThemeAndAmoled() {
        for (theme in AppTheme.entries) {
            val palette = ThemeColors.getColorPalette(theme)
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(palette, amoled, null).colors
                val inactive = settingsTonalFill(colors.surface, colors.accent, selected = false)
                val active = settingsTonalFill(colors.surface, colors.accent, selected = true)
                assertTrue(contrast(inactive, colors.surface) >= InactiveChoiceContrast - 0.01f, "Inactive separation $theme")
                assertTrue(contrast(active, colors.surface) >= ActiveChoiceContrast - 0.01f, "Active separation $theme")
                assertTrue(contrast(tonalChoiceForeground(inactive, colors.textMuted).compositeOver(inactive), inactive) >= 4.5f, "Inactive label $theme")
                assertTrue(contrast(tonalChoiceForeground(active, colors.textPrimary).compositeOver(active), active) >= 4.5f, "Selected label $theme")
                val libraryInactive = tonalChoiceFill(colors.background, colors.accent, false)
                val libraryActive = tonalChoiceFill(colors.background, colors.accent, true)
                assertTrue(contrast(libraryInactive, colors.background) >= InactiveChoiceContrast - 0.01f, "Library inactive $theme")
                assertTrue(contrast(libraryActive, colors.background) >= ActiveChoiceContrast - 0.01f, "Library active $theme")
                assertTrue(contrast(libraryActive, libraryInactive) >= 1.3f, "Library selected separation $theme")
                assertTrue(contrast(tonalChoiceForeground(libraryActive, colors.textPrimary).compositeOver(libraryActive), libraryActive) >= 4.5f, "Library selected label $theme")
                assertTrue(contrast(tonalChoiceForeground(libraryInactive, colors.textMuted).compositeOver(libraryInactive), libraryInactive) >= 4.5f, "Library inactive label $theme")
            }
        }
    }

    @Test
    fun navigationGlassLabelAndSelectedFillRetainContrast() {
        val whiteArtwork = Color.White
        for (tint in listOf(Color.White, Color.Black, Color(0xFFB45309))) {
            assertTrue(contrast(Color.White, artworkGlassTint(tint).compositeOver(whiteArtwork)) >= 4.5f)
        }
        for (theme in AppTheme.entries) {
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(ThemeColors.getColorPalette(theme), amoled, null).colors
                val fill = navigationGlassSelectedFill(colors.background, colors.accent)
                assertTrue(contrast(Color.White, fill) >= 4.5f, "Glass label $theme")
                assertTrue(contrast(colors.accent.withAccentLuminance(0.37f), fill) >= 3f, "Glass outline $theme")
            }
        }
    }

    @Test
    fun inputFillFollowsThemeSurfaceAndRemainsReadable() {
        for (theme in AppTheme.entries) {
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(ThemeColors.getColorPalette(theme), amoled, null).colors
                for (parent in listOf(colors.background, colors.surface, colors.surfaceCard, colors.surfaceSheet, colors.surfaceDialog, Color.Black, Color.White, Color(0xFF151515))) {
                    val fill = inputTonalFill(parent, colors.accent)
                    assertTrue(contrast(fill, parent) >= InputFillContrast - 0.01f, "Input $theme")
                    assertTrue(contrast(tonalChoiceForeground(fill, colors.textPrimary).compositeOver(fill), fill) >= 4.5f, "Input text $theme")
                    assertTrue(contrast(tonalChoiceForeground(fill, colors.textMuted).compositeOver(fill), fill) >= 4.5f, "Input placeholder $theme")
                    assertEquals(Color.Transparent, inputTonalOutline(fill, parent, colors.accent))
                    val fallback = inputTonalOutline(parent, parent, colors.accent)
                    assertTrue(contrast(fallback.compositeOver(parent), parent) >= 4.5f, "Input boundary fallback $theme")
                }
            }
        }
    }

    @Test
    fun episodeCardInactiveFillFollowsTheActualSettingsSurface() {
        for (theme in AppTheme.entries) {
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(ThemeColors.getColorPalette(theme), amoled, null).colors
                val inactive = episodeCardStyleFill(colors.surface, colors.accent, false)
                assertEquals(settingsTonalFill(colors.surface, colors.accent, false), inactive)
                assertTrue(contrast(inactive, colors.surface) >= InactiveChoiceContrast - 0.01f)
                assertTrue(contrast(tonalChoiceForeground(inactive, colors.textPrimary).compositeOver(inactive), inactive) >= 4.5f)
                assertTrue(contrast(tonalChoiceForeground(inactive, colors.textMuted).compositeOver(inactive), inactive) >= 4.5f)
                val active = episodeCardStyleFill(colors.surface, colors.accent, true)
                assertEquals(settingsTonalFill(colors.surface, colors.accent, true), active)
                assertTrue(contrast(active, inactive) >= 1.3f)
                assertTrue(contrast(tonalChoiceForeground(active, colors.textPrimary).compositeOver(active), active) >= 4.5f)
            }
        }
        val blackParent = episodeCardStyleFill(Color.Black, Color.Black, false)
        assertEquals(settingsTonalFill(Color.Black, Color.Black, false), blackParent)
        assertTrue(contrast(blackParent, Color.Black) >= InactiveChoiceContrast - 0.01f)
    }

    @Test
    fun unifiedChoiceAccentIsReadableAcrossThemesAndParentSurfaces() {
        for (theme in AppTheme.entries) {
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(ThemeColors.getColorPalette(theme), amoled, null).colors
                for (parent in listOf(colors.background, colors.surface, colors.surfaceDialog, colors.surfaceSheet)) {
                    for (accent in listOf(colors.accent, Color.Black, Color.White, Color(0xFF021326), Color(0xFF5ED4D8))) {
                        val active = tonalChoiceFill(parent, accent, true)
                        val inactive = tonalChoiceFill(parent, accent, false)
                        assertTrue(contrast(tonalChoiceAccent(active, accent), active) >= 4.5f, "Selected accent $theme")
                        assertTrue(contrast(tonalChoiceLabel(inactive, accent, colors.textMuted, false).compositeOver(inactive), inactive) >= 4.5f)
                        assertEquals(tonalChoiceFill(parent, Color.White, false), inactive)
                        assertEquals(tonalChoiceAccent(active, accent), tonalChoiceLabel(active, accent, colors.textMuted, true))
                    }
                }
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val first = a.luminance()
        val second = b.luminance()
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
}
