package com.nuvio.app.features.calendar

/**
 * Only present schedules once the currently verified owner has bound its
 * snapshot. If binding/refresh failed and completed, retain the existing
 * read-only overlay fallback for a still-current source. Never retain old rows.
 */
internal fun calendarDisplayReady(
    sourcesCurrent: Boolean,
    hasBoundSnapshot: Boolean,
    completed: Boolean,
): Boolean = sourcesCurrent && (hasBoundSnapshot || completed)

internal data class CalendarRowArtwork(val image: String?, val blur: Boolean)

/** In episode mode the anti-spoiler preference covers the selected artwork, including fallback. */
internal fun calendarRowArtwork(
    entry: CalendarEntry,
    blurUnwatched: Boolean,
    useEpisodeThumbnails: Boolean,
): CalendarRowArtwork {
    val thumbnail = entry.episode.thumbnail?.trim()?.takeIf { it.isNotEmpty() }
    val background = entry.background?.trim()?.takeIf { it.isNotEmpty() }
    val poster = entry.poster?.trim()?.takeIf { it.isNotEmpty() }
    val image = if (useEpisodeThumbnails) {
        thumbnail ?: background ?: poster
    } else {
        background ?: poster ?: thumbnail
    }
    val realStill = thumbnail != null &&
        image == thumbnail && thumbnail != background && thumbnail != poster
    // Poster mode keeps its original behavior, including a still-only fallback.
    // Month grid posters do not use this episode-row helper.
    val blur = blurUnwatched && image != null && (useEpisodeThumbnails || realStill)
    return CalendarRowArtwork(image, blur)
}

/** Only substitute series artwork, never a distinct episode still. */
internal fun calendarCustomPosterShape(entry: CalendarEntry, image: String?): String? {
    if (image == null) return null
    val background = entry.background?.trim()?.takeIf { it.isNotEmpty() }
    val poster = entry.poster?.trim()?.takeIf { it.isNotEmpty() }
    return when (image) {
        background -> "landscape"
        poster -> "poster"
        else -> null
    }
}
