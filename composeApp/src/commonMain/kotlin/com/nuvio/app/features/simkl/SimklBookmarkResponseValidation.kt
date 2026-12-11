package com.nuvio.app.features.simkl

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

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
        if (media.ids.values.any { it !is JsonPrimitive }) return null
        val rawId = media.ids["simkl"] ?: media.ids["simkl_id"]
        val id = (rawId as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (!keys.add("${type.apiValue}:$id")) return null
    }
    return rows
}

private val bookmarkResponseJson = Json { ignoreUnknownKeys = true }

/**
 * Only for an authenticated, successful, unfiltered per-type GET /sync/all-items/{type}.
 * SIMKL documents {} and legacy null for empty lists. An error envelope, missing
 * requested type in a nonempty object, wrong category, or partial row is not empty.
 * Account/session and request completeness must be established by the caller.
 */
internal fun decodeSimklBookmarkCategory(body: String, type: SimklMediaType): List<SimklLibraryEntry>? {
    return try {
        when (val root = bookmarkResponseJson.parseToJsonElement(body)) {
            JsonNull -> emptyList()
            is JsonObject -> when {
                root.isEmpty() -> emptyList()
                root.keys != setOf(type.apiValue) -> null
                root[type.apiValue] !is JsonArray -> null
                else -> bookmarkResponseJson.decodeFromJsonElement<SimklAllItemsResponse>(root)
                    .validatedBookmarkEntries(type)
            }
            else -> null
        }
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Sequential, all-or-nothing presentation read. No polling or retries here. */
internal suspend fun collectSimklBookmarkCategories(
    isCurrent: () -> Boolean,
    fetch: suspend (SimklMediaType) -> String,
): List<SimklLibraryEntry>? {
    val result = mutableListOf<SimklLibraryEntry>()
    for (type in SimklMediaType.entries) {
        if (!isCurrent()) return null
        val body = fetch(type)
        if (!isCurrent()) return null
        val rows = decodeSimklBookmarkCategory(body, type) ?: return null
        result.addAll(rows)
    }
    return result.takeIf { isCurrent() }
}
