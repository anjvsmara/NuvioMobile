package com.nuvio.app.features.simkl

import com.nuvio.app.features.calendar.CalendarSelection

/** Identity of an in-memory authorization lifetime, not a credential. */
internal class SimklBookmarkSession(val profileId: Int, val generation: Long)

/** Membership is authoritative network data; the sync snapshot is only an invalidation signal. */
internal class SimklBookmarkEvidence(
    val selection: CalendarSelection,
    val session: SimklBookmarkSession,
    val accountId: Long,
    val entries: List<SimklLibraryEntry>,
    val observedEntries: List<SimklLibraryEntry>,
    val observedWatermark: String?,
) {
    fun accepts(
        active: CalendarSelection?,
        currentSession: SimklBookmarkSession?,
        state: SimklSyncUiState,
    ): Boolean =
        active == selection && session === currentSession &&
            session.profileId == selection.profileId && accountId > 0L &&
            state.hasLoaded && !state.isLoading && state.errorMessage == null &&
            state.snapshot.entries === observedEntries && state.snapshot.watermark == observedWatermark
}

/** Reject collections that straddle an activity change; no repeated retries. */
internal suspend fun verifySimklBookmarkCollection(
    isCurrent: () -> Boolean,
    fetchAccount: suspend () -> Long?,
    fetchActivities: suspend () -> SimklActivities,
    fetchEntries: suspend () -> List<SimklLibraryEntry>?,
): Pair<Long, List<SimklLibraryEntry>>? {
    if (!isCurrent()) return null
    val account = fetchAccount()?.takeIf { it > 0L } ?: return null
    if (!isCurrent()) return null
    val before = fetchActivities()
    if (!isCurrent() || before.all.isNullOrBlank()) return null
    val entries = fetchEntries() ?: return null
    if (!isCurrent()) return null
    val after = fetchActivities()
    if (!isCurrent() || before != after) return null
    return account to entries
}
