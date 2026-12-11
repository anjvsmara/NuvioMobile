package com.nuvio.app.features.anilist

import com.nuvio.app.features.calendar.CalendarSelection

/** In-memory evidence from an authoritative collection, never from disk or delta. */
internal class AniListBookmarkEvidence(
    val selection: CalendarSelection,
    val scope: AniListAuthScope,
    val viewerId: Long,
    val entries: List<AniListEntry>,
) {
    /** Only a caller holding the exact pre-request proof may advance a confirmed receipt. */
    fun advanceAfterConfirmedMutation(
        active: CalendarSelection?,
        auth: AniListAuthState,
        state: AniListSyncState,
        next: AniListSyncSnapshot,
    ): AniListBookmarkEvidence? {
        if (!accepts(active, auth, state) || next.viewerId != viewerId ||
            next.checkedAtEpochMs != state.snapshot?.checkedAtEpochMs
        ) return null
        return AniListBookmarkEvidence(selection, scope, viewerId, next.entries)
    }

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
