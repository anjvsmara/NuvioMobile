package com.nuvio.app.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.anilist.AniListTracker
import com.nuvio.app.features.calendar.CalendarRefreshLease
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarSeries
import com.nuvio.app.features.calendar.calendarLocalLibraryTargets
import com.nuvio.app.features.calendar.calendarPremiereCandidates
import com.nuvio.app.features.calendar.videoSeriesId
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Only the active Home caller discovers premieres; the raw Calendar cache,
 * engine, and owner lifecycle remain shared with CalendarRuntimeScreen. */
@Composable
internal fun rememberHomePremiereSeries(enabled: Boolean): List<CalendarSeries> {
    val active = LocalScreenActive.current
    val selection by CalendarRuntimeRepository.selection.collectAsStateWithLifecycle()
    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val progress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val watched by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val tmdb by TmdbSettingsRepository.uiState.collectAsStateWithLifecycle()
    val tracking by TrackingSettingsRepository.uiState.collectAsStateWithLifecycle()
    val progressSource by WatchProgressRepository.activeSourceState.collectAsStateWithLifecycle()
    val aniListAuth by AniListTracker.authState.collectAsStateWithLifecycle()
    val simklAuth by SimklAuthRepository.uiState.collectAsStateWithLifecycle()
    val owned by CalendarRuntimeRepository.state.collectAsStateWithLifecycle()

    val selected = selection ?: return emptyList()
    val inputLibrary = library
    val inputProgress = progress
    val inputWatched = watched
    val inputUrls = addons.addons.filter { it.enabled }.map { it.manifestUrl }
    val inputTmdb = tmdb
    val inputTracking = tracking
    val inputProgressSource = progressSource
    val inputAniListScope = aniListAuth.scope
    val inputSimklAuth = simklAuth
    val fingerprint = listOf(inputUrls, inputTmdb, inputTracking, inputLibrary.sourceMode, inputProgressSource).hashCode()
    fun sourcesCurrent(): Boolean =
        CalendarRuntimeRepository.isReady(selected) &&
            ContinueWatchingPreferencesRepository.uiState.value.let { it.showPremieresInCw && it.isVisible } &&
            LibraryRepository.calendarLibraryReady(selected.profileId, inputLibrary) &&
            WatchProgressRepository.uiState.value == inputProgress &&
            WatchedRepository.uiState.value == inputWatched &&
            inputProgress.source == inputProgressSource &&
            isHomeNextUpSeedSourceLoaded(
                WatchProgressRepository.activeProviderOwnsCompletedHistoryProjection(),
                inputProgress.hasLoadedRemoteProgress,
                inputWatched.isLoaded,
                inputWatched.hasLoadedRemoteItems,
            ) &&
            AddonRepository.uiState.value.addons.filter { it.enabled }.map { it.manifestUrl } == inputUrls &&
            TmdbSettingsRepository.uiState.value == inputTmdb &&
            TrackingSettingsRepository.uiState.value == inputTracking &&
            WatchProgressRepository.activeSourceState.value == inputProgressSource &&
            AniListTracker.authState.value.scope == inputAniListScope &&
            SimklAuthRepository.uiState.value == inputSimklAuth

    // Dependency: Beta9 effective-provider showIdSiblings adapter (reviewed
    // with SIMKL/AniList/WatchProgress cohort before combined assembly).
    val siblings = WatchProgressRepository.showIdSiblings()
    val candidates = if (enabled && sourcesCurrent()) calendarPremiereCandidates(
        library = inputLibrary.items,
        progressContentIds = inputProgress.entries.mapTo(HashSet()) { it.parentMetaId },
        progressSeriesIds = inputProgress.entries.mapNotNullTo(HashSet()) { videoSeriesId(it.videoId) },
        watchedContentIds = inputWatched.items.asSequence().filter { it.season != null }.mapTo(HashSet()) { it.id },
        siblings = siblings,
        isDropped = { it in inputProgress.hiddenContentIds || WatchProgressRepository.isDroppedShow(it) },
        currentYear = CurrentDateProvider.todayIsoDate().take(4).toIntOrNull() ?: 0,
    ) else emptyList()
    val candidateIds = candidates.mapTo(HashSet()) { it.contentId }
    var lease by remember(selected, inputLibrary, inputProgress, inputWatched, inputUrls,
        inputTmdb, inputTracking, inputProgressSource, inputAniListScope, inputSimklAuth, enabled, active) {
        mutableStateOf<CalendarRefreshLease?>(null)
    }
    ScreenActivityEffect(selected, inputLibrary, inputProgress, inputWatched, inputUrls,
        inputTmdb, inputTracking, inputProgressSource, inputAniListScope, inputSimklAuth, enabled, candidates) { isActive ->
        if (!isActive || !enabled || candidates.isEmpty() || !sourcesCurrent()) return@ScreenActivityEffect
        try {
            val bound = withContext(Dispatchers.Default) {
                CalendarRuntimeRepository.bind(selected, fingerprint, ::sourcesCurrent)
            } ?: return@ScreenActivityEffect
            if (!sourcesCurrent()) return@ScreenActivityEffect
            lease = bound
            delay(PREMIERE_REFRESH_DELAY_MS)
            if (!sourcesCurrent()) return@ScreenActivityEffect
            withContext(Dispatchers.Default) {
                CalendarRuntimeRepository.refreshPremieres(
                    selected, bound,
                    calendarLocalLibraryTargets(inputLibrary.items, EpisodeReleaseDatePlatform.nowEpochMs()),
                    candidates, ::sourcesCurrent,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Existing owner-scoped cache remains usable; next active entry retries.
        }
    }
    return owned?.takeIf {
        enabled && active && sourcesCurrent() && it.lease == lease &&
            CalendarRuntimeRepository.isCurrent(selected, it.lease) &&
            it.snapshot.metadataSourceFingerprint == fingerprint
    }?.snapshot?.series.orEmpty().filter { it.contentId in candidateIds }
}
