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

/**
 * A visual-only Today row keeps the calendar's real date available while
 * schedules are incomplete. Other days remain reachable by manual scroll.
 * Empty entries are never passed to navigation, cache, or tracking.
 */
internal fun calendarAgendaPresentationDays(
    days: List<CalendarDay>,
    today: Long,
    refreshComplete: Boolean,
): List<CalendarDay> {
    if (refreshComplete || days.any { it.epochDay == today }) return days
    return (days + CalendarDay(today, emptyList())).sortedBy { it.epochDay }
}

internal data class AgendaAnchorRequest(
    val targetIndex: Int,
    val structure: List<Pair<Long, List<String>>>,
)

/** Only structural changes can request positioning, not artwork or watched state. */
internal fun calendarAgendaAnchorRequest(
    days: List<CalendarDay>,
    today: Long,
    refreshComplete: Boolean,
): AgendaAnchorRequest? {
    val target = calendarAgendaInitialIndex(days, today, refreshComplete) ?: return null
    return AgendaAnchorRequest(target, days.map { day -> day.epochDay to day.entries.map { it.key } })
}

/** Skip an automatic reanchor only for additive future content with a reserved tail. */
internal fun calendarAgendaShouldReanchor(
    previous: AgendaAnchorRequest?, next: AgendaAnchorRequest?, today: Long,
    userScrolled: Boolean, previousLayoutAligned: Boolean,
): Boolean {
    if (userScrolled || next == null || previous == next) return false
    if (previous == null || !previousLayoutAligned) return true
    val i = next.targetIndex
    if (previous.targetIndex != i || i !in previous.structure.indices || i !in next.structure.indices) return true
    // Keep the original correction when there is no reserved tail or Today is last.
    if (i == 0 || i == previous.structure.lastIndex || i == next.structure.lastIndex) return true
    if (previous.structure[i].first != today || next.structure[i].first != today) return true
    if (previous.structure.take(i + 1) != next.structure.take(i + 1)) return true
    // Only append episodes to existing future days or append new days.
    if (next.structure.size < previous.structure.size) return true
    for (j in i + 1..previous.structure.lastIndex) {
        val old = previous.structure[j]
        val new = next.structure[j]
        if (old.first != new.first || new.second.take(old.second.size) != old.second) return true
    }
    return false
}
