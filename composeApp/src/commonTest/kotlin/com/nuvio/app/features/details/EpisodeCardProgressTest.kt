package com.nuvio.app.features.details

import com.nuvio.app.features.anilist.ANILIST_SOURCE_NEXT
import com.nuvio.app.features.details.components.episodeCardProgressFraction
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EpisodeCardProgressTest {
    private val entry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = "fixture",
        parentMetaType = "series",
        videoId = "fixture:1:1",
        title = "Fixture",
        lastPositionMs = 0L,
        durationMs = 0L,
        lastUpdatedEpochMs = 0L,
    )

    @Test fun realPartialProgressUsesPercentOrPosition() {
        assertEquals(0.28f, episodeCardProgressFraction(entry.copy(source = "simkl_playback", progressPercent = 28f), false))
        assertEquals(0.28f, episodeCardProgressFraction(entry.copy(source = "trakt_playback", progressPercent = 28f), false))
        for (source in listOf("local", "anilist_local")) {
            assertEquals(0.25f, episodeCardProgressFraction(entry.copy(source = source, lastPositionMs = 15_000L, durationMs = 60_000L), false))
        }
    }

    @Test fun syntheticMissingInvalidAndWatchedProgressStayHidden() {
        assertNull(episodeCardProgressFraction(null, false))
        assertNull(episodeCardProgressFraction(entry, false))
        assertNull(episodeCardProgressFraction(entry.copy(lastPositionMs = 10_000L), false))
        assertNull(episodeCardProgressFraction(entry.copy(source = ANILIST_SOURCE_NEXT, durationMs = 60_000L, progressPercent = 0.1f), false))
        for (value in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, 90f, 100f, 101f)) {
            assertNull(episodeCardProgressFraction(entry.copy(progressPercent = value), false))
        }
        assertNull(episodeCardProgressFraction(entry.copy(progressPercent = 28f, isCompleted = true), false))
        assertNull(episodeCardProgressFraction(entry.copy(progressPercent = 28f), true))
    }
}
