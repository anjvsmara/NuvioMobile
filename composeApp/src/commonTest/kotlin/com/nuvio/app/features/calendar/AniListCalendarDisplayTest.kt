package com.nuvio.app.features.calendar

import com.nuvio.app.features.anilist.AniListAiringStamp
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
    fun syntheticEpisodeUsesSeriesArtworkWithoutPretendingItIsAnEpisodeStill() {
        val libraryItem = item().copy(poster = "library-poster", banner = "library-banner")
        val originalSeries = series(9).copy(background = "provider-banner")
        val result = calendarSeriesForAniListDisplay(
            listOf(originalSeries), listOf(libraryItem), projection(),
        ).single()
        assertEquals("provider-banner", result.background)
        assertEquals("library-poster", result.poster)
        assertEquals(null, result.episodes.last().thumbnail)
        assertEquals(originalSeries.episodes.single(), result.episodes.first())
        val displayOnly = calendarSeriesForAniListDisplay(
            emptyList(), listOf(libraryItem), projection(),
        ).single()
        assertEquals("library-banner", displayOnly.background)
        assertEquals(null, displayOnly.episodes.single().thumbnail)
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
    @Test
    fun completeScheduleAddsMultipleMissingEpisodesWithinCalendarWindow() {
        val timestamp = Instant.parse(date).epochSeconds
        val today = calendarToday(timestamp * 1_000L)
        val complete = mapOf(42L to mapOf(
            9 to AniListAiringStamp(42, 9, timestamp - 3 * 86_400L),
            10 to AniListAiringStamp(42, 10, timestamp),
            11 to AniListAiringStamp(42, 11, timestamp + 7 * 86_400L),
            12 to AniListAiringStamp(42, 12, timestamp + 130 * 86_400L),
        ))
        val raw = listOf(series(10))
        val output = calendarSeriesForAniListDisplay(raw, listOf(item()), projection(), complete, today).single()
        assertEquals(listOf(10, 11), output.episodes.map { it.episode })
        assertEquals(listOf(original), raw.single().episodes.map { it.released })
        assertTrue(calendarSeriesForAniListDisplay(
            emptyList(), listOf(item()), projection(), mapOf(42L to emptyMap()), today,
        ).isEmpty())
        assertTrue(calendarSeriesForAniListDisplay(
            emptyList(), listOf(item()), projection("PAUSED"), complete, today,
        ).isEmpty())
    }
}
