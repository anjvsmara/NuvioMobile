package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarLocalLibraryTargetsTest {
    private val now = 1_800_000_000_000L

    @Test
    fun localLibraryDoesNotSilentlyLoseEligibleSeriesAfter150() {
        val library = (1..200).map { LibraryItem("tt$it", "series", "Show $it", savedAtEpochMs = now - it) }
        val targets = calendarLocalLibraryTargets(library, now)
        assertEquals(200, targets.size)
        assertEquals("tt1", targets.first().contentId)
        assertEquals("tt200", targets.last().contentId)
    }

    @Test
    fun localLibraryRetainsUpstreamEligibilityAndDeduplication() {
        val library = listOf(
            LibraryItem("show", "series", "Show", savedAtEpochMs = now),
            LibraryItem("show", "series", "Show duplicate", savedAtEpochMs = now - 1),
            LibraryItem("movie", "movie", "Movie", savedAtEpochMs = now),
            LibraryItem("held", "series", "Held", listKeys = setOf("simkl:status:hold"), savedAtEpochMs = now),
            LibraryItem("srv1:abc:item", "series", "Server", savedAtEpochMs = now),
            LibraryItem("dynamic", "series", "Dynamic", listKeys = setOf("mdblist:dynamic:1"), savedAtEpochMs = now)
        )
        assertEquals(listOf("show"), calendarLocalLibraryTargets(library, now).map { it.contentId })
    }
}
