package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarWatchedSourceTest {
    private val entry = CalendarEntry("show|video", "show", "series", "Show", null, null,
        CalendarEpisode("video", 1, 1, released = "2026-12-06"), 0)

    @Test
    fun nonSimklCalendarDoesNotConsultSimklHistory() {
        var calls = 0
        assertFalse(CalendarWatched().contains(entry) { _, _ -> calls++; true })
        assertEquals(0, calls)
    }

    @Test
    fun effectiveSimklRetainsAnimeFallback() {
        var calls = 0
        assertTrue(CalendarWatched(allowSimklFallback = true).contains(entry) { videoId, number ->
            calls++
            videoId == "video" && number == 1
        })
        assertEquals(1, calls)
    }

    @Test
    fun localCompletedEpisodeIsIndependentOfSimklFallback() {
        assertTrue(CalendarWatched(completedEpisodes = setOf("show|1|1")).contains(entry) { _, _ -> false })
    }
}
