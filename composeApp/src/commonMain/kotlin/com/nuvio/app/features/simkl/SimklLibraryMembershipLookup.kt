package com.nuvio.app.features.simkl

import com.nuvio.app.features.library.LibraryMembershipLookup
import com.nuvio.app.features.tracking.TrackingExternalIds
import com.nuvio.app.features.tracking.parseTrackingExternalIds

/**
 * Snapshot-only membership index adapted from upstream Beta 7.
 * This function does not establish snapshot ownership. The caller must admit
 * the snapshot and guard its lifetime before exposing the lookup to UI.
 */
internal fun SimklSyncSnapshot.libraryMembershipLookup(
    preference: SimklAnimeIdPreference,
): LibraryMembershipLookup {
    val keys = HashSet<String>()
    entries.forEach { entry ->
        if (simklLibraryStatusDefinitions.none { it.status == entry.status }) return@forEach
        if (entry.status == SimklListStatus.DROPPED) return@forEach
        val media = entry.media ?: return@forEach
        val type = if (entry.isMovieEntry()) "movie" else "series"
        val types = if (entry.mediaType == SimklMediaType.ANIME) listOf(type, "anime") else listOf(type)
        val aliases = media.toTrackingExternalIds().membershipAliases()
        val canonical = media.canonicalContentId(preference)?.trim()?.lowercase()?.takeIf(String::isNotBlank)
        types.forEach { contentType ->
            canonical?.let { keys += "$contentType|$it" }
            aliases.forEach { alias -> keys += "$contentType|$alias" }
        }
    }
    return LibraryMembershipLookup { itemId, itemType ->
        val type = itemType.trim().lowercase()
        type in setOf("movie", "series", "anime") && (
            "$type|${itemId.trim().lowercase()}" in keys ||
                parseTrackingExternalIds(itemId).membershipAliases().any { alias -> "$type|$alias" in keys }
            )
    }
}

private fun TrackingExternalIds.membershipAliases(): List<String> = listOfNotNull(
    imdb?.takeIf(String::isNotBlank)?.let { "imdb:${it.lowercase()}" },
    tmdb?.let { "tmdb:$it" },
    tvdb?.takeIf(String::isNotBlank)?.let { "tvdb:${it.lowercase()}" },
    simkl?.let { "simkl:$it" },
    mal?.let { "mal:$it" },
    anidb?.let { "anidb:$it" },
    anilist?.let { "anilist:$it" },
    kitsu?.let { "kitsu:$it" },
)
