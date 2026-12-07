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

    @Test
    fun automaticAnchorOnlySkipsAlignedAdditiveFutureUpdates() {
        val p = 1L to listOf("p")
        val t = 2L to listOf("t")
        val f = 3L to listOf("f")
        val g = 4L to listOf("g")
        fun req(vararg days: Pair<Long, List<String>>, index: Int = 1) =
            AgendaAnchorRequest(index, days.toList())
        val a = req(p, t, f)
        fun decision(
            expected: Boolean, old: AgendaAnchorRequest?, new: AgendaAnchorRequest?,
            manual: Boolean = false, aligned: Boolean = true,
        ) = assertEquals(expected, calendarAgendaShouldReanchor(old, new, 2L, manual, aligned))
        decision(true, null, a)
        decision(false, a, a)
        decision(false, a, req(p, t, f, g), manual = true)
        decision(false, a, null)
        decision(false, a, req(p, t, 3L to listOf("f", "f2")))
        decision(false, a, req(p, t, f, g))
        decision(true, req(p, t, g), req(p, t, f, g))
        decision(true, req(p, t, f, g), a)
        decision(true, req(p, t, 3L to listOf("f", "f2")), a)
        decision(true, req(p, t, 3L to listOf("f", "f2")), req(p, t, 3L to listOf("f2", "f")))
        decision(true, a, req(1L to listOf("p", "p2"), t, f))
        decision(true, a, req(p, 2L to listOf("t", "t2"), f))
        decision(true, req(p, 2L to emptyList(), f), a)
        decision(true, a, req(p, t))
        decision(true, req(p, t), a)
        decision(true, a, req(p, t, f, g), aligned = false)
        decision(true, req(p, f, g), req(p, f, g, 5L to listOf("h")))
        decision(true, a, req(0L to listOf("x"), p, t, f, index = 2))
        decision(true, req(t, f, index = 0), req(t, f, g, index = 0))
        decision(true, req(p, t, f, index = 8), req(p, t, f, g, index = 8))
    }
}
