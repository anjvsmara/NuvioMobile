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
