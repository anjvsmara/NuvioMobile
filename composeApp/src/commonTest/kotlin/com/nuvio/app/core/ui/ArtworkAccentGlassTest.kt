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
            assertTrue(fill.alpha in 0.74f..0.76f)
            assertTrue(fallback.last().alpha in 0.82f..0.84f)
            for (background in listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue)) {
                for (tint in listOf(fill) + fallback) {
                    val composite = tint.compositeOver(background)
                    assertTrue(1.05 / (composite.luminance() + 0.05) >= 4.5, "$accent on $background")
                }
            }
        }
    }

    @Test
    fun neutralGlassAndFallbackRemainReadableWithMoreTransparency() {
        val tints = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue, Color(0xFFB45309), Color(0xFF1C1C1E))
        for (tint in tints) {
            val fill = artworkGlassTint(tint)
            val fallback = artworkStatusFallbackStops(tint)
            assertTrue(fill.alpha in 0.64f..0.66f)
            assertTrue(fallback.first().alpha in 0.69f..0.71f)
            assertTrue(fallback.last().alpha in 0.79f..0.81f)
            for (background in listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue)) {
                for (stop in listOf(fill) + fallback) {
                    assertTrue(1.05 / (stop.compositeOver(background).luminance() + 0.05) >= 4.5, "$tint on $background")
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
