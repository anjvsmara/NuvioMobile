package com.nuvio.app.features.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.anilist.AniListTracker
import com.nuvio.app.features.anilist.rememberAniListAiringDisplay
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.PerformanceLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CalendarRuntimeScreen(
    selected: CalendarSelection,
    onBack: () -> Unit,
    onOpenSeries: (CalendarEntry) -> Unit,
) {
    val library by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsState()
    val addons by AddonRepository.uiState.collectAsState()
    val tmdb by TmdbSettingsRepository.uiState.collectAsState()
    val tracking by TrackingSettingsRepository.uiState.collectAsState()
    val progressSource by WatchProgressRepository.activeSourceState.collectAsState()
    val aniListAuth by AniListTracker.authState.collectAsState()
    val simklAuth by SimklAuthRepository.uiState.collectAsState()
    val simklConnected by SimklAuthRepository.isAuthenticated.collectAsState()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsState()
    val progress by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsState()
    val artwork by remember {
        ContinueWatchingPreferencesRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.uiState
    }.collectAsState()
    val details by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsState()

    val enabledUrls = addons.addons.filter { it.enabled }.map { it.manifestUrl }
    // Match the old Extra invalidation strategy. Do not store addon URLs or TMDB credentials.
    val fingerprint = listOf(enabledUrls, tmdb, tracking, library.sourceMode, progressSource).hashCode()
    val targets = remember(library.items) {
        calendarLocalLibraryTargets(library.items, EpisodeReleaseDatePlatform.nowEpochMs())
    }
    val targetIds = remember(targets) { targets.mapTo(HashSet()) { it.contentId } }
    val owned by CalendarRuntimeRepository.state.collectAsState()
    var lease by remember(selected, library, enabledUrls, tmdb, tracking, progressSource, aniListAuth.scope, simklAuth) {
        mutableStateOf<CalendarRefreshLease?>(null)
    }
    var completed by remember(selected, library, enabledUrls, tmdb, tracking, progressSource, aniListAuth.scope, simklAuth) {
        mutableStateOf(false)
    }

    // Capture immutable source values, not Compose delegated-state getters.
    val inputLibrary = library
    val inputUrls = enabledUrls
    val inputTmdb = tmdb
    val inputTracking = tracking
    val inputProgressSource = progressSource
    val inputAniListScope = aniListAuth.scope
    val inputSimklAuth = simklAuth
    fun sourceValuesCurrent(): Boolean =
        CalendarRuntimeRepository.isReady(selected) &&
            LibraryRepository.calendarLibraryReady(selected.profileId, inputLibrary) &&
            AddonRepository.uiState.value.addons.filter { it.enabled }.map { it.manifestUrl } == inputUrls &&
            TmdbSettingsRepository.uiState.value == inputTmdb &&
            TrackingSettingsRepository.uiState.value == inputTracking &&
            WatchProgressRepository.activeSourceState.value == inputProgressSource &&
            AniListTracker.authState.value.scope == inputAniListScope &&
            SimklAuthRepository.uiState.value == inputSimklAuth

    LaunchedEffect(selected, inputLibrary, inputUrls, inputTmdb, inputTracking, inputProgressSource, inputAniListScope, inputSimklAuth) {
        if (!LibraryRepository.calendarLibraryReady(selected.profileId, inputLibrary) || !sourceValuesCurrent()) {
            if (InAppLogger.isEnabled) PerformanceLog.event("Calendar", "Runtime", "readiness", "state=not_ready")
            return@LaunchedEffect
        }
        try {
            val bound = PerformanceLog.measure("Calendar", "Runtime", "bind") {
                withContext(Dispatchers.Default) {
                    CalendarRuntimeRepository.bind(selected, fingerprint, ::sourceValuesCurrent)
                }
            }
            if (bound == null || !sourceValuesCurrent()) {
                if (InAppLogger.isEnabled) PerformanceLog.event("Calendar", "Runtime", "readiness", "state=rejected")
                return@LaunchedEffect
            }
            lease = bound
            if (InAppLogger.isEnabled) PerformanceLog.event("Calendar", "Runtime", "readiness", "state=bound")
            PerformanceLog.measure("Calendar", "Runtime", "refresh") {
                withContext(Dispatchers.Default) {
                    CalendarRuntimeRepository.refresh(selected, bound, targets, ::sourceValuesCurrent)
                }
            }
            if (sourceValuesCurrent()) completed = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep an existing scoped cache usable; the next screen opening retries.
            if (sourceValuesCurrent()) completed = true
        }
    }

    val ready = sourceValuesCurrent()
    val boundSnapshot = owned?.takeIf {
        ready && it.lease == lease && CalendarRuntimeRepository.isCurrent(selected, it.lease) &&
            it.snapshot.metadataSourceFingerprint == fingerprint
    }?.snapshot
    val raw = remember(boundSnapshot, targetIds) {
        boundSnapshot?.series.orEmpty().filter { it.contentId in targetIds }
    }
    // Avoid rendering an overlay-only intermediate agenda while the local
    // snapshot is still binding. Fetch the overlay concurrently as before.
    val displayReady = calendarDisplayReady(ready, boundSnapshot != null, completed)
    val airingDisplay = rememberAniListAiringDisplay(targetIds, enabled = ready)
    val today = calendarToday()
    val display = remember(raw, library.items, airingDisplay, displayReady, targetIds, today) {
        if (displayReady) {
            val eligibleLibrary = library.items.filter { it.id in targetIds }
            calendarSeriesWithLibraryTitles(
                calendarSeriesForAniListDisplay(
                    raw, eligibleLibrary, airingDisplay?.projection,
                    airingDisplay?.completeSchedules.orEmpty(), today,
                ),
                eligibleLibrary,
            )
        } else emptyList()
    }
    // A presentation window belongs to exactly the current selection and
    // source inputs. Losing the bound snapshot also discards held rows.
    val presentationScope = remember(
        selected, inputLibrary, inputUrls, inputTmdb, inputTracking,
        inputProgressSource, inputAniListScope, inputSimklAuth, lease,
        ready, displayReady, boundSnapshot != null, targetIds, today,
    ) { Any() }
    val presented = rememberCalendarPresentation(
        latest = display,
        scope = presentationScope,
        active = displayReady && boundSnapshot != null,
        completed = completed,
    )
    val presentedDisplay = if (
        sourceValuesCurrent() &&
        (lease == null || lease?.let { CalendarRuntimeRepository.isCurrent(selected, it) } == true)
    ) presented else emptyList()
    val allowSimklFallback = progressSource == WatchProgressSource.SIMKL && simklConnected
    val watched = remember(watchedState.watchedKeys, progress.entries, allowSimklFallback) {
        CalendarWatched(watchedState.watchedKeys, completedCalendarEpisodes(progress.entries), allowSimklFallback)
    }
    val ui = remember(presentedDisplay, today, completed, ready, artwork.useEpisodeThumbnails, details.blurUnwatchedEpisodes, watched) {
        buildCalendarUiState(
            series = presentedDisplay, today = today, isRefreshing = !completed || !ready,
            hasRefreshed = completed && ready,
            artwork = CalendarArtwork(details.blurUnwatchedEpisodes, artwork.useEpisodeThumbnails),
            isWatched = watched::contains,
        )
    }
    CalendarScreen(
        state = ui,
        agendaMotionScope = presentationScope.takeIf { boundSnapshot != null && ready },
        profileUnavailable = !ready && library.isLoaded && !library.isLoading,
        onBack = onBack,
        onOpenSeries = { entry ->
            if (sourceValuesCurrent() && LibraryRepository.calendarLibraryReady(selected.profileId, inputLibrary)) onOpenSeries(entry)
        },
    )
}
