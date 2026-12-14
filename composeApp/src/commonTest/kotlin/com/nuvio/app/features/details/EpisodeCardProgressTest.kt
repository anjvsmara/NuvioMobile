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

    @Test fun aniListFallbackRequiresUniqueScopedEpisode() {
        val first = MetaVideo(id = "fixture:one", title = "First", season = 1, episode = 1)
        val second = MetaVideo(id = "fixture:two", title = "Second", season = 1, episode = 2)
        val local = entry.copy(source = "anilist_local", videoId = "legacy:one",
            seasonNumber = 1, episodeNumber = 1, lastPositionMs = 15_000L, durationMs = 60_000L)
        fun result(rows: List<WatchProgressEntry> = listOf(local), videos: List<MetaVideo> = listOf(first, second)) =
            aniListEpisodeBarFallbacks("fixture", videos, rows)[first.id]
        assertEquals(local, result())
        assertEquals(0.25f, episodeCardProgressFraction(result(), false))
        assertNull(episodeCardProgressFraction(result(), true))
        assertNull(result(rows = listOf(local.copy(parentMetaId = "other"))))
        assertNull(result(rows = listOf(local.copy(seasonNumber = 2))))
        assertNull(result(rows = listOf(local, local.copy(videoId = "another"))))
        assertNull(result(videos = listOf(first, first.copy(id = "duplicate"))))
        assertNull(result(videos = listOf(first, first.copy(episode = 2))))
        assertNull(result(rows = listOf(local.copy(videoId = second.id))))
        assertNull(result(rows = listOf(local.copy(videoId = "fixture:1:2"))))
        assertNull(result(rows = listOf(local, local.copy(episodeNumber = 2))))
        assertNull(result(rows = listOf(local.copy(isCompleted = true))))
        assertNull(result(rows = listOf(local.copy(source = ANILIST_SOURCE_NEXT))))
        assertNull(result(rows = listOf(local.copy(progressPercent = Float.NaN))))
        assertNull(result(rows = listOf(local.copy(progressPercent = Float.POSITIVE_INFINITY))))
        assertNull(result(rows = emptyList()))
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
