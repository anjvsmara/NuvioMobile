package com.nuvio.app.features.details

import com.nuvio.app.features.anilist.ANILIST_SOURCE_LOCAL
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId

/** Presentation-only fallback; no cross-parent or inferred season mapping. */
internal fun aniListEpisodeBarFallbacks(
    parentId: String,
    episodes: List<MetaVideo>,
    rows: List<WatchProgressEntry>,
): Map<String, WatchProgressEntry> {
    if (parentId.isBlank()) return emptyMap()
    val scopedRows = rows.filter { it.parentMetaId == parentId }
    val byCoordinate = scopedRows.groupBy { it.seasonNumber to it.episodeNumber }
    val episodeCoordinates = episodes.groupBy { it.season to it.episode }
    val episodeIds = episodes.groupBy { it.id }
    val rowIdCounts = scopedRows.groupingBy { it.videoId }.eachCount()
    val videoOwners = mutableMapOf<String, MutableSet<Int>>()
    episodes.forEachIndexed { index, episode ->
        val playbackId = buildPlaybackVideoId(parentId, episode.season, episode.episode, episode.id)
        videoOwners.getOrPut(episode.id) { mutableSetOf() }.add(index)
        videoOwners.getOrPut(playbackId) { mutableSetOf() }.add(index)
    }
    return buildMap {
        for ((index, episode) in episodes.withIndex()) {
            val season = episode.season ?: continue
            val number = episode.episode ?: continue
            if (season < 0 || number <= 0 || episode.id.isBlank()) continue
            if (episodeCoordinates[season to number]?.size != 1 || episodeIds[episode.id]?.size != 1) continue
            val row = byCoordinate[season to number]?.singleOrNull() ?: continue
            if (row.source != ANILIST_SOURCE_LOCAL || row.isEffectivelyCompleted || row.videoId.isBlank()) continue
            if (row.progressPercent?.let { !it.isFinite() || it <= 0f || it >= 100f } == true) continue
            if (!row.progressFraction.isFinite() || row.progressFraction <= 0f || row.progressFraction >= 1f) continue
            if (rowIdCounts[row.videoId] != 1) continue
            if (videoOwners[row.videoId]?.any { it != index } == true) continue
            put(episode.id, row)
        }
    }
}
