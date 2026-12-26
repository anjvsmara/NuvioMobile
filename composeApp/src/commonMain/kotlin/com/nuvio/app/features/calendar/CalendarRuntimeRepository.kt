package com.nuvio.app.features.calendar

import com.nuvio.app.core.poster.ExtraPosterSurfaceRepository
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.PerformanceLog
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.LastUsedRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException

/**
 * Screen-owned Calendar runtime. The active profile must finish its synchronous
 * repository switch before it can bind. Extra #26 intentionally keeps remote
 * Calendar RPC disabled (approved scope); other tracking sync is unchanged.
 * A future release may enable it only after server and transport verification.
 */
internal object CalendarRuntimeRepository {
    private val lock = SynchronizedObject()
    private val gate = CalendarSelectionGate()
    val selection = gate.selected
    private val cache = CalendarScopedCache.persistent(::readyOwner)
    val state = cache.state
    private val engine = CalendarRefreshEngine(cache, allowRemote = false)

    fun invalidate(): Long = synchronized(lock) {
        val ticket = gate.invalidate()
        cache.invalidate()
        LastUsedRepository.invalidate()
        ticket
    }

    fun completeSelection(ticket: Long, accountId: String, profileId: Int, profileInstanceId: String): Unit = synchronized(lock) {
        val active = ProfileRepository.state.value.activeProfile ?: return@synchronized
        if (ProfileRepository.activeProfileId != profileId ||
            active.profileIndex != profileId || active.id != profileInstanceId ||
            (active.userId.isNotBlank() && active.userId != accountId)
        ) return@synchronized
        val auth = AuthRepository.state.value as? AuthState.Authenticated
        if (auth != null && auth.userId != accountId) return@synchronized
        gate.complete(ticket, accountId, profileId, ServerConfigurationRepository.active.value.backendUrl, profileInstanceId)
    }

    // A guest can delete and recreate a profile with the same numeric index.
    // Invalidate the matching active lease and remove only its derived Calendar
    // payload, serialized with cache writes. Other profile data is untouched.
    fun removeGuestProfileCache(profileId: Int) = synchronized(lock) {
        val auth = AuthRepository.state.value as? AuthState.Authenticated ?: return@synchronized
        if (!auth.isAnonymous) return@synchronized
        val instance = ProfileRepository.state.value.profiles
            .firstOrNull { it.profileIndex == profileId }?.id.orEmpty()
        val owner = calendarCacheOwner(
            auth.userId, profileId, true, ServerConfigurationRepository.active.value.backendUrl, instance,
        ) ?: return@synchronized
        if (selection.value?.matches(owner) == true) gate.invalidate()
        cache.removeOwner(owner) { CalendarStorage.removePayload(owner) }
        ExtraPosterSurfaceRepository.forgetOwner(owner)
        LastUsedRepository.forgetOwner(owner)
    }

    private fun readyOwner(): CalendarCacheOwner? {
        val selected = selection.value ?: return null
        val owner = currentCalendarOwner() ?: return null
        val active = ProfileRepository.state.value.activeProfile ?: return null
        if (active.profileIndex != owner.profileId ||
            (active.userId.isNotBlank() && active.userId != owner.accountId)
        ) return null
        return owner.takeIf { gate.accepts(selected, it) }
    }

    /** Serialize owner-bound local preference access with the existing profile invalidation gate. */
    fun <T> withReadyPosterOwner(selected: CalendarSelection, block: (CalendarCacheOwner) -> T): T? =
        withReadyLocalOwner(selected, block)

    fun <T> withReadyLocalOwner(selected: CalendarSelection, block: (CalendarCacheOwner) -> T): T? = synchronized(lock) {
        val owner = readyOwner()?.takeIf { gate.accepts(selected, it) && it.canPersist } ?: return@synchronized null
        block(owner)
    }

    /** Called after a successful remote profile deletion; never remove another profile's record. */
    fun forgetLastUsedOwner(owner: CalendarCacheOwner) = synchronized(lock) {
        LastUsedRepository.forgetOwner(owner)
    }

    fun isReady(selected: CalendarSelection): Boolean =
        readyOwner()?.let { gate.accepts(selected, it) } == true

    fun isCurrent(selected: CalendarSelection, lease: CalendarRefreshLease): Boolean =
        isReady(selected) && cache.isCurrent(lease)

    fun clearSchedule(selected: CalendarSelection) = synchronized(lock) {
        val owner = readyOwner()?.takeIf { gate.accepts(selected, it) } ?: return@synchronized
        cache.removeOwner(owner) {
            if (owner.canPersist) CalendarStorage.removePayload(owner)
        }
    }

    fun bind(selected: CalendarSelection, fingerprint: Int, sourcesCurrent: () -> Boolean): CalendarRefreshLease? {
        val owner = readyOwner()?.takeIf { gate.accepts(selected, it) } ?: return null
        if (!sourcesCurrent()) return null
        val lease = cache.bind(owner, renewLease = true, sourcesCurrent = sourcesCurrent) ?: return null
        val snapshot = cache.snapshot(lease) ?: return null
        val reset = snapshot.metadataSourceFingerprint != fingerprint
        if (reset) {
            if (!cache.publish(lease, CalendarSnapshot(metadataSourceFingerprint = fingerprint), sourcesCurrent)) return null
        }
        return lease.takeIf { isCurrent(selected, it) && sourcesCurrent() }?.also {
            if (InAppLogger.isEnabled) {
                val state = when {
                    reset -> "fingerprint_reset"
                    snapshot.series.isEmpty() -> "empty"
                    else -> "populated"
                }
                PerformanceLog.event("Calendar", "RuntimeRepository", "snapshot", "state=$state")
            }
        }
    }

    suspend fun refresh(
        selected: CalendarSelection,
        lease: CalendarRefreshLease,
        targets: List<CalendarTarget>,
        sourcesCurrent: () -> Boolean,
    ) {
        if (!isCurrent(selected, lease)) throw CancellationException("Calendar selection changed")
        engine.refresh(lease, targets) { isReady(selected) && sourcesCurrent() }
    }

    /** Home discovers only due premieres, while the engine retains the full
     * current local Calendar target universe for its final prune. */
    suspend fun refreshPremieres(
        selected: CalendarSelection,
        lease: CalendarRefreshLease,
        localTargets: List<CalendarTarget>,
        premiereTargets: List<CalendarTarget>,
        sourcesCurrent: () -> Boolean,
    ) {
        if (!isCurrent(selected, lease) || !sourcesCurrent()) {
            throw CancellationException("Calendar selection changed")
        }
        val snapshot = cache.snapshot(lease) ?: return
        val byId = snapshot.series.associateBy { it.contentId }
        val now = com.nuvio.app.core.time.EpisodeReleaseDatePlatform.nowEpochMs()
        val dueIds = premiereTargets.filter {
            needsPremiereCheck(byId[it.contentId], now) &&
                isCalendarDue(byId[it.contentId], snapshot.retries[it.contentId]?.retryAt, now)
        }.mapTo(HashSet()) { it.contentId }
        if (dueIds.isEmpty()) return
        val allTargets = (localTargets + premiereTargets).distinctBy { it.contentId }
        engine.refresh(lease, allTargets, only = dueIds) {
            isReady(selected) && sourcesCurrent()
        }
    }
}
