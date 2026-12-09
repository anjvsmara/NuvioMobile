package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerNextEpisodeRulesTest {
    private fun outro(startSec: Double, endSec: Double) =
        SkipInterval(startTime = startSec, endTime = endSec, type = "outro", provider = "introdb")

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByAnExplicitScene() {
        val intervals = listOf(
            outro(startSec = 2_400.0, endSec = 2_520.0),
            SkipInterval(startTime = 2_525.0, endTime = 2_580.0, type = "post-credits", provider = "introdb"),
        )
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun postCreditsSkipStartsAtTheOutroFollowedByALongTail() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_520.0))
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWhenTheOutroEndsAtTheFileEnd() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_598.0))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun noPostCreditsSkipWithoutCreditsIntervals() {
        val intervals = listOf(
            SkipInterval(startTime = 60.0, endTime = 150.0, type = "intro", provider = "introdb"),
        )
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun invalidOrUnknownTimingDoesNotPreload() {
        val scene = SkipInterval(startTime = 2_525.0, endTime = 2_580.0, type = "post-credits", provider = "introdb")
        val malformed = listOf(
            outro(-1.0, 2_520.0),
            outro(2_500.0, 2_499.0),
            outro(Double.NaN, 2_520.0),
            outro(Double.POSITIVE_INFINITY, 2_520.0),
            outro(2_400.0, Double.NaN),
            outro(2_600.0, 2_700.0),
            outro(2_400.0, Double.MAX_VALUE),
        )
        for (interval in malformed) {
            assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(listOf(interval, scene), 2_600_000L))
            assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(
                listOf(interval, scene, outro(2_400.0, 2_520.0)), 2_600_000L,
            ))
        }
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(listOf(outro(2_400.0, 2_520.0), scene), 0L))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(listOf(outro(10.0, 20.0)), 60_000L))
    }
}
