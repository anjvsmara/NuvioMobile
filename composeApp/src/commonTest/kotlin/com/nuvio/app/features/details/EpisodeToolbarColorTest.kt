package com.nuvio.app.features.details

import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.details.components.episodeToolbarContainerColor
import kotlin.test.Test
import kotlin.test.assertEquals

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
    fun rejectsAPaletteThatMakesEitherToolbarLabelHardToRead() {
        assertEquals(Color.Black, episodeToolbarContainerColor(
            MetaScreenBackgroundMode.DominantColor, Color.Black, Color.DarkGray, Color(0xFF808080),
            Color.White, Color(0xFFBBBBBB),
        ))
        assertEquals(Color.White, episodeToolbarContainerColor(
            MetaScreenBackgroundMode.Cinematic, Color.White, Color(0xFF626262), Color.White,
            Color.Black, Color(0xFF3F3F3F),
        ))
    }
}
