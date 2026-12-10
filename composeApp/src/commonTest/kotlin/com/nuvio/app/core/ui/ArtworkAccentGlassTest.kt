package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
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
    fun softBadgeStopsPreserveWhiteTextContrastAndArtwork() {
        val backgrounds = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue)
        val tints = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue, Color(0xFFB45309), Color(0xFF7C3AED))
        for (tint in tints) {
            for (semantic in listOf(false, true)) {
                val fill = softArtworkBadgeTint(tint, semantic)
                assertTrue(fill.alpha in 0.58f..0.60f)
                for (stop in listOf(fill) + softArtworkBadgeFallbackStops(tint, semantic)) {
                    for (background in backgrounds) {
                        assertTrue(1.05f / (stop.compositeOver(background).luminance() + 0.05f) >= 4.5f)
                    }
                }
            }
        }
        for (theme in AppTheme.entries) {
            val palette = ThemeColors.getColorPalette(theme)
            val colors = if (theme.usesEnhancedAccent) palette.accentStops(AccentRole.Fill) else listOf(palette.secondary)
            for (fallback in listOf(false, true)) {
                val stops = artworkGradientGlassStops(colors, fallback)
                assertTrue(stops.size >= 2)
                assertTrue(stops.all { it.alpha in 0.67f..0.75f })
                for ((first, second) in stops.zipWithNext()) {
                    for (step in 0..20) {
                        val stop = lerp(first, second, step / 20f)
                        for (background in backgrounds) {
                            assertTrue(1.05f / (stop.compositeOver(background).luminance() + 0.05f) >= 4.5f, "$theme step=$step")
                        }
                    }
                }
            }
        }
        val blueStops = artworkGradientGlassStops(ThemeColors.Messenger.accentStops(AccentRole.Fill))
        assertTrue(blueStops.first() != blueStops.last())
    }

    @Test
    fun heroMetadataWhiteFrostPreservesWhiteTextContrast() {
        val fill = heroMetaGlassTint()
        assertTrue(fill.compositeOver(Color.Black).luminance() > softArtworkBadgeTint(Color(0xFF1C1C1E)).compositeOver(Color.Black).luminance())
        for (background in listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue, Color.Yellow)) {
            assertTrue(1.05f / (fill.compositeOver(background).luminance() + 0.05f) >= 4.5f)
        }
    }

    @Test
    fun opaqueEpisodeBadgeUsesReadableThemeFill() {
        for (theme in AppTheme.entries) {
            val palette = ThemeColors.getColorPalette(theme)
            val enhanced = theme.usesEnhancedAccent
            val stops = opaqueEpisodeBadgeStops(palette, enhanced, palette.secondary)
            val foreground = opaqueEpisodeBadgeTextColor(palette.secondary, enhanced)
            assertTrue(stops.all { it.alpha == 1f })
            val samples = if (stops.size == 1) stops else stops.zipWithNext().flatMap { (a, b) ->
                (0..24).map { lerp(a, b, it / 24f) }
            }
            for (fill in samples) {
                val a = foreground.luminance()
                val b = fill.luminance()
                assertTrue((maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f, "$theme $fill")
            }
            if (enhanced) assertTrue(stops.distinct().size > 1)
            else assertEquals(listOf(palette.secondary.copy(alpha = 1f)), stops)
        }
        assertEquals(Color.White, opaqueEpisodeBadgeTextColor(Color.Black, false))
        assertEquals(Color.Black, opaqueEpisodeBadgeTextColor(Color.White, false))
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
