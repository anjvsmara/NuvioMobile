package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarPresentationTest {
    private val entry = CalendarEntry(
        "show|video", "show", "series", "Show", "poster", "banner",
        CalendarEpisode("video", 1, 2, released = "2026-12-07", thumbnail = "still"), 0L,
    )

    @Test
    fun initialOverlayWaitsForCurrentBoundSnapshotButNotFullRefresh() {
        assertFalse(calendarDisplayReady(true, false, false))
        assertTrue(calendarDisplayReady(true, true, false))
        assertTrue(calendarDisplayReady(true, false, true))
        assertFalse(calendarDisplayReady(false, true, true))
        assertFalse(calendarDisplayReady(false, false, false))
    }

    @Test
    fun realEpisodeStillBlursOnlyWhenRequestedAndDisplayed() {
        assertEquals(CalendarRowArtwork("still", true), calendarRowArtwork(entry, true, true))
        assertEquals(CalendarRowArtwork("still", false), calendarRowArtwork(entry, false, true))
        assertEquals(CalendarRowArtwork("banner", false), calendarRowArtwork(entry, true, false))
        assertEquals(
            CalendarRowArtwork("still", true),
            calendarRowArtwork(entry.copy(background = null, poster = null), true, false),
        )
    }

    @Test
    fun fallbackAndDuplicateArtworkRemainClear() {
        for (thumbnail in listOf(null, "", "  ", " banner ", "poster")) {
            val row = entry.copy(episode = entry.episode.copy(thumbnail = thumbnail))
            assertFalse(calendarRowArtwork(row, true, true).blur)
        }
        assertEquals(
            CalendarRowArtwork("poster", false),
            calendarRowArtwork(entry.copy(background = " ", episode = entry.episode.copy(thumbnail = null)), true, true),
        )
    }
}
