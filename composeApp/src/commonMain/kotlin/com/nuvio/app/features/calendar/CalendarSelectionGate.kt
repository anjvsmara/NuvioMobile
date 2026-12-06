package com.nuvio.app.features.calendar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class CalendarSelection(
    val generation: Long,
    val accountId: String,
    val profileId: Int,
    val backendUrl: String,
) {
    fun matches(owner: CalendarCacheOwner): Boolean =
        accountId == owner.accountId && profileId == owner.profileId && backendUrl == owner.backendUrl
}

/** Call under the runtime lifecycle lock; publish null before a source switch. */
internal class CalendarSelectionGate {
    private var generation = 0L
    private val _selected = MutableStateFlow<CalendarSelection?>(null)
    val selected: StateFlow<CalendarSelection?> = _selected.asStateFlow()

    fun invalidate(): Long {
        generation += 1
        _selected.value = null
        return generation
    }

    fun complete(ticket: Long, accountId: String, profileId: Int, backendUrl: String): Boolean {
        if (ticket != generation || _selected.value != null || accountId.isBlank() || profileId <= 0) return false
        val endpoint = normalizeCalendarBackend(backendUrl) ?: return false
        _selected.value = CalendarSelection(ticket, accountId, profileId, endpoint)
        return true
    }

    fun accepts(selection: CalendarSelection, owner: CalendarCacheOwner?): Boolean =
        owner != null && _selected.value == selection && selection.matches(owner)
}
