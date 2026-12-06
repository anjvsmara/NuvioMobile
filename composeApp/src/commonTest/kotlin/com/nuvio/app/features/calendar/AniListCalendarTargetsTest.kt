package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AniListCalendarTargetsTest {
    private fun item(id: String, vararg statuses: String, provider: String = "anilist") =
        LibraryItem(id = id, type = "series", name = id, trackingProviderId = provider,
            listKeys = statuses.map { "anilist:status:$it" }.toSet(), savedAtEpochMs = 0L)

    @Test
    fun pausedAndDroppedOnlyAreExcluded() {
        val paused = item("kitsu:1", "paused")
        val dropped = item("kitsu:2", "dropped")
        val watching = item("kitsu:3", "current")
        val planning = item("kitsu:4", "planning")
        assertTrue(paused.isPausedOrDropped())
        assertTrue(dropped.isPausedOrDropped())
        assertEquals(listOf("kitsu:3", "kitsu:4"),
            calendarTargets(listOf(paused, planning, dropped, watching), emptyList(), 0L).map { it.contentId })
    }

    @Test
    fun mixedFranchiseStatusDoesNotHideAnActiveSeason() {
        val mixed = item("tt1", "paused", "current")
        assertFalse(mixed.isPausedOrDropped())
        assertEquals(listOf("tt1"), calendarTargets(listOf(mixed), emptyList(), 0L).map { it.contentId })
    }

    @Test
    fun repeatingAndWatchingHavePriorityOverPlanningAndCompleted() {
        val library = listOf(item("kitsu:1", "completed"), item("kitsu:2", "planning"),
            item("kitsu:3", "repeating"), item("kitsu:4", "current"))
        assertEquals(listOf("kitsu:3", "kitsu:4", "kitsu:2", "kitsu:1"),
            calendarTargets(library, emptyList(), 0L).map { it.contentId })
    }

    @Test
    fun unrelatedProviderDoesNotInterpretAniListKeys() {
        assertFalse(item("tt1", "paused", provider = "simkl").isPausedOrDropped())
    }
}
