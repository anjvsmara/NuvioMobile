package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem

/**
 * The active, eligible Library already owns the title shown to the user.
 * Prefer that exact type/id title only for presentation. A blank or missing
 * title falls back to the raw schedule name. Never persist this overlay.
 */
internal fun calendarSeriesWithLibraryTitles(
    series: List<CalendarSeries>,
    library: List<LibraryItem>,
): List<CalendarSeries> {
    val titles = library.filter { it.name.isNotBlank() }.associateBy { it.type to it.id }
    return series.map { row ->
        val title = titles[row.contentType to row.contentId]?.name
        if (title == null || title == row.name) row else row.copy(name = title)
    }
}
