package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class CalendarAgendaPresentationTest {
    private val today = 10L
    private val yesterday = CalendarDay(9L, emptyList())
    private val tomorrow = CalendarDay(11L, emptyList())

    @Test
    fun placeholderUsesRealDateWithoutRemovingAdjacentDays() {
        val days = listOf(yesterday, tomorrow)
        val presented = calendarAgendaPresentationDays(days, today, false)
        assertEquals(listOf(9L, 10L, 11L), presented.map { it.epochDay })
        assertEquals(0, presented[1].entries.size)
        assertEquals(1, calendarAgendaAnchorRequest(presented, today, false)?.targetIndex)
        assertSame(days, calendarAgendaPresentationDays(days, today, true))
        assertEquals(1, calendarAgendaAnchorRequest(days, today, true)?.targetIndex)
    }

    @Test
    fun sameDayGrowthChangesAnchorRequestButArtworkDoesNot() {
        val episode = CalendarEpisode("video-1", 1, 1, released = "2026-12-06")
        val entry = CalendarEntry("entry-1", "show", "series", "Title", null, null, episode, 0L)
        val before = listOf(CalendarDay(9L, listOf(entry)), CalendarDay(today, emptyList()))
        val artworkOnly = before.map { day -> day.copy(entries = day.entries.map { it.copy(poster = "poster") }) }
        val growth = listOf(
            before[0].copy(entries = listOf(entry, entry.copy(key = "entry-2", episode = CalendarEpisode("video-2", 1, 2, released = "2026-12-06")))),
            before[1],
        )
        val anchor = calendarAgendaAnchorRequest(before, today, false)
        assertEquals(anchor, calendarAgendaAnchorRequest(artworkOnly, today, false))
        kotlin.test.assertNotEquals(anchor, calendarAgendaAnchorRequest(growth, today, false))
    }

    @Test
    fun existingTodayIsNotDuplicatedAndEmptyCompletedHasNoAnchor() {
        val days = listOf(CalendarDay(today, emptyList()), tomorrow)
        assertSame(days, calendarAgendaPresentationDays(days, today, false))
        assertNull(calendarAgendaAnchorRequest(emptyList(), today, true))
    }
}
