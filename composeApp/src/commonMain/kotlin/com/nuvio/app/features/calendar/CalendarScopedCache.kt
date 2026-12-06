package com.nuvio.app.features.calendar

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

internal data class OwnedCalendarSnapshot(
    val lease: CalendarRefreshLease,
    val snapshot: CalendarSnapshot,
)

/**
 * Owns the raw snapshot and its persistence. The caller is responsible for
 * binding only after source repositories have completed their profile switch.
 * Invalidate synchronously before an account wipe or a profile transition.
 * Never bind a display-only AniList overlay here.
 */
internal class CalendarScopedCache(
    private val activeOwner: () -> CalendarCacheOwner?,
    private val load: (CalendarCacheOwner) -> CalendarSnapshot,
    private val persist: (CalendarCacheOwner, CalendarSnapshot) -> Unit,
) {
    private val lock = SynchronizedObject()
    private val scope = CalendarRefreshScope()
    private val _state = MutableStateFlow<OwnedCalendarSnapshot?>(null)
    val state: StateFlow<OwnedCalendarSnapshot?> = _state.asStateFlow()

    fun bind(
        owner: CalendarCacheOwner,
        renewLease: Boolean = false,
        sourcesCurrent: () -> Boolean = { true },
    ): CalendarRefreshLease? = synchronized(lock) {
        if (activeOwner() != owner || !sourcesCurrent()) return@synchronized null
        val existing = _state.value?.takeIf { scope.isCurrent(it.lease, owner) }
        if (existing != null && !renewLease) return@synchronized existing.lease
        // Renew the lease on every runtime input change, even if the owner is
        // unchanged. This rejects old source work after an A -> B -> A change.
        _state.value = null
        scope.invalidate()
        scope.select(owner)
        val lease = checkNotNull(scope.lease())
        val snapshot = existing?.snapshot ?: load(owner)
        if (!scope.isCurrent(lease, activeOwner()) || !sourcesCurrent()) {
            scope.invalidate()
            return@synchronized null
        }
        _state.value = OwnedCalendarSnapshot(lease, snapshot)
        lease
    }

    fun removeOwner(owner: CalendarCacheOwner, remove: () -> Unit) = synchronized(lock) {
        if (_state.value?.lease?.owner == owner) {
            scope.invalidate()
            _state.value = null
        }
        remove()
    }

    fun invalidate() = synchronized(lock) {
        scope.invalidate()
        _state.value = null
    }

    fun isCurrent(lease: CalendarRefreshLease): Boolean = synchronized(lock) {
        scope.isCurrent(lease, activeOwner()) && _state.value?.lease == lease
    }

    fun snapshot(lease: CalendarRefreshLease): CalendarSnapshot? = synchronized(lock) {
        _state.value?.takeIf { it.lease == lease && scope.isCurrent(lease, activeOwner()) }?.snapshot
    }

    fun publish(
        lease: CalendarRefreshLease,
        snapshot: CalendarSnapshot,
        sourcesCurrent: () -> Boolean,
    ): Boolean = synchronized(lock) {
        val previous = _state.value
        if (previous?.lease != lease || !scope.isCurrent(lease, activeOwner()) || !sourcesCurrent()) {
            return@synchronized false
        }
        if (previous.snapshot == snapshot) return@synchronized true
        // Serialize with invalidation. The disk key is the captured owner, never a
        // dynamically selected profile. A switch during persistence cannot publish
        // the old snapshot into the new owner's StateFlow.
        persist(lease.owner, snapshot)
        if (!scope.isCurrent(lease, activeOwner()) || !sourcesCurrent()) return@synchronized false
        _state.value = OwnedCalendarSnapshot(lease, snapshot)
        true
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun persistent(activeOwner: () -> CalendarCacheOwner? = ::currentCalendarOwner): CalendarScopedCache = CalendarScopedCache(
            activeOwner = activeOwner,
            load = { owner ->
                val payload = if (owner.canPersist) CalendarStorage.loadPayload(owner) else null
                if (payload == null) CalendarSnapshot() else
                    runCatching { json.decodeFromString(CalendarSnapshot.serializer(), payload) }
                        .getOrElse { CalendarSnapshot() }
            },
            persist = { owner, snapshot ->
                if (owner.canPersist) CalendarStorage.savePayload(owner, json.encodeToString(CalendarSnapshot.serializer(), snapshot))
            },
        )
    }
}
