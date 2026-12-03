package com.nuvio.app.features.anilist

import com.nuvio.app.features.simkl.SimklAnimeIdPreference
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.watchprogress.enrichWatchProgressEntry
import com.nuvio.app.features.watchprogress.titleWithAddonFallback
import com.nuvio.app.features.watchprogress.WatchProgressSourceLocal
import com.nuvio.app.features.watchprogress.ContinueWatchingSortMode
import com.nuvio.app.features.watchprogress.toUpNextContinueWatchingItem
import com.nuvio.app.features.home.splitUpcomingItems
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AniListUpcomingTest {
    private val airingAt = 1_800_000_000L
    private val now = (airingAt - 60) * 1_000L

    private fun projection(
        progress: Int = 9,
        next: Int = 10,
        total: Int = 12,
        status: String = AniListMediaStatus.RELEASING,
        format: String = "TV",
        date: Long? = airingAt,
    ): AniListProjection {
        val media = AniListMedia(
            id = 42,
            title = AniListTitle(userPreferred = "English title", english = "English title", romaji = "Romaji title"),
            status = status,
            format = format,
            episodes = total,
            nextAiringEpisode = AniListAiringEpisode(next, date),
        )
        return AniListProjection(
            AniListSyncSnapshot(
                viewerId = 1,
                entries = listOf(AniListEntry(id = 1, mediaId = 42, status = AniListListStatus.CURRENT,
                    progress = progress, media = media)),
                mappings = mapOf(42L to AniListMapping(anilist = 42, kitsu = 123)),
            ),
            SimklAnimeIdPreference.KITSU,
        )
    }

    @Test fun retainsLatestWatchedSeedAndSplitsFutureEpisode() {
        val p = projection()
        val seed = p.continueWatching.single()
        assertEquals(9, seed.episodeNumber)
        assertTrue(seed.isEffectivelyCompleted)
        val next = assertNotNull(p.scheduledNextVideo(seed, now))
        assertEquals("kitsu:123:10", next.id)
        assertEquals(10, next.episode)
        val item = seed.toUpNextContinueWatchingItem(next)
        val (main, upcoming) = splitUpcomingItems(listOf(item), ContinueWatchingSortMode.SPLIT_UPCOMING, now)
        assertTrue(main.isEmpty())
        assertEquals(listOf(item), upcoming)
    }

    @Test fun keepsAniListTitleWhileAddonArtworkStillWins() {
        val p = projection()
        val seed = p.continueWatching.single()
        val addon = MetaDetails(id = seed.parentMetaId, type = "series", name = "Romaji title",
            poster = "addon-poster", background = "addon-background", logo = "addon-logo")
        val enriched = enrichWatchProgressEntry(seed, addon)
        assertEquals(seed.copy(poster = "addon-poster", background = "addon-background", logo = "addon-logo"), enriched)
        val next = assertNotNull(p.scheduledNextVideo(seed, now))
        assertEquals("English title", enriched.toUpNextContinueWatchingItem(next).title)
        assertEquals("English title", seed.titleWithAddonFallback(addon.name))
        assertEquals("Romaji title", seed.copy(title = "").titleWithAddonFallback(addon.name))
        assertEquals("Romaji title", seed.copy(source = WatchProgressSourceLocal).titleWithAddonFallback(addon.name))
    }

    @Test fun localResumeUsesMatchedAniListTitleWithoutChangingPlayback() {
        val p = projection()
        val local = p.continueWatching.single().copy(
            source = ANILIST_SOURCE_LOCAL, title = "Romaji title",
            isCompleted = false, lastPositionMs = 100L, durationMs = 1000L, progressPercent = 10f,
            poster = "custom-poster", logo = "custom-logo", background = "custom-background",
        )
        val result = p.progressEntries(listOf(local)).first { it.source == ANILIST_SOURCE_LOCAL }
        assertEquals(local.copy(title = "English title"), result)
        val unmatched = local.copy(parentMetaId = "kitsu:999")
        assertEquals(unmatched, p.progressEntries(listOf(unmatched)).first { it.source == ANILIST_SOURCE_LOCAL })
    }

    @Test fun doesNotSkipAvailableUnwatchedEpisodes() {
        val p = projection(progress = 8)
        assertNull(p.scheduledNextVideo(p.continueWatching.single(), now))
    }

    @Test fun doesNotRetainFinishedSeriesOrUndatedNextEpisode() {
        assertTrue(projection(progress = 12, next = 13, status = AniListMediaStatus.FINISHED).continueWatching.isEmpty())
        assertTrue(projection(date = null).continueWatching.isEmpty())
    }

    @Test fun ignoresExpiredScheduleAndMovies() {
        val p = projection()
        assertNull(p.scheduledNextVideo(p.continueWatching.single(), airingAt * 1_000L))
        assertTrue(projection(format = "MOVIE").continueWatching.isEmpty())
    }

    @Test fun rejectsMismatchedTrackingIdentity() {
        val p = projection()
        val seed = p.continueWatching.single()
        assertNull(p.scheduledNextVideo(seed.copy(trackingProviderItemId = "anilist:999"), now))
        assertNull(p.scheduledNextVideo(seed.copy(episodeNumber = 8), now))
    }
}
