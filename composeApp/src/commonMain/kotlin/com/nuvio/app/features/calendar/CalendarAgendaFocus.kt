package com.nuvio.app.features.calendar

/**
 * Today can be selected as soon as it is present. When a refresh is still
 * delivering rows, defer a fallback: an earlier future day or today itself
 * may not have arrived yet. Input days are sorted by buildCalendarUiState.
 */
internal fun calendarAgendaInitialIndex(
    days: List<CalendarDay>,
    today: Long,
    refreshComplete: Boolean,
): Int? {
    if (days.isEmpty()) return null
    val exact = days.indexOfFirst { it.epochDay == today }
    if (exact >= 0) return exact
    if (!refreshComplete) return null
    val next = days.indexOfFirst { it.epochDay > today }
    return if (next >= 0) next else days.lastIndex
}
