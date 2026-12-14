package com.nuvio.app.features.watched

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeEpisodicMutationPolicyTest {
    @Test
    fun preservesCumulativeAniListWhileEnablingOriginalAnimeForOtherProviders() {
        for (type in listOf("series", "show", "tv", "tvshow")) {
            assertTrue(episodicWatchedMutationAllowed(type, true))
            assertTrue(episodicWatchedMutationAllowed(type, false))
        }
        assertTrue(episodicWatchedMutationAllowed(" Anime ", false))
        assertFalse(episodicWatchedMutationAllowed("anime", true))
        assertFalse(episodicWatchedMutationAllowed("movie", true))
        assertFalse(episodicWatchedMutationAllowed("movie", false))
    }

    @Test
    fun animeDeleteFallbackRequiresUniqueAliasAndKeepsLegacyPrecedence() {
        assertEquals("a", selectWatchedDeleteAlias("series", listOf("a" to "anime")))
        assertEquals("s", selectWatchedDeleteAlias("anime", listOf("s" to "series")))
        assertNull(selectWatchedDeleteAlias("anime", listOf("s" to "series", "t" to "tv")))
        assertNull(selectWatchedDeleteAlias("series", listOf("a" to "anime", "b" to "anime")))
        assertEquals("s", selectWatchedDeleteAlias("series", listOf("a" to "anime", "s" to "show")))
        assertEquals("a", selectWatchedDeleteAlias("anime", listOf("s" to "series", "a" to "anime")))
        assertNull(selectWatchedDeleteAlias("anime", listOf("m" to "movie")))
    }
}
