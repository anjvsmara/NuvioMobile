package com.nuvio.app.features.calendar

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.features.profiles.ProfileRepository

/** No disk owner is created during loading or sign-out. */
internal fun currentCalendarOwner(): CalendarCacheOwner? {
    val auth = AuthRepository.state.value as? AuthState.Authenticated ?: return null
    val profile = ProfileRepository.state.value.activeProfile ?: return null
    if (profile.profileIndex != ProfileRepository.activeProfileId ||
        (profile.userId.isNotBlank() && profile.userId != auth.userId)
    ) return null
    return calendarCacheOwner(
        auth.userId, profile.profileIndex, auth.isAnonymous,
        ServerConfigurationRepository.active.value.backendUrl, profile.id,
    )
}

internal data class CalendarRefreshLease(val owner: CalendarCacheOwner, val generation: Long)

/** A repository must select/invalidate on every account/profile/backend transition.
 * An old request must not publish even after a switch away and back to the same owner.
 * Call these operations under the repository's state/persistence lock.
 */
internal class CalendarRefreshScope {
    private var owner: CalendarCacheOwner? = null
    private var generation = 0L

    fun select(next: CalendarCacheOwner?) {
        if (owner != next) {
            owner = next
            generation += 1L
        }
    }

    fun invalidate() {
        owner = null
        generation += 1L
    }

    fun lease(): CalendarRefreshLease? = owner?.let { CalendarRefreshLease(it, generation) }

    fun isCurrent(lease: CalendarRefreshLease, active: CalendarCacheOwner?): Boolean =
        lease.owner == owner && lease.owner == active && lease.generation == generation
}
