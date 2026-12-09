package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArtworkAccentGlassTest {
    @Test
    fun whiteTextIsReadableOnAllPresetAndCustomAccentsWithOrWithoutBlur() {
        val accents = AppTheme.entries.map { ThemeColors.getColorPalette(it).secondary } +
            listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Cyan, Color.Magenta)
        for (accent in accents) {
            val fill = artworkAccentGlassTint(accent)
            val fallback = artworkAccentGlassFallbackStops(fill)
            assertEquals(fill, fallback.first())
            assertTrue(fill.alpha in 0.83f..0.85f)
            for (background in listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue)) {
                for (tint in listOf(fill) + fallback) {
                    val composite = tint.compositeOver(background)
                    assertTrue(1.05 / (composite.luminance() + 0.05) >= 4.5, "$accent on $background")
                }
            }
        }
    }

    @Test
    fun messengerAndAmethystRemainDistinctFromNeutralGlass() {
        val blue = artworkAccentGlassTint(ThemeColors.Messenger.secondary)
        val purple = artworkAccentGlassTint(ThemeColors.Amethyst.secondary)
        assertTrue(blue.blue > blue.red && blue.blue > blue.green)
        assertTrue(purple.blue > purple.red && purple.red > purple.green)
        assertTrue(blue != purple)
    }
}
