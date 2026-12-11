package com.nuvio.app.features.simkl

import kotlinx.serialization.json.JsonPrimitive

/**
 * Structural gate only: explicit category and usable membership rows.
 * The caller must independently prove full response semantics and account/session.
 * Never interpret a missing category or malformed row as an empty collection.
 */
internal fun SimklAllItemsResponse.validatedBookmarkEntries(type: SimklMediaType): List<SimklLibraryEntry>? {
    if (type !in presentTypes()) return null
    val rows = entriesFor(type)
    val keys = HashSet<String>()
    for (row in rows) {
        if (row.status == null || (row.show == null) == (row.movie == null)) return null
        if (type == SimklMediaType.MOVIES && row.movie == null) return null
        if (type == SimklMediaType.SHOWS && row.show == null) return null
        val media = row.media ?: return null
        val rawId = media.ids["simkl"] ?: media.ids["simkl_id"]
        val id = (rawId as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (!keys.add("${type.apiValue}:$id")) return null
    }
    return rows
}
