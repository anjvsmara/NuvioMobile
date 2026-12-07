package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarCustomPosterShapeTest {
    private val entry = CalendarEntry("show|video", "kitsu:42", "series", "Show", "poster", "banner",
        CalendarEpisode("video", 1, 2, released = "2026-12-07", thumbnail = "still"), 0L)

    @Test
    fun trueStillIsNotSubstitutedAndSeriesFallbackKeepsBlurPolicy() {
        assertNull(calendarCustomPosterShape(entry, calendarRowArtwork(entry, true, true).image))
        assertEquals("landscape", calendarCustomPosterShape(entry, calendarRowArtwork(entry, true, false).image))
        val fallback = entry.copy(background = null, episode = entry.episode.copy(thumbnail = null))
        val artwork = calendarRowArtwork(fallback, true, true)
        assertTrue(artwork.blur)
        assertEquals("poster", calendarCustomPosterShape(fallback, artwork.image))
        assertNull(calendarCustomPosterShape(fallback, null))
    }
}
