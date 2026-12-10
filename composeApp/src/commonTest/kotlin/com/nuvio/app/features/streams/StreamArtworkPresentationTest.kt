package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamArtworkPresentationTest {
    @Test
    fun episodeArtworkPrecedesDistinctTitleFallbacks() {
        assertEquals(listOf("episode", "backdrop", "poster"), streamArtworkCandidates(true, "episode", "backdrop", "poster"))
        assertEquals(listOf("episode", "poster"), streamArtworkCandidates(true, "episode", "episode", "poster"))
        assertEquals(listOf("backdrop"), streamArtworkCandidates(true, " ", "backdrop", null))
        assertEquals(emptyList(), streamArtworkCandidates(true, null, "", " "))
        assertEquals(listOf("backdrop", "poster"), streamArtworkCandidates(false, "episode", "backdrop", "poster"))
    }

    @Test
    fun staleFailuresCannotSkipTheNextArtwork() {
        assertEquals(1, nextStreamArtworkIndex(0, 0, 3))
        assertEquals(1, nextStreamArtworkIndex(1, 0, 3))
        assertEquals(2, nextStreamArtworkIndex(1, 1, 3))
        assertEquals(3, nextStreamArtworkIndex(2, 2, 3))
        assertEquals(3, nextStreamArtworkIndex(3, 3, 3))
    }

    @Test
    fun unsupportedRenderBlurRequiresPreparedPixelsOnlyWhenSpoilerBlurIsActive() {
        assertTrue(streamHeaderUsesPreparedArtwork(true, false))
        assertFalse(streamHeaderUsesPreparedArtwork(true, true))
        assertFalse(streamHeaderUsesPreparedArtwork(false, false))
        assertFalse(streamHeaderUsesPreparedArtwork(false, true))
    }
}
