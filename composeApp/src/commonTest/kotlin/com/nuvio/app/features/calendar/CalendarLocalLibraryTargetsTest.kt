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

    @Test
    fun localLibraryKeepsDistinctIdsWithTheSameDisplayName() {
        val first = LibraryItem("tt123", "series", "Same title", savedAtEpochMs = now)
        val second = LibraryItem("tmdb:456", "series", "Same title", savedAtEpochMs = now - 1)
        val duplicate = first.copy(savedAtEpochMs = now - 2)
        val targets = calendarLocalLibraryTargets(listOf(second, duplicate, first), now)
        assertEquals(listOf("tt123", "tmdb:456"), targets.map { it.contentId })
    }

    @Test
    fun localLibraryKeepsActiveSeasonInMixedAniListFranchise() {
        val mixed = LibraryItem(
            id = "kitsu:1", type = "series", name = "Mixed",
            trackingProviderId = "anilist",
            listKeys = setOf("anilist:status:paused", "anilist:status:current"),
            savedAtEpochMs = now,
        )
        val inactive = mixed.copy(
            id = "kitsu:2",
            listKeys = setOf("anilist:status:paused", "anilist:status:dropped"),
        )
        assertEquals(listOf("kitsu:1"), calendarLocalLibraryTargets(listOf(inactive, mixed), now).map { it.contentId })
    }
}
