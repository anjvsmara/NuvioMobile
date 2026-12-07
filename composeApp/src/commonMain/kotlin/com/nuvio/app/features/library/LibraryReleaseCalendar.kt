package com.nuvio.app.features.library

// Calendar UI and date/event helpers adapted from NuvioMobile-Enhanced (luqmanfadlli).
// https://github.com/luqmanfadlli/NuvioMobile-Enhanced/blob/enhanced/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.Crossfade
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioModalSurfaceBorder
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.nuvio.app.features.calendar.CalendarScreen
import com.nuvio.app.features.calendar.CalendarSeries
import com.nuvio.app.features.calendar.CalendarEpisode
import com.nuvio.app.features.calendar.CalendarArtwork
import com.nuvio.app.features.calendar.CalendarWatched
import com.nuvio.app.features.calendar.completedCalendarEpisodes
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.calendar.buildCalendarUiState
import com.nuvio.app.features.calendar.calendarToday
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watched.WatchedRepository
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.features.anilist.AniListTracker
import com.nuvio.app.features.anilist.coordinates
import com.nuvio.app.features.anilist.AniListProjection
import com.nuvio.app.features.anilist.currentAiringStamp
import com.nuvio.app.features.anilist.displayAiringDate
import com.nuvio.app.features.anilist.exactDisplayEpisode
import com.nuvio.app.features.anilist.aniListVideoId
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetadataCaller
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Instant
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Calendar-only persistent cache, loaded on demand. Never stores account credentials
// or mutates the original library, tracking, and metadata caches.
private const val CALENDAR_ENTER_MS = 200
private const val CALENDAR_EXIT_MS = 120
internal const val CALENDAR_CACHE_TTL_MS = 3L * 60L * 60L * 1000L
internal fun calendarCacheIsFresh(fetchedAt: Long, now: Long): Boolean =
    fetchedAt > 0L && now >= fetchedAt && now - fetchedAt < CALENDAR_CACHE_TTL_MS

@Serializable
private data class CalendarCachedEpisode(
    val key: String,
    val rawReleaseInfo: String,
    val subtitle: String?,
    val thumbnail: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val videoId: String? = null,
) {
    fun event(item: LibraryItem): LibraryCalendarEvent? {
        val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return null
        return LibraryCalendarEvent(
            key = key, date = date, rawReleaseInfo = rawReleaseInfo, item = item,
            title = item.name, subtitle = subtitle, imageUrl = thumbnail ?: item.banner ?: item.poster,
            sortTitle = "${item.name} ${seasonNumber ?: 0} ${episodeNumber ?: 0}",
            seasonNumber = seasonNumber, episodeNumber = episodeNumber, videoId = videoId,
        )
    }
}
@Serializable
private data class CalendarCacheEntry(val fetchedAt: Long, val episodes: List<CalendarCachedEpisode>)
@Serializable
private data class CalendarCachePayload(val sourceKey: Int, val entries: Map<String, CalendarCacheEntry>)
private val calendarCacheJson = Json { ignoreUnknownKeys = true }
private fun LibraryItem.calendarKey() = "${type.lowercase()}:$id:${trackingProviderId.orEmpty()}:${trackingProviderItemId.orEmpty()}"

private fun LibraryCalendarEvent.cachedEpisode() = CalendarCachedEpisode(
    key, rawReleaseInfo, subtitle, imageUrl, seasonNumber, episodeNumber, videoId,
)


@Composable
internal fun LibraryReleaseCalendar(
    items: List<LibraryItem>,
    onDismiss: () -> Unit,
    onPosterClick: ((LibraryItem) -> Unit)?,
) {
    val authState by AuthRepository.state.collectAsState()
    val profileState by ProfileRepository.state.collectAsState()
    val addonState by AddonRepository.uiState.collectAsState()
    val tmdbSettings by TmdbSettingsRepository.uiState.collectAsState()
    val accountId = (authState as? AuthState.Authenticated)?.userId.orEmpty()
    val profileId = profileState.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val sourceKey = remember(addonState.addons, tmdbSettings) {
        // Do not persist the addon URLs or the TMDB API key in the cache.
        31 * addonState.addons.filter { it.enabled }.map { it.manifestUrl }.hashCode() + tmdbSettings.hashCode()
    }
    var refresh by remember(accountId, profileId, sourceKey) { mutableIntStateOf(0) }
    var handledRefresh by remember(accountId, profileId, sourceKey) { mutableIntStateOf(0) }
    var rawEvents by remember(accountId, profileId, sourceKey, items) { mutableStateOf<List<LibraryCalendarEvent>>(emptyList()) }
    val trackingSettings by TrackingSettingsRepository.uiState.collectAsState()
    val effectiveProgressSource by WatchProgressRepository.activeSourceState.collectAsState()
    val aniListState by AniListTracker.sync.projectionState.collectAsState()
    val aniListAuth by AniListTracker.authState.collectAsState()
    val projection = aniListState.projection.takeIf {
        trackingSettings.watchProgressSource == WatchProgressSource.ANILIST &&
            effectiveProgressSource == WatchProgressSource.ANILIST && aniListAuth.isAuthenticated &&
            aniListState.scope == aniListAuth.scope && aniListState.scope?.profileId == profileId
    }
    val events = remember(items, rawEvents, projection) { mergeCalendarEvents(items.distinctBy { it.calendarKey() }, rawEvents, projection) }
    var loading by remember(accountId, profileId, sourceKey, items) { mutableStateOf(true) }
    var failures by remember(accountId, profileId, sourceKey, items) { mutableIntStateOf(0) }
    LaunchedEffect(accountId, profileId, sourceKey, items, refresh) {
        val forced = refresh != handledRefresh
        handledRefresh = refresh
        loading = true
        failures = 0
        val unique = items.distinctBy { it.calendarKey() }
        val series = unique.filter(LibraryItem::isLibrarySeries)
        val keys = series.map { it.calendarKey() }.toSet()
        val stored = if (accountId.isBlank()) null else withContext(Dispatchers.Default) {
            runCatching {
                LibraryStorage.loadCalendarPayload(accountId, profileId)?.let { calendarCacheJson.decodeFromString<CalendarCachePayload>(it) }
            }.getOrNull()
        }
        val entries = stored?.takeIf { it.sourceKey == sourceKey }?.entries.orEmpty()
            .filterKeys { it in keys }.toMutableMap()
        fun publish() {
            val episodes = series.flatMap { item ->
                entries[item.calendarKey()]?.episodes.orEmpty().mapNotNull { it.event(item) }
            }
            rawEvents = episodes
        }
        publish()
        val now = LibraryClock.nowEpochMs()
        val requested = series.filter { item ->
            forced || entries[item.calendarKey()]?.let { calendarCacheIsFresh(it.fetchedAt, now) } != true
        }
        val permits = Semaphore(3)
        coroutineScope {
            requested.map { item ->
                async {
                    permits.withPermit {
                        val details = try {
                            withTimeoutOrNull(30_000L) {
                                MetaDetailsRepository.fetch(item.type, item.id, cacheResult = false, bypassCache = true, caller = MetadataCaller.CalendarOffline)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        if (details != null) {
                            val episodes = details.videos.mapNotNull { it.toLibraryCalendarEvent(item)?.cachedEpisode() }
                            entries[item.calendarKey()] = CalendarCacheEntry(LibraryClock.nowEpochMs(), episodes)
                            publish()
                        } else {
                            // Keep stale data on a transient per-series error.
                            failures++
                        }
                    }
                }
            }.awaitAll()
        }
        if (accountId.isNotBlank() &&
            (AuthRepository.state.value as? AuthState.Authenticated)?.userId == accountId &&
            ProfileRepository.activeProfileId == profileId &&
            (requested.isNotEmpty() || stored?.entries?.keys != keys)
        ) {
            val payload = CalendarCachePayload(sourceKey, entries.toMap())
            withContext(Dispatchers.Default) {
                runCatching { LibraryStorage.saveCalendarPayload(accountId, profileId, calendarCacheJson.encodeToString(payload)) }
            }
        }
        loading = false
    }
    val metaSettings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsState()
    val artworkSettings by remember {
        ContinueWatchingPreferencesRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.uiState
    }.collectAsState()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsState()
    val progressState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsState()
    val simklConnected by SimklAuthRepository.isAuthenticated.collectAsState()
    val allowSimklFallback = effectiveProgressSource == WatchProgressSource.SIMKL && simklConnected
    val calendarWatched = remember(watchedState.watchedKeys, progressState.entries, allowSimklFallback) {
        CalendarWatched(watchedState.watchedKeys, completedCalendarEpisodes(progressState.entries), allowSimklFallback)
    }
    val today = calendarToday()
    val series = remember(events) {
        events.filter { it.seasonNumber != null && it.episodeNumber != null && it.item.isLibrarySeries() }
            .groupBy { it.item.calendarKey() }.values.map { group ->
                val item = group.first().item
                CalendarSeries(
                    contentId = item.id,
                    contentType = item.type,
                    name = item.name,
                    poster = item.poster,
                    background = item.banner,
                    logo = item.logo,
                    episodes = group.map { event ->
                        val season = requireNotNull(event.seasonNumber)
                        val episode = requireNotNull(event.episodeNumber)
                        val label = "S${season}E${episode}"
                        CalendarEpisode(
                            videoId = event.videoId ?: "${item.id}:$season:$episode",
                            season = season,
                            episode = episode,
                            title = event.subtitle?.removePrefix(label)?.removePrefix(" - ")?.takeIf { it.isNotBlank() && it != "E$episode" },
                            released = event.rawReleaseInfo,
                            thumbnail = event.imageUrl,
                        )
                    },
                    fetchedAt = 0L,
                    nextRefreshAt = 0L,
                )
            }
    }
    val calendarState = remember(series, today, loading, metaSettings.blurUnwatchedEpisodes, artworkSettings.useEpisodeThumbnails, calendarWatched) {
        buildCalendarUiState(
            series = series,
            today = today,
            isRefreshing = loading,
            hasRefreshed = !loading,
            artwork = CalendarArtwork(metaSettings.blurUnwatchedEpisodes, artworkSettings.useEpisodeThumbnails),
            isWatched = calendarWatched::contains,
        )
    }
    CalendarScreen(
        state = calendarState,
        onBack = onDismiss,
        onOpenSeries = { entry ->
            items.firstOrNull { it.id == entry.contentId && it.type == entry.contentType }?.let { onPosterClick?.invoke(it) }
        },
    )
}

private fun mergeCalendarEvents(unique: List<LibraryItem>, cachedEpisodes: List<LibraryCalendarEvent>, projection: AniListProjection?): List<LibraryCalendarEvent> {
    val episodes = cachedEpisodes.map { event ->
        if (projection == null) event else {
            val raw = displayAiringDate(projection, event.item.id, event.videoId, event.seasonNumber, event.episodeNumber, event.rawReleaseInfo)
            val date = parseLibraryCalendarDate(parseEpisodeReleaseLocalDate(raw))
            if (raw == null || raw == event.rawReleaseInfo || date == null) event else event.copy(date = date, rawReleaseInfo = raw)
        }
    }.toMutableList()
    // Only an authenticated AniList progress profile receives an overlay.
    if (projection != null) for (item in unique.filter { it.trackingProviderId == "anilist" && it.isLibrarySeries() }) {
        val representative = item.trackingProviderItemId?.removePrefix("anilist:")?.toLongOrNull()
        val mediaIds = (projection.franchiseMediaIds(item.id) + listOfNotNull(representative)).distinct()
        for (id in mediaIds) {
            val entry = projection.entryByMediaId[id] ?: continue
            if (entry.status.equals("PAUSED", true) || entry.status.equals("DROPPED", true)) continue
            val next = entry.currentAiringStamp() ?: continue
            val localEpisode = next.episode
            val timestamp = next.airingAt
            val mapping = projection.mapping(id) ?: continue
            val (season, episode) = mapping.coordinates(item.id, localEpisode)
            if (season <= 0 || episode <= 0) continue
            val videoId = aniListVideoId(item.id, season, episode)
            val identity = exactDisplayEpisode(projection, item.id, videoId, season, episode) ?: continue
            if (identity.mediaId != id || identity.animeEpisode != localEpisode) continue
            if (episodes.any { it.item.calendarKey() == item.calendarKey() && (it.videoId == videoId || it.seasonNumber == season && it.episodeNumber == episode) }) continue
            val raw = Instant.fromEpochSeconds(timestamp).toString()
            val date = parseLibraryCalendarDate(parseEpisodeReleaseLocalDate(raw)) ?: continue
            episodes += LibraryCalendarEvent(
                key = "anilist:${item.id}:$season:$episode:${date.iso}",
                date = date, rawReleaseInfo = raw, item = item, title = item.name,
                subtitle = "S${season}E${episode}", imageUrl = item.banner ?: item.poster,
                seasonNumber = season, episodeNumber = episode, videoId = videoId,
            )
        }
    }
    val episodeDays = episodes.map { Triple(it.item.type, it.item.id, it.date.iso) }.toSet()
    val fallback = buildLibraryReleaseCalendarFallbackEvents(unique).filterNot {
        Triple(it.item.type, it.item.id, it.date.iso) in episodeDays
    }
    return (episodes + fallback).distinctBy { it.key }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
}

@Composable
private fun LibraryReleaseCalendarPanel(
    events: List<LibraryCalendarEvent>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onPosterClick: ((LibraryItem) -> Unit)?,
    onCalendarEpisodeClick: ((LibraryItem, Int?, Int?) -> Unit)?,
    onMonthRequested: (LibraryCalendarMonth) -> Unit,
    failedSeriesCount: Int = 0,
    onRefresh: (() -> Unit)? = null,
    onRetryFailed: (() -> Unit)? = null,
) {
    val today = remember { parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate()) ?: LibraryCalendarDate(1970, 1, 1) }
    val todayIso = today.iso
    val initialMonth = remember { initialLibraryCalendarMonth() }
    var calendarSelection by remember(initialMonth, todayIso) {
        mutableStateOf(LibraryCalendarSelection(initialMonth, todayIso))
    }
    var monthNavigationDirection by remember { mutableStateOf(1) }
    val visibleMonth = calendarSelection.month
    val selectedDateIso = calendarSelection.dateIso
    val eventsByDate = remember(events) { events.groupBy { event -> event.date.iso } }

    val selectedEvents = eventsByDate[selectedDateIso].orEmpty()
    val dialogScope = rememberCoroutineScope()
    val panelVisibility = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun dismissCalendar(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        panelVisibility.targetState = false
        dialogScope.launch {
            // Remove the dialog only after its panel is fully invisible.
            snapshotFlow { panelVisibility.isIdle && !panelVisibility.currentState && !panelVisibility.targetState }
                .first { it }
            withFrameNanos { }
            onDismiss()
            after()
        }
    }
    val handleEventClick: ((LibraryCalendarEvent) -> Unit)? = when {
        onCalendarEpisodeClick != null -> { event ->
            dismissCalendar { onCalendarEpisodeClick(event.item, event.seasonNumber, event.episodeNumber) }
        }
        onPosterClick != null -> { event ->
            dismissCalendar { onPosterClick(event.item) }
        }
        else -> null
    }
    val selectedDate = parseLibraryCalendarDate(selectedDateIso)
    Dialog(
        onDismissRequest = { dismissCalendar() },
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
                .padding(start = 16.dp, top = 16.dp, end = 16.dp),
        ) {
            val useHorizontalLayout = maxWidth >= 600.dp || maxWidth > maxHeight
            val panelHeight = if (useHorizontalLayout) {
                minOf(maxHeight, 500.dp)
            } else {
                minOf(maxHeight, 700.dp)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { dismissCalendar() },
            )

            AnimatedVisibility(
                visibleState = panelVisibility,
                modifier = Modifier.align(Alignment.TopEnd),
                enter = fadeIn(tween(CALENDAR_ENTER_MS, easing = NuvioTokens.Motion.decelerate)) +
                    scaleIn(tween(CALENDAR_ENTER_MS, easing = NuvioTokens.Motion.decelerate), initialScale = 0.98f),
                exit = fadeOut(tween(CALENDAR_EXIT_MS, easing = NuvioTokens.Motion.standard)),
            ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .height(panelHeight)
                    .clickable(onClick = {}),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 18.dp,
                border = nuvioModalSurfaceBorder(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                ) {
                    LibraryCalendarTopBar(
                        title = stringResource(Res.string.library_calendar_title),
                        subtitle = stringResource(Res.string.library_calendar_exact_dates_only),
                        onDismiss = { dismissCalendar() },
                        isRefreshing = isLoading,
                        onRefresh = onRefresh,
                    )
                    val retryFailed = onRetryFailed ?: onRefresh
                    if (failedSeriesCount > 0 && !isLoading && retryFailed != null) {
                        LibraryCalendarFailureBanner(
                            failedSeriesCount = failedSeriesCount,
                            onRetry = retryFailed,
                        )
                    }

                    when {
                        events.isEmpty() && isLoading -> LibraryCalendarLoadingState()
                        useHorizontalLayout -> {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                LazyColumn(modifier = Modifier.weight(1f)) {
                                    item {
                                        AnimatedContent(
                                            targetState = visibleMonth,
                                            transitionSpec = {
                                                val direction = monthNavigationDirection
                                                (slideInHorizontally(tween(NuvioTokens.Motion.normalMillis, easing = NuvioTokens.Motion.standard)) { width -> direction * width } + fadeIn(tween(NuvioTokens.Motion.fastMillis))) togetherWith
                                                    (slideOutHorizontally(tween(NuvioTokens.Motion.normalMillis, easing = NuvioTokens.Motion.standard)) { width -> -direction * width } + fadeOut(tween(NuvioTokens.Motion.fastMillis)))
                                            },
                                            label = "library-calendar-month",
                                        ) { animatedMonth ->
                                        LibraryCalendarCard(
                                            month = animatedMonth,
                                            monthEventCount = events.count { it.date.iso.take(7) == animatedMonth.key },
                                            eventsByDate = eventsByDate,
                                            selectedDateIso = selectedDateIso,
                                            todayIso = todayIso,
                                            onPrevious = {
                                                monthNavigationDirection = -1
                                                onMonthRequested(visibleMonth.previous())
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.previous(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onNext = {
                                                monthNavigationDirection = 1
                                                onMonthRequested(visibleMonth.next())
                                                calendarSelection = defaultLibraryCalendarSelection(
                                                    events = events,
                                                    month = visibleMonth.next(),
                                                    todayIso = todayIso,
                                                )
                                            },
                                            onToday = {
                                                calendarSelection = LibraryCalendarSelection(
                                                    month = LibraryCalendarMonth(today.year, today.month),
                                                    dateIso = todayIso,
                                                )
                                            },
                                            onDateSelected = { date ->
                                                calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                            },
                                        )
                                        }
                                    }
                                }
                                LazyColumn(modifier = Modifier.weight(1f)) {
                                    libraryCalendarAgendaContent(
                                        selectedDate = selectedDate,
                                        selectedEvents = selectedEvents,
                                        todayIso = todayIso,
                                        isLoading = isLoading,
                                        onEventClick = handleEventClick,
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                item {
                                    AnimatedContent(
                                        targetState = visibleMonth,
                                        transitionSpec = {
                                            val direction = monthNavigationDirection
                                            (slideInHorizontally(tween(NuvioTokens.Motion.normalMillis, easing = NuvioTokens.Motion.standard)) { width -> direction * width } + fadeIn(tween(NuvioTokens.Motion.fastMillis))) togetherWith
                                                (slideOutHorizontally(tween(NuvioTokens.Motion.normalMillis, easing = NuvioTokens.Motion.standard)) { width -> -direction * width } + fadeOut(tween(NuvioTokens.Motion.fastMillis)))
                                        },
                                        label = "library-calendar-month",
                                    ) { animatedMonth ->
                                    LibraryCalendarCard(
                                        month = animatedMonth,
                                        monthEventCount = events.count { it.date.iso.take(7) == animatedMonth.key },
                                        eventsByDate = eventsByDate,
                                        selectedDateIso = selectedDateIso,
                                        todayIso = todayIso,
                                        onPrevious = {
                                            monthNavigationDirection = -1
                                            onMonthRequested(visibleMonth.previous())
                                            calendarSelection = defaultLibraryCalendarSelection(
                                                events = events,
                                                month = visibleMonth.previous(),
                                                todayIso = todayIso,
                                            )
                                        },
                                        onNext = {
                                            monthNavigationDirection = 1
                                            onMonthRequested(visibleMonth.next())
                                            calendarSelection = defaultLibraryCalendarSelection(
                                                events = events,
                                                month = visibleMonth.next(),
                                                todayIso = todayIso,
                                            )
                                        },
                                        onToday = {
                                            calendarSelection = LibraryCalendarSelection(
                                                month = LibraryCalendarMonth(today.year, today.month),
                                                dateIso = todayIso,
                                            )
                                        },
                                        onDateSelected = { date ->
                                            calendarSelection = calendarSelection.copy(dateIso = date.iso)
                                        },
                                    )
                                    }
                                }
                                libraryCalendarAgendaContent(
                                    selectedDate = selectedDate,
                                    selectedEvents = selectedEvents,
                                    todayIso = todayIso,
                                    isLoading = isLoading,
                                    onEventClick = handleEventClick,
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

private fun LazyListScope.libraryCalendarAgendaContent(
    selectedDate: LibraryCalendarDate?,
    selectedEvents: List<LibraryCalendarEvent>,
    todayIso: String,
    isLoading: Boolean,
    onEventClick: ((LibraryCalendarEvent) -> Unit)?,
) {
    item {
        Spacer(modifier = Modifier.height(4.dp))
        Crossfade(
            targetState = selectedDate to selectedEvents.size,
            animationSpec = tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard),
            label = "calendar-agenda",
        ) { (date, count) -> LibraryCalendarAgendaHeader(selectedDate = date, eventCount = count) }
        Spacer(modifier = Modifier.height(12.dp))
    }
    if (selectedEvents.isEmpty()) {
        item { LibraryCalendarNoDayEvents() }
    } else {
        items(items = selectedEvents, key = { event -> event.key }) { event ->
            LibraryCalendarEventRow(
                event = event,
                todayIso = todayIso,
                onClick = onEventClick?.let { eventClick -> { eventClick(event) } },
                animationModifier = Modifier.animateItem(),
            )
        }
    }
    if (isLoading) {
        item { LibraryCalendarInlineLoading() }
    }
    item { Spacer(modifier = Modifier.height(12.dp)) }
}

@Composable
private fun LibraryCalendarTopBar(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onRefresh != null) {
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.size(40.dp),
            ) {
                if (isRefreshing) {
                    NuvioLoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.library_calendar_refresh),
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(Res.string.action_close),
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun LibraryCalendarFailureBanner(
    failedSeriesCount: Int,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (failedSeriesCount == 1) {
                    stringResource(Res.string.library_calendar_failed_series_single)
                } else {
                    stringResource(Res.string.library_calendar_failed_series, failedSeriesCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) {
                Text(
                    text = stringResource(Res.string.library_calendar_retry),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarGlyph(
    modifier: Modifier = Modifier,
    tint: Color,
    cutoutColor: Color,
) {
    Canvas(modifier = modifier) {
        val scale = size.minDimension / 14f
        fun x(value: Float) = value * scale
        fun y(value: Float) = value * scale

        drawRoundRect(
            color = tint,
            topLeft = Offset(x(1.5f), y(2.5f)),
            size = Size(x(11f), y(10f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(1.1f), y(1.1f)),
        )
        drawRect(
            color = cutoutColor,
            topLeft = Offset(x(2.6f), y(5.1f)),
            size = Size(x(8.8f), y(0.9f)),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(x(3.5f), y(1.3f)),
            size = Size(x(1.5f), y(3.1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.7f), y(0.7f)),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(x(9f), y(1.3f)),
            size = Size(x(1.5f), y(3.1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.7f), y(0.7f)),
        )

        val cell = x(1.15f)
        val gap = x(1.05f)
        val startX = x(4.1f)
        val startY = y(7.25f)
        repeat(3) { column ->
            repeat(2) { row ->
                drawRoundRect(
                    color = cutoutColor,
                    topLeft = Offset(startX + column * (cell + gap), startY + row * (cell + gap)),
                    size = Size(cell, cell),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(x(0.22f), y(0.22f)),
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarLoadingState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(28.dp),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(Res.string.library_calendar_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LibraryCalendarInlineLoading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(18.dp),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun LibraryCalendarEmptyState() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.library_calendar_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(Res.string.library_calendar_empty_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LibraryCalendarCard(
    month: LibraryCalendarMonth,
    monthEventCount: Int,
    eventsByDate: Map<String, List<LibraryCalendarEvent>>,
    selectedDateIso: String?,
    todayIso: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onDateSelected: (LibraryCalendarDate) -> Unit,
) {
    val swipeModifier = Modifier.pointerInput(month) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
            onDragEnd = {
                when {
                    totalDrag <= -48f -> onNext()
                    totalDrag >= 48f -> onPrevious()
                }
            },
            onDragCancel = { totalDrag = 0f },
        )
    }
    Surface(
        modifier = swipeModifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(
            MaterialTheme.nuvio.borders.hairline,
            MaterialTheme.nuvio.colors.borderDefault,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(Res.string.library_calendar_previous_month),
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 3.dp),
                ) {
                    Text(
                        text = buildAnnotatedString {
                            append(localizedMonthName(month.month))
                            append(" ")
                            withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)) {
                                append(month.year.toString())
                            }
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = libraryCalendarReleaseCountText(monthEventCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.library_calendar_today), onClick = onToday),
                    color = lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, 0.07f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = calendarSelectedDayLabel(selectedDateIso, todayIso),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(Res.string.library_calendar_next_month),
                        modifier = Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            LibraryCalendarWeekdayHeader()
            LibraryCalendarMonthGrid(
                month = month,
                eventsByDate = eventsByDate,
                selectedDateIso = selectedDateIso,
                todayIso = todayIso,
                onDateSelected = onDateSelected,
            )
        }
    }
}

internal fun calendarSelectedWeekday(dateIso: String): Int? =
    parseLibraryCalendarDate(dateIso)?.let { date -> (firstLibraryCalendarWeekdayOffset(date.year, date.month) + date.day - 1) % 7 }

@Composable
private fun calendarSelectedDayLabel(selected: String?, today: String): String {
    if (selected == null || selected == today) return stringResource(Res.string.library_calendar_today)
    return when (calendarSelectedWeekday(selected)) {
        0 -> stringResource(Res.string.library_calendar_weekday_mon)
        1 -> stringResource(Res.string.library_calendar_weekday_tue)
        2 -> stringResource(Res.string.library_calendar_weekday_wed)
        3 -> stringResource(Res.string.library_calendar_weekday_thu)
        4 -> stringResource(Res.string.library_calendar_weekday_fri)
        5 -> stringResource(Res.string.library_calendar_weekday_sat)
        6 -> stringResource(Res.string.library_calendar_weekday_sun)
        else -> stringResource(Res.string.library_calendar_today)
    }
}

@Composable
private fun LibraryCalendarWeekdayHeader() {
    val labels = listOf(
        stringResource(Res.string.library_calendar_weekday_mon),
        stringResource(Res.string.library_calendar_weekday_tue),
        stringResource(Res.string.library_calendar_weekday_wed),
        stringResource(Res.string.library_calendar_weekday_thu),
        stringResource(Res.string.library_calendar_weekday_fri),
        stringResource(Res.string.library_calendar_weekday_sat),
        stringResource(Res.string.library_calendar_weekday_sun),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
    ) {
        labels.forEach { label ->
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LibraryCalendarMonthGrid(
    month: LibraryCalendarMonth,
    eventsByDate: Map<String, List<LibraryCalendarEvent>>,
    selectedDateIso: String?,
    todayIso: String,
    onDateSelected: (LibraryCalendarDate) -> Unit,
) {
    val cells = remember(month) { libraryCalendarCells(month) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        cells.chunked(7).forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
            ) {
                week.forEach { date ->
                    if (date == null) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                        )
                    } else {
                        val dayEvents = eventsByDate[date.iso].orEmpty()
                        val hasEvents = dayEvents.isNotEmpty()
                        val isSelected = selectedDateIso == date.iso
                        val isToday = todayIso == date.iso
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clickable { onDateSelected(date) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val dayColor = when {
                                isSelected && hasEvents -> MaterialTheme.colorScheme.onPrimary
                                isSelected -> MaterialTheme.colorScheme.onSurfaceVariant
                                hasEvents || isToday -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val selectedColor by animateColorAsState(
                                when {
                                    isSelected && hasEvents -> MaterialTheme.colorScheme.primary
                                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = NuvioTokens.Opacity.selected)
                                    else -> Color.Transparent
                                },
                                animationSpec = tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard),
                                label = "calendar-day-selection",
                            )
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(selectedColor)
                                    .then(
                                        if (!isSelected && isToday) {
                                            Modifier.border(
                                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                                                RoundedCornerShape(13.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = date.day.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = dayColor,
                                    fontWeight = if (hasEvents) FontWeight.Bold else FontWeight.Normal,
                                    modifier = if (hasEvents && isSelected) {
                                        Modifier.padding(bottom = 6.dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                if (hasEvents && !isToday) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = if (isSelected) 5.dp else 2.dp)
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryCalendarAgendaHeader(
    selectedDate: LibraryCalendarDate?,
    eventCount: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringResource(Res.string.library_calendar_agenda),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = selectedDate?.let(::displayLibraryCalendarEventDate).orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            color = lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, 0.07f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = libraryCalendarReleaseCountText(eventCount),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun libraryCalendarReleaseCountText(count: Int): String =
    if (count == 1) {
        stringResource(Res.string.library_calendar_release_count_single)
    } else {
        stringResource(Res.string.library_calendar_release_count, count)
    }

@Composable
private fun LibraryCalendarNoDayEvents() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    LibraryCalendarGlyph(
                        modifier = Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        cutoutColor = MaterialTheme.colorScheme.primaryContainer,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(Res.string.library_calendar_no_day_events_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.library_calendar_no_day_events_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarEventRow(
    event: LibraryCalendarEvent,
    todayIso: String,
    onClick: (() -> Unit)?,
    animationModifier: Modifier = Modifier,
) {
    val isUpcoming = event.date.iso > todayIso
    val modifier = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Surface(
        modifier = animationModifier.then(modifier).padding(bottom = 10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryCalendarEventArtwork(event = event)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                event.subtitle?.let { subtitle ->
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        if (isUpcoming) {
                            Res.string.library_calendar_upcoming
                        } else {
                            Res.string.library_calendar_available
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LibraryCalendarEventArtwork(event: LibraryCalendarEvent) {
    Box(
        modifier = Modifier
            .size(width = 104.dp, height = 62.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, 0.07f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!event.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = event.imageUrl,
                contentDescription = event.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${event.date.day} ${localizedShortMonthName(event.date.month)}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private data class LibraryCalendarEvent(
    val key: String,
    val date: LibraryCalendarDate,
    val rawReleaseInfo: String,
    val item: LibraryItem,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val sortTitle: String = title,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val videoId: String? = null,
)

private data class LibraryCalendarSelection(
    val month: LibraryCalendarMonth,
    val dateIso: String,
)

internal data class LibraryCalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val iso: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

internal data class LibraryCalendarMonth(
    val year: Int,
    val month: Int,
) {
    val key: String = "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}"
    val displayTitle: String = "${localizedMonthName(month)} $year"

    fun previous(): LibraryCalendarMonth =
        if (month == 1) LibraryCalendarMonth(year - 1, 12) else copy(month = month - 1)

    fun next(): LibraryCalendarMonth =
        if (month == 12) LibraryCalendarMonth(year + 1, 1) else copy(month = month + 1)
}

private fun buildLibraryReleaseCalendarFallbackEvents(items: List<LibraryItem>): List<LibraryCalendarEvent> =
    items
        .asSequence()
        .mapNotNull { item ->
            val rawReleaseInfo = item.releaseInfo?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return@mapNotNull null
            LibraryCalendarEvent(
                key = "item:${item.type}:${item.id}:${date.iso}",
                date = date,
                rawReleaseInfo = rawReleaseInfo,
                item = item,
                title = item.name,
                imageUrl = item.banner ?: item.poster,
                sortTitle = item.name,
            )
        }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.item.name.lowercase() })
        .toList()

private fun MetaVideo.toLibraryCalendarEvent(item: LibraryItem): LibraryCalendarEvent? {
    val rawReleaseInfo = released?.takeIf { it.isNotBlank() } ?: return null
    val date = parseLibraryCalendarDate(rawReleaseInfo) ?: return null
    val seasonNumber = season?.takeIf { it > 0 }
    val episodeNumber = episode?.takeIf { it > 0 }
    val episodeLabel = when {
        seasonNumber != null && episodeNumber != null -> "S${seasonNumber}E${episodeNumber}"
        episodeNumber != null -> "E$episodeNumber"
        else -> null
    }
    val subtitle = listOfNotNull(episodeLabel, title.takeIf { it.isNotBlank() })
        .joinToString(" - ")
        .takeIf { it.isNotBlank() }
    return LibraryCalendarEvent(
        key = "episode:${item.type}:${item.id}:${season ?: 0}:${episode ?: id}:${date.iso}",
        date = date,
        rawReleaseInfo = rawReleaseInfo,
        item = item,
        title = item.name,
        subtitle = subtitle,
        imageUrl = thumbnail ?: item.banner ?: item.poster,
        sortTitle = "${item.name} ${season ?: 0} ${episode ?: 0} $title",
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        videoId = id,
    )
}

private fun LibraryItem.isLibrarySeries(): Boolean =
    type.equals("series", ignoreCase = true) ||
        type.equals("tv", ignoreCase = true) ||
        type.equals("show", ignoreCase = true) ||
        type.equals("tvshow", ignoreCase = true)

internal fun parseLibraryCalendarDate(raw: String?): LibraryCalendarDate? {
    val datePart = raw
        ?.trim()
        ?.substringBefore('T')
        ?.takeIf { it.length == 10 }
        ?: return null
    val parts = datePart.split('-')
    if (parts.size != 3) return null
    val year = parts[0].toIntOrNull()?.takeIf { it in 1000..9999 } ?: return null
    val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    val day = parts[2].toIntOrNull()?.takeIf { it in 1..daysInLibraryCalendarMonth(year, month) } ?: return null
    return LibraryCalendarDate(year, month, day)
}

private fun initialLibraryCalendarMonth(): LibraryCalendarMonth {
    val today = parseLibraryCalendarDate(CurrentDateProvider.todayIsoDate())
        ?: LibraryCalendarDate(1970, 1, 1)
    return LibraryCalendarMonth(today.year, today.month)
}

private fun defaultLibraryCalendarSelectedDate(
    monthEvents: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): String? {
    val isCurrentMonth = todayIso.take(7) == month.key
    return monthEvents
        .firstOrNull { event -> !isCurrentMonth || event.date.iso >= todayIso }
        ?.date
        ?.iso
        ?: monthEvents.firstOrNull()?.date?.iso
}

private fun defaultLibraryCalendarSelection(
    events: List<LibraryCalendarEvent>,
    month: LibraryCalendarMonth,
    todayIso: String,
): LibraryCalendarSelection {
    val monthEvents = events
        .filter { event -> event.date.year == month.year && event.date.month == month.month }
        .sortedWith(compareBy<LibraryCalendarEvent> { it.date.iso }.thenBy { it.sortTitle.lowercase() })
    return LibraryCalendarSelection(
        month = month,
        dateIso = defaultLibraryCalendarSelectedDate(monthEvents, month, todayIso)
            ?: LibraryCalendarDate(month.year, month.month, 1).iso,
    )
}

private fun displayLibraryCalendarEventDate(date: LibraryCalendarDate): String =
    "${localizedMonthName(date.month)} ${date.day}, ${date.year}"

internal fun libraryCalendarCells(month: LibraryCalendarMonth): List<LibraryCalendarDate?> {
    val firstDayOffset = firstLibraryCalendarWeekdayOffset(month.year, month.month)
    val days = daysInLibraryCalendarMonth(month.year, month.month)
    val cells = MutableList<LibraryCalendarDate?>(firstDayOffset) { null }
    for (day in 1..days) {
        cells += LibraryCalendarDate(month.year, month.month, day)
    }
    while (cells.size % 7 != 0) {
        cells += null
    }
    return cells
}

private fun firstLibraryCalendarWeekdayOffset(year: Int, month: Int): Int {
    val epochDay = isoEpochDay(LibraryCalendarDate(year, month, 1).iso)
    val raw = (epochDay + 3L) % 7L
    return if (raw < 0L) (raw + 7L).toInt() else raw.toInt()
}

private fun daysInLibraryCalendarMonth(year: Int, month: Int): Int =
    when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLibraryCalendarLeapYear(year)) 29 else 28
        else -> 30
    }

private fun isLibraryCalendarLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

private fun isoEpochDay(date: String): Long {
    val year = date.substring(0, 4).toLong()
    val month = date.substring(5, 7).toLong()
    val day = date.substring(8, 10).toLong()

    val adjustedYear = year - if (month <= 2L) 1L else 0L
    val era = if (adjustedYear >= 0L) adjustedYear / 400L else (adjustedYear - 399L) / 400L
    val yearOfEra = adjustedYear - era * 400L
    val adjustedMonth = month + if (month > 2L) -3L else 9L
    val dayOfYear = (153L * adjustedMonth + 2L) / 5L + day - 1L
    val dayOfEra = yearOfEra * 365L + yearOfEra / 4L - yearOfEra / 100L + dayOfYear
    return era * 146_097L + dayOfEra - 719_468L
}

