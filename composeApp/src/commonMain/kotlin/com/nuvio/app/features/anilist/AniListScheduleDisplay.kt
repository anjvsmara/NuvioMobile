package com.nuvio.app.features.anilist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
data class AniListAiringStamp(val mediaId: Long, val episode: Int, val airingAt: Long) {
    internal fun iso(): String? = runCatching { Instant.fromEpochSeconds(airingAt).toString() }.getOrNull()
}

internal fun AniListEntry.currentAiringStamp(): AniListAiringStamp? {
    val item = media ?: return null
    if (item.id != mediaId || item.isMovie || item.status != AniListMediaStatus.RELEASING) return null
    val next = item.nextAiringEpisode ?: return null
    val episode = next.episode?.takeIf { it > 0 && (item.totalEpisodeCount() <= 0 || it <= item.totalEpisodeCount()) } ?: return null
    val timestamp = next.airingAt?.takeIf { it > 0 } ?: return null
    return AniListAiringStamp(mediaId, episode, timestamp).takeIf { it.iso() != null }
}

/** Retain only elapsed schedules for which the next known episode advanced.
 * A postponed/cancelled or merely missing future timestamp is never persisted as history. */
internal fun retainAiringHistory(
    previous: AniListSyncSnapshot,
    entries: List<AniListEntry>,
    nowMs: Long,
): List<AniListAiringStamp> {
    val nextById = entries.associateBy { it.mediaId }
    val result = previous.airingHistory.filter { it.mediaId in nextById }.associateBy { it.mediaId to it.episode }.toMutableMap()
    for (entry in previous.entries) {
        val old = entry.currentAiringStamp() ?: continue
        val updated = nextById[old.mediaId] ?: continue
        val next = updated.currentAiringStamp()
        if (old.airingAt <= nowMs / 1_000L &&
            (next != null && next.episode > old.episode ||
                updated.media?.let { it.status == AniListMediaStatus.FINISHED && it.totalEpisodeCount() >= old.episode } == true)) {
            result[old.mediaId to old.episode] = old
        }
    }
    // A live schedule supersedes any retained value for the same episode.
    entries.mapNotNull(AniListEntry::currentAiringStamp).forEach { result.remove(it.mediaId to it.episode) }
    return result.values.sortedByDescending { it.airingAt }.take(5_000)
}

internal data class AniListDisplayEpisode(val mediaId: Long, val animeEpisode: Int)

/** Only native episode IDs or explicit IMDb episode coordinates are accepted.
 * No title match, nearest-season guess, offset extrapolation or fallback to episode 1. */
internal fun exactDisplayEpisode(
    projection: AniListProjection,
    contentId: String,
    videoId: String?,
    season: Int?,
    episode: Int?,
): AniListDisplayEpisode? {
    val parent = contentId.trim().lowercase()
    val video = videoId?.trim()?.lowercase() ?: return null
    if ((season ?: 0) <= 0 || (episode ?: 0) <= 0) return null
    val candidates = projection.franchiseMediaIds(parent)
    val native = parseAniListAnimeVideoId(parent)
    if (native != null && parent == "${native.prefix}:${native.id}") {
        val part = parseAniListAnimeVideoId(video) ?: return null
        val number = part.episode?.takeIf { it > 0 } ?: return null
        if (part.prefix != native.prefix || part.id != native.id || video != "$parent:$number" || season != 1 || episode != number) return null
        val mediaId = candidates.singleOrNull() ?: return null
        val media = projection.entryByMediaId[mediaId]?.media ?: return null
        if (media.isMovie || (media.totalEpisodeCount() > 0 && number > media.totalEpisodeCount())) return null
        return AniListDisplayEpisode(mediaId, number)
    }
    if (!parent.matches(Regex("tt[0-9]+")) || video != "$parent:$season:$episode") return null
    return candidates.flatMap { mediaId ->
        val mapping = projection.mapping(mediaId) ?: return@flatMap emptyList()
        if (!mapping.isImdbContent(parent) || !mapping.seasonResolved || projection.entryByMediaId[mediaId]?.media?.isMovie != false) return@flatMap emptyList()
        mapping.episodes.filter { it.season == season && it.episode == episode && it.anime > 0 }
            .map { AniListDisplayEpisode(mediaId, it.anime) }
    }.distinct().singleOrNull()
}

internal fun displayAiringDate(
    projection: AniListProjection,
    contentId: String,
    videoId: String?,
    season: Int?,
    episode: Int?,
    original: String?,
    completeSchedules: Map<Long, Map<Int, AniListAiringStamp>> = emptyMap(),
): String? {
    val identity = exactDisplayEpisode(projection, contentId, videoId, season, episode) ?: return original
    completeSchedules[identity.mediaId]?.let { return it[identity.animeEpisode]?.iso() ?: original }
    val current = projection.entryByMediaId[identity.mediaId]?.currentAiringStamp()
    val stamp = current?.takeIf { it.episode == identity.animeEpisode }
        ?: projection.snapshot.airingHistory.singleOrNull { it.mediaId == identity.mediaId && it.episode == identity.animeEpisode }
    return stamp?.iso() ?: original
}

internal data class AniListAiringDisplay(
    val projection: AniListProjection,
    val completeSchedules: Map<Long, Map<Int, AniListAiringStamp>>,
)

internal val LocalAniListAiringDisplay = compositionLocalOf<AniListAiringDisplay?> { null }

@Composable
internal fun rememberAniListAiringDisplay(
    contentIds: Set<String>,
    enabled: Boolean = true,
): AniListAiringDisplay? {
    val effectiveSource by WatchProgressRepository.activeSourceState.collectAsState()
    val selection by CalendarRuntimeRepository.selection.collectAsState()
    val projection by AniListTracker.sync.projectionState.collectAsState()
    val authorization by AniListTracker.authState.collectAsState()
    val cache by AniListTracker.airingSchedules.state.collectAsState()
    val selected = selection
    val viewer = authorization.viewer
    val scope = if (enabled && effectiveSource == WatchProgressSource.ANILIST &&
        authorization.isAuthenticated && selected != null && viewer != null &&
        authorization.scope.profileId == selected.profileId &&
        projection.scope == authorization.scope && CalendarRuntimeRepository.isReady(selected)
    ) AniListAiringScope(selected, authorization.scope, viewer.id) else null

    val mediaIds = remember(scope, projection, contentIds) {
        if (scope == null) emptyList() else contentIds.flatMap(projection.projection::franchiseMediaIds)
            .distinct()
            .filter { it in 1..Int.MAX_VALUE.toLong() }
            .mapNotNull(projection.projection.entryByMediaId::get)
            .filter { entry ->
                entry.media?.isMovie == false &&
                    entry.status != AniListListStatus.PAUSED && entry.status != AniListListStatus.DROPPED
            }
            .sortedByDescending { it.media?.status == AniListMediaStatus.RELEASING }
            .map { it.mediaId }
    }
    LaunchedEffect(scope, mediaIds) {
        if (scope == null || mediaIds.isEmpty()) return@LaunchedEffect
        fun isCurrent(): Boolean {
            val auth = AniListTracker.authState.value
            return WatchProgressRepository.activeSourceState.value == WatchProgressSource.ANILIST &&
                auth.isAuthenticated && auth.scope == scope.authorization && auth.viewer?.id == scope.viewerId &&
                AniListTracker.sync.projectionState.value.scope == scope.authorization &&
                CalendarRuntimeRepository.isReady(scope.selection)
        }
        while (isCurrent()) {
            val retryAt = AniListTracker.airingSchedules.refresh(scope, mediaIds, ::isCurrent)
            delay((retryAt - Clock.System.now().toEpochMilliseconds()).coerceAtLeast(1_000L))
        }
    }
    if (scope == null) return null
    val complete = remember(scope, cache, mediaIds) {
        val now = Clock.System.now().toEpochMilliseconds()
        cache.takeIf { it.scope == scope }?.schedules.orEmpty()
            .filterValues { it.expiresAt > now }
            .mapValues { it.value.episodes }
    }
    return remember(projection.projection, complete) { AniListAiringDisplay(projection.projection, complete) }
}

/** A presentation-only value, deliberately never returned as a modified MetaVideo. */
@Composable
internal fun episodeReleaseForDisplay(contentId: String, video: MetaVideo): String? {
    val display = LocalAniListAiringDisplay.current ?: return video.released
    return displayAiringDate(
        display.projection, contentId, video.id, video.season, video.episode, video.released, display.completeSchedules,
    )
}
