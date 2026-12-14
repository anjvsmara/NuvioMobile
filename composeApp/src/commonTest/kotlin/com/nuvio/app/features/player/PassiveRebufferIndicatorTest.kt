package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PassiveRebufferIndicatorTest {
    @Test
    fun showsOnlyForOngoingBufferingWithoutAnExistingControlSpinner() {
        val buffering = PlayerPlaybackSnapshot(isLoading = true, isOpening = false)
        fun visible(
            snapshot: PlayerPlaybackSnapshot = buffering,
            playing: Boolean = true,
            loaded: Boolean = true,
            error: Boolean = false,
            pip: Boolean = false,
            control: Boolean = false,
        ): Boolean = shouldShowPassiveRebufferIndicator(snapshot, playing, loaded, error, pip, control)
        assertTrue(visible())
        assertFalse(visible(control = true))
        assertFalse(visible(playing = false))
        assertFalse(visible(loaded = false))
        assertFalse(visible(error = true))
        assertFalse(visible(pip = true))
        assertFalse(visible(buffering.copy(isLoading = false)))
        assertFalse(visible(buffering.copy(isOpening = true)))
        assertFalse(visible(buffering.copy(isEnded = true)))
    }

    @Test
    fun sharedRebufferIsIndependentOfControlsAndPreservesEligibility() {
        val buffering = PlayerPlaybackSnapshot(isLoading = true, isOpening = false)
        fun shared(
            snapshot: PlayerPlaybackSnapshot = buffering,
            playing: Boolean = true,
            loaded: Boolean = true,
            error: Boolean = false,
            pip: Boolean = false,
            folded: Boolean = false,
        ) = shouldUseSharedRebufferIndicator(snapshot, playing, loaded, error, pip, folded)
        assertTrue(shared())
        assertFalse(shared(folded = true))
        assertFalse(shared(playing = false))
        assertFalse(shared(loaded = false))
        assertFalse(shared(error = true))
        assertFalse(shared(pip = true))
        assertFalse(shared(buffering.copy(isLoading = false)))
        assertFalse(shared(buffering.copy(isOpening = true)))
        assertFalse(shared(buffering.copy(isEnded = true)))
    }

    @Test
    fun startupSharesIndicatorOnlyWhenArtworkIsDisabledAndEligible() {
        for (opening in listOf(false, true)) {
            for (playing in listOf(false, true)) {
                for (loading in listOf(false, true)) {
                    for (ended in listOf(false, true)) {
                        for (error in listOf(false, true)) {
                            for (pip in listOf(false, true)) {
                                for (folded in listOf(false, true)) {
                                    for (artwork in listOf(false, true)) {
                                        val expected = !artwork && playing && loading && !ended && !error && !pip && !folded
                                        assertEquals(expected, shouldUseSharedRebufferIndicator(
                                            PlayerPlaybackSnapshot(isLoading = loading, isOpening = opening, isEnded = ended),
                                            playing, false, error, pip, folded, showLoadingOverlay = artwork,
                                        ))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun ongoingRebufferIsUnchangedWithArtworkDisabled() {
        val buffering = PlayerPlaybackSnapshot(isLoading = true, isOpening = false)
        for (artwork in listOf(false, true)) {
            assertTrue(shouldUseSharedRebufferIndicator(buffering, true, true, false, false, false, artwork))
            assertFalse(shouldUseSharedRebufferIndicator(buffering.copy(isOpening = true), true, true, false, false, false, artwork))
            assertFalse(shouldUseSharedRebufferIndicator(buffering, true, true, false, false, true, artwork))
        }
    }

    @Test
    fun controlOwnershipCoversModernLegacyAndFoldVisibility() {
        for (visible in listOf(false, true)) {
            for (locked in listOf(false, true)) {
                for (folded in listOf(false, true)) {
                    for (panelOpen in listOf(false, true)) {
                        for (legacyInfo in listOf(false, true)) {
                            for (pip in listOf(false, true)) {
                                val expected = visible && !locked && !pip &&
                                    (if (folded) !panelOpen else !legacyInfo)
                                assertEquals(expected, playerControlsOwnLoadingIndicator(visible, locked, folded, panelOpen, legacyInfo, pip))
                            }
                        }
                    }
                }
            }
        }
    }
}
