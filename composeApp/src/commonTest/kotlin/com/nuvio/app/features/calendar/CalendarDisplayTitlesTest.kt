package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class CalendarDisplayTitlesTest {
    private val row = CalendarSeries(
        contentId = "kitsu:123", contentType = "series", name = "Romaji",
        episodes = listOf(CalendarEpisode("kitsu:123:1", 1, 1, released = "2026-12-06")),
        fetchedAt = 123L, nextRefreshAt = 456L,
    )

    private fun item(name: String, type: String = "series", id: String = row.contentId) =
        LibraryItem(id = id, type = type, name = name, savedAtEpochMs = 0L)

    @Test
    fun libraryTitleOnlyChangesPresentation() {
        val display = calendarSeriesWithLibraryTitles(listOf(row), listOf(item("English"))).single()
        assertEquals(row.copy(name = "English"), display)
        assertEquals("Romaji", row.name)
    }

    @Test
    fun blankOrDifferentIdentityKeepsProviderTitle() {
        assertSame(row, calendarSeriesWithLibraryTitles(listOf(row), listOf(
            item(" "), item("Wrong type", type = "movie"), item("Wrong ID", id = "kitsu:456"),
        )).single())
        assertSame(row, calendarSeriesWithLibraryTitles(listOf(row), emptyList()).single())
    }
}
