package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarAgendaFocusTest {
    private fun days(vararg values: Long) = values.map { CalendarDay(it, emptyList()) }

    @Test
    fun partialPastOnlyDoesNotConsumeInitialFocus() {
        assertNull(calendarAgendaInitialIndex(days(1, 2), 3, false))
        assertEquals(2, calendarAgendaInitialIndex(days(1, 2, 3, 4), 3, false))
    }

    @Test
    fun partialFutureOnlyWaitsForTodayOrEarlierFuture() {
        assertNull(calendarAgendaInitialIndex(days(5, 8), 3, false))
        assertEquals(1, calendarAgendaInitialIndex(days(2, 4, 5), 3, true))
    }

    @Test
    fun completedRefreshPrefersTodayThenNextThenLatestPast() {
        assertEquals(1, calendarAgendaInitialIndex(days(2, 3, 4), 3, true))
        assertEquals(1, calendarAgendaInitialIndex(days(2, 4, 5), 3, true))
        assertEquals(1, calendarAgendaInitialIndex(days(1, 2), 3, true))
    }

    @Test
    fun emptyAgendaHasNoAnchor() {
        assertNull(calendarAgendaInitialIndex(emptyList(), 3, false))
        assertNull(calendarAgendaInitialIndex(emptyList(), 3, true))
    }
}
