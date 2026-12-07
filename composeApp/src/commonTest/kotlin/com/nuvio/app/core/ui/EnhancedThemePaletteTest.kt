package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnhancedThemePaletteTest {
    private val expected = mapOf(
        AppTheme.MESSENGER to listOf(0x006DFF, 0x168AFF, 0x00A8FF, 0x38BDF8, 0x5CC8FF, 0x8AD8FF),
        AppTheme.AMETHYST to listOf(0x6D28D9, 0x7C3AED, 0x9333EA, 0xA855F7, 0xC084FC, 0xD8B4FE),
        AppTheme.BLOSSOM to listOf(0xDB2777, 0xEC4899, 0xF472B6, 0xFDA4AF, 0xF43F7D, 0xFB7185),
        AppTheme.LAGOON to listOf(0x0891B2, 0x06B6D4, 0x22D3EE, 0x14B8A6, 0x2DD4BF, 0x5EEAD4),
        AppTheme.SUNSET to listOf(0xF43F5E, 0xFB7185, 0xFDA4AF, 0xF97316, 0xFB923C, 0xFDBA74),
    )

    @Test
    fun adaptedPresetsUseExactOpaqueStopsAndMatchingNativeAccent() {
        val backgrounds = listOf(0x090E15, 0x0F0B14, 0x120A10, 0x081110, 0x120C09)
        val focusRings = listOf(0x38BDF8, 0xA855F7, 0xF472B6, 0x2DD4BF, 0xFB7185)
        assertEquals(expected.size, expected.keys.map { it.labelRes }.distinct().size)
        expected.entries.forEachIndexed { index, (theme, stops) ->
            val palette = ThemeColors.getColorPalette(theme)
            assertEquals(stops, palette.accentGradient.map { it.toArgb() and 0xFFFFFF }, theme.name)
            assertTrue(palette.accentGradient.all { it.alpha == 1f }, theme.name)
            assertEquals(backgrounds[index], palette.background.toArgb() and 0xFFFFFF, theme.name)
            assertEquals(focusRings[index], palette.focusRing.toArgb() and 0xFFFFFF, theme.name)
            assertEquals(palette.secondary.toArgb() and 0xFFFFFF, palette.nativeAccentHex.drop(1).toInt(16))
            assertTrue(palette.accentBrush() !is SolidColor, theme.name)
        }
    }

    @Test
    fun adaptedPresetsKeepReadableForegroundsAndFocusInBothBackgroundModes() {
        expected.keys.forEach { theme ->
            val palette = ThemeColors.getColorPalette(theme)
            val normal = defaultNuvioThemeTokens(palette, amoled = false, colorScheme = null).colors
            val amoled = defaultNuvioThemeTokens(palette, amoled = true, colorScheme = null).colors
            assertEquals(palette.background, normal.background)
            assertEquals(Color.Black, amoled.background)
            assertNotEquals(normal.background, amoled.background)
            assertEquals(normal.surfaceCard, amoled.surfaceCard)
            assertEquals(normal.accent, amoled.accent)
            assertEquals(normal.focusRing, amoled.focusRing)
            assertTrue(contrast(normal.onAccent, normal.accent) >= 4.5, theme.name)
            assertTrue(contrast(palette.onSecondaryVariant, palette.secondaryVariant) >= 4.5, theme.name)
            for (surface in listOf(normal.background, amoled.background, normal.surface, normal.surfaceCard)) {
                assertTrue(contrast(normal.textPrimary, surface) >= 4.5, theme.name)
                assertTrue(contrast(normal.textMuted, surface) >= 4.5, theme.name)
                assertTrue(contrast(normal.focusRing, surface) >= 3, theme.name)
            }
            // Focused containers use onPrimaryContainer (the primary light text for dark surfaces).
            assertTrue(contrast(normal.textPrimary, palette.focusBackground) >= 4.5, theme.name)
            assertTrue(contrast(normal.focusRing, palette.focusBackground) >= 3, theme.name)
        }
    }

    @Test
    fun foregroundIconsRemainReadableOnTheirActualFill() {
        expected.keys.forEach { theme ->
            val palette = ThemeColors.getColorPalette(theme)
            val foreground = assertNotNull(palette.accentIconColor)
            val backing = palette.accentIconBackground
            if (backing != null) {
                assertEquals(SolidColor(backing), palette.accentIconBrush())
                assertTrue(contrast(foreground, backing) >= 3, theme.name)
            } else {
                assertEquals(palette.accentBrush(), palette.accentIconBrush())
                palette.accentGradient.zipWithNext().forEach { (first, last) ->
                    for (step in 0..16) {
                        assertTrue(contrast(foreground, lerp(first, last, step / 16f)) >= 3, theme.name)
                    }
                }
            }
        }
    }

    @Test
    fun oldSerializedNamesAndOrdinalsStayCompatible() {
        val oldNames = listOf(
            "GOLD", "JADE", "ROSE_GOLD", "ARCTIC_BLUE", "GRAPHITE", "CUSTOM", "CRIMSON",
            "OCEAN", "VIOLET", "EMERALD", "AMBER", "ROSE", "WHITE",
        )
        val oldPrimaryColors = listOf(
            0xE8A91C, 0x22D37C, 0xEC70A9, 0x3185F5, 0xAAB2BE, null, 0xE53935,
            0x1E88E5, 0x8E24AA, 0x43A047, 0xFB8C00, 0xD81B60, 0xF5F5F5,
        )
        for ((ordinal, name) in oldNames.withIndex()) {
            val theme = AppTheme.valueOf(name)
            assertEquals(ordinal, theme.ordinal)
            val palette = ThemeColors.getColorPalette(theme)
            oldPrimaryColors[ordinal]?.let { assertEquals(it, palette.secondary.toArgb() and 0xFFFFFF, name) }
            assertNull(palette.accentIconColor)
            assertNull(palette.accentIconBackground)
            assertEquals(palette.accentBrush(), palette.accentIconBrush())
        }
        assertEquals(expected.keys.toList(), AppTheme.entries.drop(oldNames.size))
    }

    private fun contrast(a: Color, b: Color): Double {
        val light = maxOf(a.luminance(), b.luminance())
        val dark = minOf(a.luminance(), b.luminance())
        return (light + 0.05) / (dark + 0.05)
    }
}
