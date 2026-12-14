package com.nuvio.app.features.simkl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.coroutines.CancellationException

/**
 * One bounded read per selection/session and existing sync completion if evidence
 * is missing. No polling, per-poster requests, disk writes or tracking mutation.
 */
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
    // Retain only same-selection/session evidence across presentation-demand changes.
    // Live admission below still denies reads when neither presentation is requested.
    val proofState = remember(selection, session) { mutableStateOf<SimklBookmarkEvidence?>(null) }
    val attempted = remember(selection, session) { mutableStateOf<Pair<Long?, String?>?>(null) }
    DisposableEffect(proofState) {
        onDispose { proofState.value = null }
    }

    fun scopeCurrent(): Boolean {
        if (!enabled || selection == null || session == null || session.profileId != selection.profileId) return false
        val library = LibraryRepository.uiState.value
        return CalendarRuntimeRepository.isReady(selection) &&
            SimklAuthRepository.isBookmarkSessionCurrent(session) &&
            TrackingSettingsRepository.uiState.value.librarySourceMode == LibrarySourceMode.SIMKL &&
            library.sourceMode == LibrarySourceMode.SIMKL && library.isLoaded &&
            presentationRequested.value()
    }

    LaunchedEffect(proofState, enabled, sync.hasLoaded, sync.isLoading, sync.errorMessage, sync.snapshot.lastCheckedAtEpochMs, sync.snapshot.watermark) {
        if (selection == null || session == null || !scopeCurrent() ||
            !sync.hasLoaded || sync.isLoading || sync.errorMessage != null
        ) return@LaunchedEffect
        val existing = proofState.value
        if (existing != null && existing.accepts(selection, session, SimklSyncRepository.state.value) &&
            SimklAuthRepository.isBookmarkSessionCurrent(session, existing.accountId)
        ) return@LaunchedEffect
        proofState.value = null
        val attempt = sync.snapshot.lastCheckedAtEpochMs to sync.snapshot.watermark
        if (attempted.value == attempt) return@LaunchedEffect
        attempted.value = attempt
        val observed = sync.snapshot
        fun current(): Boolean {
            val live = SimklSyncRepository.state.value
            return scopeCurrent() && live.hasLoaded && !live.isLoading && live.errorMessage == null &&
                live.snapshot.entries === observed.entries && live.snapshot.watermark == observed.watermark
        }
        try {
            val remote = SimklApiSyncRemote()
            val verified = verifySimklBookmarkCollection(
                isCurrent = ::current,
                fetchAccount = { SimklAuthRepository.verifyBookmarkAccount(session) },
                fetchActivities = remote::fetchBookmarkActivities,
                fetchEntries = { remote.fetchBookmarkCategories(::current) },
            ) ?: return@LaunchedEffect
            if (!current() || !SimklAuthRepository.isBookmarkSessionCurrent(session, verified.first)) return@LaunchedEffect
            proofState.value = SimklBookmarkEvidence(
                selection, session, verified.first, verified.second, observed.entries, observed.watermark,
            )
        } catch (error: CancellationException) {
            if (attempted.value == attempt && proofState.value == null) attempted.value = null
            throw error
        } catch (_: Exception) {
            // Presentation failure must not change auth/sync state or block navigation.
        }
    }

    val proof = proofState.value
    return remember(proofState, proof, sync, auth, preference, enabled) {
        if (proof == null || session == null || !scopeCurrent() ||
            !proof.accepts(selection, session, sync) ||
            !SimklAuthRepository.isBookmarkSessionCurrent(session, proof.accountId)
        ) LibraryMembershipLookup.NONE
        else guardedLibraryMembershipLookup(
            SimklSyncSnapshot(entries = proof.entries).libraryMembershipLookup(preference),
        ) {
            proofState.value === proof && scopeCurrent() &&
                proof.accepts(CalendarRuntimeRepository.selection.value, SimklAuthRepository.bookmarkSession.value, SimklSyncRepository.state.value) &&
                SimklAuthRepository.isBookmarkSessionCurrent(session, proof.accountId) &&
                TrackingSettingsRepository.uiState.value.simklAnimeIdPreference == preference
        }
    }
}
