package com.nuvio.app.features.details

import com.nuvio.app.navigation.DetailEpisodeFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NextUpFocusResolutionTest {
    private val first = MetaVideo(id = "first", title = "S1 E2", season = 1, episode = 2)
    private val second = MetaVideo(id = "second", title = "S2 E2", season = 2, episode = 2)
    private val episodes = mapOf(1 to listOf(first), 2 to listOf(second))

    @Test
    fun exactVideoIdWins() {
        assertEquals(2 to second, resolveDetailEpisodeFocus(episodes, DetailEpisodeFocus("second", 1, 2)))
    }

    @Test
    fun providerAliasUsesUniqueSeasonAndEpisode() {
        assertEquals(2 to second, resolveDetailEpisodeFocus(episodes, DetailEpisodeFocus("alias", 2, 2)))
    }

    @Test
    fun ambiguousOrMissingEpisodeDoesNotSelectAnything() {
        assertNull(resolveDetailEpisodeFocus(episodes, DetailEpisodeFocus("alias", null, 2)))
        assertNull(resolveDetailEpisodeFocus(episodes, DetailEpisodeFocus("alias", 3, 2)))
        assertNull(resolveDetailEpisodeFocus(episodes, DetailEpisodeFocus("", 1, null)))
        assertNull(resolveDetailEpisodeFocus(mapOf(1 to listOf(first, first.copy(title = "duplicate"))), DetailEpisodeFocus("first", 1, 2)))
    }
}
