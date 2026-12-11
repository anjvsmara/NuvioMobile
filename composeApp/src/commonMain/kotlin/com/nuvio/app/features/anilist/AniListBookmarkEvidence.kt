package com.nuvio.app.features.anilist

import com.nuvio.app.features.calendar.CalendarSelection

/** In-memory evidence from an authoritative collection, never from disk or delta. */
internal class AniListBookmarkEvidence(
    val selection: CalendarSelection,
    val scope: AniListAuthScope,
    val viewerId: Long,
    val entries: List<AniListEntry>,
) {
    fun accepts(
        active: CalendarSelection?,
        auth: AniListAuthState,
        state: AniListSyncState,
    ): Boolean {
        val snapshot = state.snapshot ?: return false
        return active == selection && selection.profileId == scope.profileId &&
            auth.isAuthenticated && auth.scope == scope && viewerId > 0L &&
            auth.viewer?.id == viewerId && state.scope == scope &&
            !state.isLoading && state.error == null &&
            snapshot.viewerId == viewerId && snapshot.checkedAtEpochMs != null &&
            snapshot.entries === entries
    }
}
