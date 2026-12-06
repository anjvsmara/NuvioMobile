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

/** A series poster or banner is not an episode still. Preserve artwork mode. */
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
    val blur = blurUnwatched && thumbnail != null &&
        image == thumbnail && thumbnail != background && thumbnail != poster
    return CalendarRowArtwork(image, blur)
}
