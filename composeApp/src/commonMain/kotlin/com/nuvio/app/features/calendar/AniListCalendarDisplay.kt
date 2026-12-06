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
    today: Long = calendarToday(),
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

    // Add display-only rows for scheduled episodes missing from the addon.
    for (item in library.distinctBy { it.type to it.id }) {
        if (item.trackingProviderId != "anilist" ||
            item.type.lowercase() !in setOf("series", "tv", "show", "tvshow")
        ) continue
        val representative = item.trackingProviderItemId?.removePrefix("anilist:")?.toLongOrNull()
        val mediaIds = (projection.franchiseMediaIds(item.id) + listOfNotNull(representative)).distinct()
        val index = result.indexOfFirst { it.contentId == item.id && it.contentType == item.type }
        val existing = result.getOrNull(index)
        val episodes = existing?.episodes.orEmpty().toMutableList()
        val videoIds = episodes.mapTo(HashSet()) { it.videoId }
        val episodeCoordinates = episodes.mapTo(HashSet()) { it.season to it.episode }
        for (mediaId in mediaIds) {
            val entry = projection.entryByMediaId[mediaId] ?: continue
            if (entry.status.equals("PAUSED", true) || entry.status.equals("DROPPED", true)) continue
            val complete = completeSchedules[mediaId]
            val stamps = complete?.values ?: listOfNotNull(entry.currentAiringStamp())
            val mapping = projection.mapping(mediaId) ?: continue
            for (stamp in stamps) {
                if (complete != null && calendarToday(stamp.airingAt * 1_000L) !in today..(today + CALENDAR_FUTURE_DAYS)) continue
                val (season, number) = mapping.coordinates(item.id, stamp.episode)
                if (season <= 0 || number <= 0) continue
                val videoId = aniListVideoId(item.id, season, number)
                val identity = exactDisplayEpisode(projection, item.id, videoId, season, number) ?: continue
                if (identity.mediaId != mediaId || identity.animeEpisode != stamp.episode) continue
                val date = stamp.iso() ?: continue
                if (videoId in videoIds || (season to number) in episodeCoordinates) continue
                videoIds += videoId
                episodeCoordinates += season to number
                episodes += CalendarEpisode(
                    videoId = videoId, season = season, episode = number,
                    // AniList schedules do not provide an episode still.
                    // Keep series artwork in the series fields, not thumbnail.
                    released = date,
                )
            }
        }
        if (episodes.size == existing?.episodes.orEmpty().size) continue
        if (existing != null) {
            result[index] = existing.copy(
                episodes = episodes,
                poster = existing.poster?.takeIf { it.isNotBlank() } ?: item.poster,
                background = existing.background?.takeIf { it.isNotBlank() } ?: item.banner,
            )
        } else {
            result += CalendarSeries(
                contentId = item.id, contentType = item.type, name = item.name,
                poster = item.poster, background = item.banner, logo = item.logo,
                episodes = episodes, fetchedAt = 0L, nextRefreshAt = 0L,
            )
        }
    }
    return result
}
