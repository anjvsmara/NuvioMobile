package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.nuvio.app.features.settings.episodeCardStyleFill
import com.nuvio.app.features.settings.settingsTonalFill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NeutralSurfaceExperimentTest {
    @Test
    fun neutralRolesStayFixedAcrossPresetsAndCustomAccents() {
        val palettes = AppTheme.entries.map { ThemeColors.getColorPalette(it) } +
            listOf(0, 0xFFFFFF, 0x123456, 0xFF0000, 0x00FF00, 0x0000FF)
                .map { ThemeColors.getColorPalette(AppTheme.CUSTOM, CustomThemeColors.solid(it)) } +
            ThemeColors.getColorPalette(AppTheme.CUSTOM, CustomThemeColors(0, 0xFFFFFF, 0xFF0000))
        for (amoled in listOf(false, true)) {
            val reference = defaultNuvioThemeTokens(palettes.first(), amoled, buildColorScheme(palettes.first(), amoled)).colors
            val schemeReference = buildColorScheme(palettes.first(), amoled)
            for (palette in palettes) {
                val scheme = buildColorScheme(palette, amoled)
                val colors = defaultNuvioThemeTokens(palette, amoled, scheme).colors
                assertEquals(reference.background, colors.background)
                assertEquals(if (amoled) Color.Black else NeutralDarkSurfaces.page, colors.background)
                assertEquals(reference.surface, colors.surface)
                assertEquals(reference.surfaceCard, colors.surfaceCard)
                assertEquals(reference.surfaceSheet, colors.surfaceSheet)
                assertEquals(reference.surfaceDialog, colors.surfaceDialog)
                assertEquals(reference.surfacePopover, colors.surfacePopover)
                assertEquals(reference.textPrimary, colors.textPrimary)
                assertEquals(reference.textMuted, colors.textMuted)
                assertEquals(schemeReference.surfaceContainerLowest, scheme.surfaceContainerLowest)
                assertEquals(schemeReference.surfaceContainerLow, scheme.surfaceContainerLow)
                assertEquals(schemeReference.surfaceContainer, scheme.surfaceContainer)
                assertEquals(schemeReference.surfaceContainerHigh, scheme.surfaceContainerHigh)
                assertEquals(schemeReference.surfaceContainerHighest, scheme.surfaceContainerHighest)
                assertEquals(Color.Transparent, scheme.surfaceTint)
                assertEquals(palette.secondary, scheme.primary)
                for (parent in listOf(colors.background, colors.surface, colors.surfaceCard)) {
                    assertEquals(inputTonalFill(parent, reference.accent), inputTonalFill(parent, colors.accent))
                    assertEquals(tonalChoiceFill(parent, reference.accent, false), tonalChoiceFill(parent, colors.accent, false))
                    val inactive = episodeCardStyleFill(parent, colors.accent, false)
                    val active = episodeCardStyleFill(parent, colors.accent, true)
                    assertEquals(quietChoiceFill(parent, reference.accent, false, QuietChoiceFamily.Card), inactive)
                    assertEquals(quietChoiceFill(parent, colors.accent, true, QuietChoiceFamily.Card), active)
                    assertEquals(Color.White, quietChoiceLabel(active))
                    assertTrue(choiceContrast(quietChoiceLabel(active), active) >= 4.5f)
                    assertTrue(choiceContrast(tonalChoiceAccent(active, colors.accent), active) >= 4.5f)
                    val legacyActive = settingsTonalFill(parent, colors.accent, true)
                    val legacyInactive = settingsTonalFill(parent, colors.accent, false)
                    assertTrue(choiceContrast(legacyActive, legacyInactive) >= 1.3f)
                    assertTrue(choiceContrast(tonalChoiceForeground(legacyActive, colors.textPrimary).compositeOver(legacyActive), legacyActive) >= 4.5f)
                }
            }
        }
    }
}
