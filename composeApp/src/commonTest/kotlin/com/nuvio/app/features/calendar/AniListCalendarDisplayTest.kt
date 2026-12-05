package com.nuvio.app.features.calendar

import com.nuvio.app.features.anilist.AniListAiringEpisode
import com.nuvio.app.features.anilist.AniListEntry
import com.nuvio.app.features.anilist.AniListListStatus
import com.nuvio.app.features.anilist.AniListMapping
import com.nuvio.app.features.anilist.AniListMedia
import com.nuvio.app.features.anilist.AniListMediaStatus
import com.nuvio.app.features.anilist.AniListProjection
import com.nuvio.app.features.anilist.AniListSyncSnapshot
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.simkl.SimklAnimeIdPreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Instant

class AniListCalendarDisplayTest {
    private val date = "2026-12-05T16:30:00Z"
    private val original = "2026-12-06"
    private val id = "kitsu:123"

    private fun projection(status: String = AniListListStatus.CURRENT): AniListProjection {
        val entry = AniListEntry(
            id = 42L, mediaId = 42L, status = status, progress = 9,
            media = AniListMedia(
                id = 42L, episodes = 12, status = AniListMediaStatus.RELEASING, format = "TV",
                nextAiringEpisode = AniListAiringEpisode(10, Instant.parse(date).epochSeconds),
            ),
        )
        return AniListProjection(
            AniListSyncSnapshot(1L, entries = listOf(entry), mappings = mapOf(42L to AniListMapping(42, kitsu = 123))),
            SimklAnimeIdPreference.KITSU,
        )
    }

    private fun item(provider: String = "anilist") = LibraryItem(
        id = id, type = "series", name = "Example", trackingProviderId = provider,
        trackingProviderItemId = "anilist:42", savedAtEpochMs = 0L,
    )

    private fun series(number: Int, videoId: String = "$id:$number") = CalendarSeries(
        contentId = id, contentType = "series", name = "Example",
        episodes = listOf(CalendarEpisode(videoId, 1, number, released = original)),
        fetchedAt = 123L, nextRefreshAt = 456L,
    )

    @Test
    fun noVerifiedProjectionReturnsOriginalList() {
        val raw = listOf(series(10))
        assertSame(raw, calendarSeriesForAniListDisplay(raw, listOf(item()), null))
    }

    @Test
    fun exactEpisodeChangesOnlyDisplayAndRetainsMetadata() {
        val raw = listOf(series(10))
        val output = calendarSeriesForAniListDisplay(raw, listOf(item()), projection()).single()
        assertEquals(date, output.episodes.single().released)
        assertEquals(raw.single().copy(episodes = listOf(raw.single().episodes.single().copy(released = date))), output)
        assertEquals(original, raw.single().episodes.single().released)
    }

    @Test
    fun missingNextEpisodeCanBeShownWithoutWritingIntoRawSeries() {
        val raw = listOf(series(9))
        val output = calendarSeriesForAniListDisplay(raw, listOf(item()), projection()).single()
        assertEquals(listOf(9, 10), output.episodes.map { it.episode })
        assertEquals(listOf(original, date), output.episodes.map { it.released })
        assertEquals(listOf(9), raw.single().episodes.map { it.episode })
        val empty = calendarSeriesForAniListDisplay(emptyList(), listOf(item()), projection()).single()
        assertEquals(date, empty.episodes.single().released)
    }

    @Test
    fun noSyntheticEpisodeForPausedDroppedOrOtherProvider() {
        assertTrue(calendarSeriesForAniListDisplay(emptyList(), listOf(item()), projection("PAUSED")).isEmpty())
        assertTrue(calendarSeriesForAniListDisplay(emptyList(), listOf(item()), projection("DROPPED")).isEmpty())
        assertTrue(calendarSeriesForAniListDisplay(emptyList(), listOf(item("simkl")), projection()).isEmpty())
    }

    @Test
    fun unmatchedVideoIdFallsBackAndDoesNotDuplicateEpisodeCoordinates() {
        val raw = listOf(series(10, "unmatched"))
        assertEquals(raw, calendarSeriesForAniListDisplay(raw, listOf(item()), projection()))
    }
}
