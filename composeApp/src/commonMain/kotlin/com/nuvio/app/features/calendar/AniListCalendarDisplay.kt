package com.nuvio.app.features.calendar

import com.nuvio.app.features.anilist.AniListAiringStamp
import com.nuvio.app.features.anilist.AniListProjection
import com.nuvio.app.features.anilist.aniListVideoId
import com.nuvio.app.features.anilist.coordinates
import com.nuvio.app.features.anilist.currentAiringStamp
import com.nuvio.app.features.anilist.displayAiringDate
import com.nuvio.app.features.anilist.exactDisplayEpisode
import com.nuvio.app.features.library.LibraryItem

/**
 * Calendar presentation only. The caller must supply a projection verified against the
 * effective AniList tracking source, authorization and active account/profile. Never feed
 * this result back into CalendarStorage, CalendarSync, tracking or playback.
 */
internal fun calendarSeriesForAniListDisplay(
    raw: List<CalendarSeries>,
    library: List<LibraryItem>,
    projection: AniListProjection?,
    completeSchedules: Map<Long, Map<Int, AniListAiringStamp>> = emptyMap(),
): List<CalendarSeries> {
    if (projection == null) return raw
    val result = raw.map { series ->
        val episodes = series.episodes.map { episode ->
            val date = displayAiringDate(
                projection, series.contentId, episode.videoId, episode.season,
                episode.episode, episode.released, completeSchedules,
            )
            if (date == null || date == episode.released) episode else episode.copy(released = date)
        }
        if (episodes == series.episodes) series else series.copy(episodes = episodes)
    }.toMutableList()

    // Retain the legacy Extra behavior of displaying an exact known next episode even
    // when an addon has not returned that episode yet. Never guess a mapping.
    for (item in library.distinctBy { it.type to it.id }) {
        if (item.trackingProviderId != "anilist" ||
            item.type.lowercase() !in setOf("series", "tv", "show", "tvshow")
        ) continue
        val representative = item.trackingProviderItemId?.removePrefix("anilist:")?.toLongOrNull()
        val mediaIds = (projection.franchiseMediaIds(item.id) + listOfNotNull(representative)).distinct()
        for (mediaId in mediaIds) {
            val entry = projection.entryByMediaId[mediaId] ?: continue
            if (entry.status.equals("PAUSED", true) || entry.status.equals("DROPPED", true)) continue
            val next = entry.currentAiringStamp() ?: continue
            val stamp = if (mediaId in completeSchedules) {
                completeSchedules[mediaId]?.get(next.episode) ?: continue
            } else next
            val mapping = projection.mapping(mediaId) ?: continue
            val (season, number) = mapping.coordinates(item.id, stamp.episode)
            if (season <= 0 || number <= 0) continue
            val videoId = aniListVideoId(item.id, season, number)
            val identity = exactDisplayEpisode(projection, item.id, videoId, season, number) ?: continue
            if (identity.mediaId != mediaId || identity.animeEpisode != stamp.episode) continue
            val date = stamp.iso() ?: continue
            val index = result.indexOfFirst { it.contentId == item.id && it.contentType == item.type }
            val existing = result.getOrNull(index)
            if (existing?.episodes.orEmpty().any {
                    it.videoId == videoId || (it.season == season && it.episode == number)
                }) continue
            val episode = CalendarEpisode(
                videoId = videoId, season = season, episode = number,
                released = date, thumbnail = item.banner ?: item.poster,
            )
            if (existing != null) {
                result[index] = existing.copy(episodes = existing.episodes + episode)
            } else {
                result += CalendarSeries(
                    contentId = item.id, contentType = item.type, name = item.name,
                    poster = item.poster, background = item.banner, logo = item.logo,
                    episodes = listOf(episode), fetchedAt = 0L, nextRefreshAt = 0L,
                )
            }
        }
    }
    return result
}
