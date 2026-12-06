package com.nuvio.app.features.anilist

import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.simkl.SimklAnimeIdPreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class AniListScheduleDisplayTest {
    private val airing = Instant.parse("2026-12-05T16:30:00Z").epochSeconds
    private val original = "2026-12-06"
    private fun entry(id: Long = 42L, next: Int = 10, timestamp: Long = airing, status: String = AniListMediaStatus.RELEASING) =
        AniListEntry(id = id, mediaId = id, status = AniListListStatus.CURRENT, progress = 9,
            media = AniListMedia(id = id, episodes = 12, status = status, format = "TV",
                nextAiringEpisode = AniListAiringEpisode(next, timestamp)))
    private fun snapshot(entries: List<AniListEntry> = listOf(entry()), mappings: Map<Long, AniListMapping> = mapOf(42L to AniListMapping(42, kitsu = 123))) =
        AniListSyncSnapshot(1L, entries = entries, mappings = mappings)
    private fun projection(snapshot: AniListSyncSnapshot = snapshot()) = AniListProjection(snapshot, SimklAnimeIdPreference.KITSU)

    @Test fun onlyExactEpisodeUsesAiringTimestampAndOriginalIsUntouched() {
        val video = MetaVideo("kitsu:123:10", "Episode 10", released = original, available = false, season = 1, episode = 10)
        val display = displayAiringDate(projection(), "kitsu:123", video.id, video.season, video.episode, video.released)
        assertEquals("2026-12-05T16:30:00Z", display)
        assertEquals("2026-12-05", parseEpisodeReleaseLocalDate(display) { "2026-12-05" })
        assertEquals("2026-12-06", parseEpisodeReleaseLocalDate(display) { "2026-12-06" })
        assertEquals(original, video.released)
        assertEquals(false, video.available)
    }

    @Test fun rejectsWrongCourWrongNumberAndAmbiguousIdentity() {
        val p = projection()
        assertEquals(original, displayAiringDate(p, "kitsu:124", "kitsu:124:10", 1, 10, original))
        assertEquals(original, displayAiringDate(p, "kitsu:123", "kitsu:123:9", 1, 10, original))
        assertEquals(original, displayAiringDate(p, "kitsu:123", "kitsu:123:10", 2, 10, original))
        assertEquals(original, displayAiringDate(p, "kitsu:123", "kitsu:123:11", 1, 11, original))
        assertEquals(original, displayAiringDate(p, "kitsu:123", "kitsu:123:10:99", 1, 10, original))
        val ambiguous = projection(snapshot(listOf(entry(), entry(id = 43)), mapOf(42L to AniListMapping(42, kitsu = 123), 43L to AniListMapping(43, kitsu = 123))))
        assertNull(exactDisplayEpisode(ambiguous, "kitsu:123", "kitsu:123:10", 1, 10))
    }

    @Test fun imdbRequiresExplicitCoordinatesNotOffsetGuess() {
        val map = AniListMapping(42, imdb = "tt123", tvdbSeason = 2, episodeOffset = 1, seasonResolved = true)
        assertNull(exactDisplayEpisode(projection(snapshot(mappings = mapOf(42L to map))), "tt123", "tt123:2:11", 2, 11))
        val exact = map.copy(episodes = listOf(AniListEpisodeCoordinate(10, 2, 11)))
        assertEquals(AniListDisplayEpisode(42, 10), exactDisplayEpisode(projection(snapshot(mappings = mapOf(42L to exact))), "tt123", "tt123:2:11", 2, 11))
    }

    @Test fun preservesPastTimestampAfterNextEpisodeAdvances() {
        val previous = snapshot()
        val entries = listOf(entry(next = 11, timestamp = airing + 604800))
        val history = retainAiringHistory(previous, entries, (airing + 10) * 1000)
        assertEquals(listOf(AniListAiringStamp(42, 10, airing)), history)
        val updated = projection(previous.copy(entries = entries, airingHistory = history))
        assertEquals("2026-12-05T16:30:00Z", displayAiringDate(updated, "kitsu:123", "kitsu:123:10", 1, 10, original))
        assertTrue(retainAiringHistory(previous, entries, (airing - 10) * 1000).isEmpty())
        assertTrue(retainAiringHistory(previous, listOf(entry(timestamp = airing + 3600)), (airing + 10) * 1000).isEmpty())
    }

    @Test fun magicalExplorerUsesEachExactAiringDateWithoutChangingProviderAvailability() {
        val mediaId = 169581L
        val metadata = entry(id = mediaId).let { it.copy(media = it.media?.copy(episodes = 13)) }
        val p = projection(snapshot(listOf(metadata), mapOf(mediaId to AniListMapping(mediaId, kitsu = 47985))))
        val dates = mapOf(
            1 to "2026-09-26T15:00:00Z",
            10 to "2026-11-28T15:00:00Z",
            11 to "2026-12-05T15:00:00Z",
            12 to "2026-12-12T15:00:00Z",
            13 to "2026-12-19T15:00:00Z",
        )
        val schedule = mapOf(mediaId to dates.mapValues { (number, date) ->
            AniListAiringStamp(mediaId, number, Instant.parse(date).epochSeconds)
        })
        dates.forEach { (number, date) ->
            val video = MetaVideo("kitsu:47985:$number", "Episode $number", released = original,
                available = false, season = 1, episode = number)
            assertEquals(date, displayAiringDate(p, "kitsu:47985", video.id, video.season, video.episode, video.released, schedule))
            assertEquals(original, video.released)
            assertEquals(false, video.available)
        }
        assertEquals(original, displayAiringDate(p, "kitsu:47985", "kitsu:47985:10", 1, 10, original,
            mapOf(mediaId to emptyMap())))
    }

    @Test fun thousandsOfUnmatchedEpisodeIdsFallBack() {
        val p = projection()
        for (id in 1..200) for (episode in 1..25) {
            val contentId = "kitsu:$id"
            val result = displayAiringDate(p, contentId, "$contentId:$episode", 1, episode, original)
            assertEquals(if (id == 123 && episode == 10) "2026-12-05T16:30:00Z" else original, result)
        }
    }
}
