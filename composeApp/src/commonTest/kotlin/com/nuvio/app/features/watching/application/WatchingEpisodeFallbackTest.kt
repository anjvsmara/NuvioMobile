package com.nuvio.app.features.watching.application

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watched.watchedItemKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchingEpisodeFallbackTest {
    @Test
    fun seasonUsesSimklSnapshotOnlyWhenEnabledAndKeepsExplicitWatchedKeys() {
        val parentId = "kitsu:123"
        val first = MetaVideo("kitsu:123:1", "Opening", season = 1, episode = 1)
        val second = MetaVideo("kitsu:456:2", "Finale", season = 1, episode = 2)
        val watched = watchedItemKeys("series", parentId, 1, 1).toSet()
        val calls = mutableListOf<Pair<String, Int>>()
        fun isWatched(episode: MetaVideo, allowSimkl: Boolean) = WatchingState.isEpisodeWatched(
            watched, "series", parentId, episode, allowSimkl,
        ) { videoId, number ->
            calls += videoId to number
            true
        }

        assertTrue(isWatched(first, false))
        assertFalse(listOf(first, second).all { isWatched(it, false) })
        assertTrue(calls.isEmpty())
        assertTrue(listOf(first, second).all { isWatched(it, true) })
        assertEquals(listOf(second.id to 2), calls)
    }
}
