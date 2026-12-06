package com.nuvio.app.features.calendar

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException

/**
 * Screen-owned Calendar runtime. The active profile must finish its synchronous
 * repository switch before it can bind. The new engine is local-only until
 * RPC authentication/fallback and server contract are verified.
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
        ticket
    }

    fun completeSelection(ticket: Long, accountId: String, profileId: Int): Unit = synchronized(lock) {
        if (ProfileRepository.activeProfileId != profileId ||
            ProfileRepository.state.value.activeProfile?.profileIndex != profileId
        ) return@synchronized
        val auth = AuthRepository.state.value as? AuthState.Authenticated
        if (auth != null && auth.userId != accountId) return@synchronized
        gate.complete(ticket, accountId, profileId, ServerConfigurationRepository.active.value.backendUrl)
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

    fun isReady(selected: CalendarSelection): Boolean =
        readyOwner()?.let { gate.accepts(selected, it) } == true

    fun isCurrent(selected: CalendarSelection, lease: CalendarRefreshLease): Boolean =
        isReady(selected) && cache.isCurrent(lease)

    fun bind(selected: CalendarSelection, fingerprint: Int, sourcesCurrent: () -> Boolean): CalendarRefreshLease? {
        val owner = readyOwner()?.takeIf { gate.accepts(selected, it) } ?: return null
        if (!sourcesCurrent()) return null
        val lease = cache.bind(owner, renewLease = true, sourcesCurrent = sourcesCurrent) ?: return null
        val snapshot = cache.snapshot(lease) ?: return null
        if (snapshot.metadataSourceFingerprint != fingerprint) {
            if (!cache.publish(lease, CalendarSnapshot(metadataSourceFingerprint = fingerprint), sourcesCurrent)) return null
        }
        return lease.takeIf { isCurrent(selected, it) && sourcesCurrent() }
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
}
