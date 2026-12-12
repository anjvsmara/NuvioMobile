package com.nuvio.app.features.details

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.nuvio.app.features.details.components.episodeToolbarForegroundColor
import com.nuvio.app.features.details.components.episodeToolbarContainerColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpisodeToolbarColorTest {
    @Test
    fun shadowTransfersOnlyWhenAnAdaptiveToolbarJoinsTheFloatingHeader() {
        for (mode in listOf(MetaScreenBackgroundMode.Cinematic, MetaScreenBackgroundMode.DominantColor)) {
            assertEquals(1f, episodeHeaderShadowTransferTarget(mode, pinned = true, floatingHeaderVisible = true))
            assertEquals(0f, episodeHeaderShadowTransferTarget(mode, pinned = false, floatingHeaderVisible = true))
            assertEquals(0f, episodeHeaderShadowTransferTarget(mode, pinned = true, floatingHeaderVisible = false))
        }
        assertEquals(0f, episodeHeaderShadowTransferTarget(
            MetaScreenBackgroundMode.Normal, pinned = true, floatingHeaderVisible = true,
        ))
    }

    @Test
    fun usesTheActiveThemeSurfaceOrDominantColorAtReadableContrast() {
        val background = Color(0xFF111111)
        val surface = Color(0xFF282B34)
        val dominant = Color(0xFF3A2944)
        fun color(mode: MetaScreenBackgroundMode) =
            episodeToolbarContainerColor(mode, background, surface, dominant, Color.White, Color(0xFFD1D1D1))

        assertEquals(background, color(MetaScreenBackgroundMode.Normal))
        assertEquals(surface, color(MetaScreenBackgroundMode.Cinematic))
        assertEquals(dominant, color(MetaScreenBackgroundMode.DominantColor))
    }

    @Test
    fun inlineToolbarShowsPageBackdropExceptInNormalMode() {
        val background = Color(0xFF111111)
        fun color(mode: MetaScreenBackgroundMode) = episodeToolbarContainerColor(
            mode, background, Color.DarkGray, Color(0xFF3A2944),
            Color.White, Color(0xFFD1D1D1), pinned = false,
        )
        assertEquals(background, color(MetaScreenBackgroundMode.Normal))
        assertEquals(Color.Transparent, color(MetaScreenBackgroundMode.Cinematic))
        assertEquals(Color.Transparent, color(MetaScreenBackgroundMode.DominantColor))
    }

    @Test
    fun dominantKeepsBackdropAndAdjustsBothLabelsInsteadOfFallingBack() {
        val mode = MetaScreenBackgroundMode.DominantColor
        val dominant = Color(0xFF808080)
        assertEquals(dominant, episodeToolbarContainerColor(
            mode, Color.Black, Color.DarkGray, dominant, Color.White, Color(0xFFBBBBBB),
        ))
        assertEquals(Color.Transparent, episodeToolbarContainerColor(
            mode, Color.Black, Color.DarkGray, dominant, Color.White, Color(0xFFBBBBBB), pinned = false,
        ))
        assertEquals(Color.Black, episodeToolbarForegroundColor(mode, Color.Black, dominant, Color.White))
        assertEquals(Color.Black, episodeToolbarForegroundColor(mode, Color.Black, dominant, Color(0xFFBBBBBB)))
    }

    @Test
    fun foregroundPreservesReadableThemeColorsAndMeetsContrastAcrossPalettes() {
        val mode = MetaScreenBackgroundMode.DominantColor
        for (background in listOf(Color.Black, Color.White)) {
            for (dominant in listOf(background, Color(0xFF333333), Color(0xFF777777), Color(0xFF808080), Color(0xFFEEEEEE), Color(0xFFB06030).copy(alpha = 0.5f))) {
                val effective = dominant.compositeOver(background)
                for (preferred in listOf(Color.Black, Color.White, Color(0xFFBBBBBB), Color.White.copy(alpha = 0.6f))) {
                    fun contrast(text: Color): Float {
                        val a = text.compositeOver(effective).luminance()
                        val b = effective.luminance()
                        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                    }
                    val actual = episodeToolbarForegroundColor(mode, background, dominant, preferred)
                    assertTrue(contrast(actual) >= 4.5f)
                    if (contrast(preferred) >= 4.5f) assertEquals(preferred, actual)
                }
            }
        }
    }

    @Test
    fun normalAndCinematicForegroundsRemainUnchangedAndCinematicRetainsFallback() {
        for (mode in listOf(MetaScreenBackgroundMode.Normal, MetaScreenBackgroundMode.Cinematic)) {
            assertEquals(Color.Red, episodeToolbarForegroundColor(mode, Color.Black, Color.Red, Color.Red))
        }
        assertEquals(Color.White, episodeToolbarContainerColor(
            MetaScreenBackgroundMode.Cinematic, Color.White, Color(0xFF626262), Color.White,
            Color.Black, Color(0xFF3F3F3F),
        ))
    }
}
