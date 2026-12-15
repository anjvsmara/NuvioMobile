package com.nuvio.app.features.simkl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.library.LibraryMembershipLookup
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.guardedLibraryMembershipLookup
import com.nuvio.app.features.tracking.TrackingSettingsRepository

/** Original snapshot-based membership, retaining Extra's live selection/session guards. */
@Composable
internal fun rememberSimklBookmarkLookup(
    selection: CalendarSelection?,
    enabled: Boolean,
    isPresentationRequested: () -> Boolean = { PosterCardStyleRepository.uiState.value.showLibraryBadge },
): LibraryMembershipLookup {
    val presentationRequested = rememberUpdatedState(isPresentationRequested)
    val session = SimklAuthRepository.bookmarkSession.collectAsStateWithLifecycle().value
    val sync = SimklSyncRepository.state.collectAsStateWithLifecycle().value
    val auth = SimklAuthRepository.uiState.collectAsStateWithLifecycle().value
    val preference = TrackingSettingsRepository.uiState.collectAsStateWithLifecycle().value.simklAnimeIdPreference
    val accountId = auth.accountId?.takeIf { it > 0L }

    fun scopeCurrent(): Boolean {
        if (!enabled || selection == null || session == null || accountId == null ||
            session.profileId != selection.profileId
        ) return false
        val library = LibraryRepository.uiState.value
        return CalendarRuntimeRepository.isReady(selection) &&
            SimklAuthRepository.isBookmarkSessionCurrent(session, accountId) &&
            SimklAuthRepository.uiState.value.accountId == accountId &&
            TrackingSettingsRepository.uiState.value.librarySourceMode == LibrarySourceMode.SIMKL &&
            library.sourceMode == LibrarySourceMode.SIMKL && library.isLoaded &&
            presentationRequested.value()
    }

    return remember(selection, session, sync, auth, preference, enabled) {
        val snapshot = sync.snapshot
        fun current(): Boolean {
            val live = SimklSyncRepository.state.value
            return scopeCurrent() && live.hasCurrentBookmarkSnapshot(snapshot) &&
                TrackingSettingsRepository.uiState.value.simklAnimeIdPreference == preference
        }
        if (!current()) LibraryMembershipLookup.NONE
        else guardedLibraryMembershipLookup(snapshot.libraryMembershipLookup(preference), ::current)
    }
}

internal fun SimklSyncUiState.hasCurrentBookmarkSnapshot(observed: SimklSyncSnapshot): Boolean =
    hasLoaded && !isLoading && errorMessage == null && snapshot.isInitialized &&
        observed.isInitialized && snapshot.entries === observed.entries && snapshot.watermark == observed.watermark
