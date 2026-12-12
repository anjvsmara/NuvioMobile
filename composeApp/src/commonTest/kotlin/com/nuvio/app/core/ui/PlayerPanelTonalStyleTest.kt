package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.nuvio.app.features.streams.streamCardHasOutline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerPanelTonalStyleTest {
    @Test
    fun playerPanelRowsKeepSelectionAndForegroundContrast() {
        for (theme in AppTheme.entries) {
            for (amoled in listOf(false, true)) {
                val colors = defaultNuvioThemeTokens(ThemeColors.getColorPalette(theme), amoled, null).colors
                for (parent in listOf(colors.surfaceElevated, Color.Black, Color.White)) {
                    for (accent in listOf(colors.accent, Color.Black, Color.White)) {
                        val inactive = tonalChoiceFill(parent, accent, false)
                        val active = tonalChoiceFill(parent, accent, true)
                        assertTrue(choiceContrast(inactive, parent) >= InactiveChoiceContrast - 0.01f)
                        assertTrue(choiceContrast(active, parent) >= ActiveChoiceContrast - 0.01f)
                        assertTrue(choiceContrast(active, inactive) >= 1.1f)
                        for (fill in listOf(inactive, active)) {
                            for (preferred in listOf(colors.textPrimary, colors.textSecondary, colors.textMuted, accent)) {
                                assertTrue(choiceContrast(tonalChoiceForeground(fill, preferred).compositeOver(fill), fill) >= 4.5f)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun explicitStreamOutlinesSurvivePlayerChoiceStyling() {
        for (current in listOf(false, true)) {
            for (outlined in listOf(false, true)) {
                assertEquals(current || outlined, streamCardHasOutline(current, outlined, false))
                assertEquals(outlined, streamCardHasOutline(current, outlined, true))
            }
        }
    }
}
