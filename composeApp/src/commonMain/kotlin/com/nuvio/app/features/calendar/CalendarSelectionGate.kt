package com.nuvio.app.features.calendar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class CalendarSelection(
    val generation: Long,
    val accountId: String,
    val profileId: Int,
    val backendUrl: String,
    val profileInstanceId: String = "",
) {
    fun matchesActiveProfile(
        activeProfileId: Int,
        profileIndex: Int?,
        instanceId: String?,
        userId: String?,
        activeBackendUrl: String,
    ): Boolean =
        activeProfileId == profileId &&
            profileIndex == profileId &&
            instanceId == profileInstanceId &&
            userId != null && (userId.isBlank() || userId == accountId) &&
            normalizeCalendarBackend(activeBackendUrl) == backendUrl

    fun matches(owner: CalendarCacheOwner): Boolean =
        accountId == owner.accountId && profileId == owner.profileId && backendUrl == owner.backendUrl &&
            profileInstanceId == owner.profileInstanceId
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

    fun complete(ticket: Long, accountId: String, profileId: Int, backendUrl: String, profileInstanceId: String = ""): Boolean {
        if (ticket != generation || _selected.value != null || accountId.isBlank() || profileId <= 0) return false
        val endpoint = normalizeCalendarBackend(backendUrl) ?: return false
        _selected.value = CalendarSelection(ticket, accountId, profileId, endpoint, profileInstanceId)
        return true
    }

    fun accepts(selection: CalendarSelection, owner: CalendarCacheOwner?): Boolean =
        owner != null && _selected.value == selection && selection.matches(owner)
}
