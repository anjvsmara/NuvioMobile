package com.nuvio.app.features.details

import com.nuvio.app.navigation.DetailEpisodeFocus

/** Resolve a presentation target only; ambiguous provider aliases must not select another episode. */
internal fun resolveDetailEpisodeFocus(
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    focus: DetailEpisodeFocus,
): Pair<Int, MetaVideo>? {
    val episodes = groupedEpisodes.flatMap { (season, videos) ->
        videos.filter { it.season != null || it.episode != null }.map { season to it }
    }
    if (focus.videoId.isNotBlank()) {
        val exact = episodes.filter { it.second.id == focus.videoId }
        if (exact.isNotEmpty()) return exact.singleOrNull()
    }
    val number = focus.episodeNumber ?: return null
    return episodes.singleOrNull { (season, video) ->
        video.episode == number && (focus.seasonNumber == null || season == focus.seasonNumber)
    }
}
