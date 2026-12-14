package com.nuvio.app.features.details

import androidx.compose.ui.unit.Density
import com.nuvio.app.features.details.components.*
import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeNavigationTest {
    @Test fun listFocusLeavesThirtySixDpBelowToolbar() {
        assertEquals(-192, episodeListFocusOffsetPx(100, Density(1f)))
        assertEquals(-284, episodeListFocusOffsetPx(100, Density(2f)))
    }

    private val episodes = listOf(
        MetaVideo(id = "a", title = "First", season = 1, episode = 1, rating = 5.0, released = "2026-01-01"),
        MetaVideo(id = "b", title = "Second", season = 1, episode = 2, overview = "A mystery", rating = 9.0, released = "2026-01-02"),
        MetaVideo(id = "c", title = "Future", season = 1, episode = 3, released = "2027-01-01"),
    )
    @Test fun sortingDoesNotChangeEpisodeIdentity() {
        fun sort(mode: EpisodeNavigationSort) = sortNavigationEpisodes(episodes, mode, emptyMap(), { it.id == "a" }, "2026-12-04").map { it.id }
        assertEquals(listOf("a", "b", "c"), sort(EpisodeNavigationSort.FIRST))
        assertEquals(listOf("c", "b", "a"), sort(EpisodeNavigationSort.LAST))
        assertEquals(listOf("b", "a", "c"), sort(EpisodeNavigationSort.RATING))
        assertEquals(listOf("b", "a", "c"), sort(EpisodeNavigationSort.AIRED))
        assertEquals(listOf("b", "c", "a"), sort(EpisodeNavigationSort.UNWATCHED))
    }
    @Test fun pageUsesActualEpisodeIndex() {
        val long = (1..1410).map { MetaVideo(id = it.toString(), title = "", episode = it) }
        assertEquals(47, episodeNavigationPage(long, 1181))
        assertEquals(0, episodeNavigationPage(long, 9999))
        assertEquals(25, EPISODE_NAV_PAGE_SIZE)
    }
}
