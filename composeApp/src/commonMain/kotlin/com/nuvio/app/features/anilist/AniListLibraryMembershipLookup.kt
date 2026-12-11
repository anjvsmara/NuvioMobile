package com.nuvio.app.features.anilist

import com.nuvio.app.features.library.LibraryMembershipLookup

/**
 * Presentation-only typed index for a supplied AniList snapshot.
 * Viewer equality is necessary but not sufficient for lifecycle admission.
 * No auth, refresh, mapping resolution or tracking mutation is performed.
 */
internal fun AniListSyncSnapshot.libraryMembershipLookup(
    expectedViewerId: Long,
): LibraryMembershipLookup {
    if (expectedViewerId <= 0L || viewerId != expectedViewerId || checkedAtEpochMs == null) {
        return LibraryMembershipLookup.NONE
    }
    val idsByKey = mutableMapOf<String, MutableSet<Long>>()
    entries.forEach { entry ->
        val media = entry.media ?: return@forEach
        if (media.id <= 0L || media.id != entry.mediaId || aniListStatusDefinitionFor(entry.status) == null) {
            return@forEach
        }
        val type = when (media.format?.uppercase()) {
            "MOVIE" -> "movie"
            "TV", "TV_SHORT", "ONA", "OVA", "SPECIAL", "MUSIC" -> "series"
            else -> return@forEach
        }
        val mapping = mappings[media.id]?.takeIf { it.anilist == media.id } ?: fallbackAniListMapping(media)
        val aliases = mapping.aliases() + "anilist:${media.id}"
        listOf(type, "anime").forEach { contentType ->
            aliases.forEach { alias ->
                val normalized = alias.trim().lowercase()
                if (normalized.isNotEmpty()) {
                    idsByKey.getOrPut("$contentType|$normalized") { mutableSetOf() }.add(media.id)
                }
            }
        }
    }
    // Ambiguous external aliases are not evidence of one exact membership.
    val keys = idsByKey.filterValues { it.size == 1 }.keys.toHashSet()
    return LibraryMembershipLookup { itemId, itemType ->
        val type = itemType.trim().lowercase()
        val id = itemId.trim().lowercase()
        val normalized = if (id.startsWith("imdb:")) id.removePrefix("imdb:") else id
        "$type|$normalized" in keys
    }
}
