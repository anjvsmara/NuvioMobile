package com.nuvio.app.features.watched

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchedCompletedVideoIndexTest {
    @Test
    fun completedDuplicateWinsEvenWithDifferentScopeFieldsAndNewerIncompleteRow() {
        val incomplete = entry("tmdb:1:1:2").copy(
            lastUpdatedEpochMs = 20,
            progressKey = "new",
        )
        val complete = incomplete.copy(
            parentMetaId = "other-parent", parentMetaType = "movie",
            seasonNumber = null, episodeNumber = null, isCompleted = true,
            lastUpdatedEpochMs = 10, progressKey = "old",
        )
        for (rows in listOf(listOf(incomplete, complete), listOf(complete, incomplete))) {
            assertEquals(setOf(complete.videoId), indexCompletedVideoIds(rows))
            assertParity(rows, listOf(incomplete.videoId, incomplete.progressKey.orEmpty(), "missing"))
        }
        assertEquals(emptySet(), indexCompletedVideoIds(listOf(incomplete)))
    }

    @Test
    fun preservesRealCompletionRulesAndExactPlaybackIds() {
        val rows = listOf(
            entry("").copy(isCompleted = true),
            entry("tmdb:1:1:2").copy(progressPercent = 90f),
            entry(" tmdb:1:1:2").copy(progressPercent = 100f),
            entry("TMDB:1:1:2").copy(progressPercent = 89.9f),
            entry("tmdb:1:1:3").copy(lastPositionMs = 900_000),
            entry("short").copy(lastPositionMs = 1_000, durationMs = 1_000),
            entry("unknown").copy(lastPositionMs = Long.MAX_VALUE, durationMs = 0),
            entry("nan").copy(progressPercent = Float.NaN),
        )
        assertEquals(setOf("", "tmdb:1:1:2", " tmdb:1:1:2", "tmdb:1:1:3"), indexCompletedVideoIds(rows))
        val meta = MetaDetails(id = "tmdb:1", type = "series", name = "Fixture")
        val episode = MetaVideo(id = "provider-episode", title = "Fixture", season = 1, episode = 2)
        assertEquals("tmdb:1:1:2", meta.episodePlaybackId(episode))
        assertParity(rows, rows.map { it.videoId } + listOf(meta.episodePlaybackId(episode), episode.id, " "))
    }

    @Test
    fun parityForIndependentSnapshotsWithDuplicatesAndConflictingFields() {
        val random = Random(100038)
        val ids = listOf("", " ", "E", "e", " e ", "tmdb:1:1:2", "x:y:z", "missing")
        repeat(300) {
            val rows = List(random.nextInt(60)) {
                entry(ids[random.nextInt(ids.lastIndex)]).copy(
                    isCompleted = random.nextInt(9) == 0,
                    progressPercent = listOf(null, -1f, 89.9f, 90f, 102f, Float.NaN).random(random),
                    durationMs = listOf(-1L, 0L, 1_000L, 1_000_000L).random(random),
                    lastPositionMs = listOf(-1L, 1_000L, 899_999L, 900_000L, Long.MAX_VALUE).random(random),
                    parentMetaId = "fixture-${random.nextInt(3)}",
                    progressKey = "key-${random.nextInt(3)}",
                )
            }
            assertParity(rows, ids)
        }
        assertParity(emptyList(), ids)
    }

    private fun assertParity(rows: List<WatchProgressEntry>, ids: List<String>) {
        val index = indexCompletedVideoIds(rows)
        for (id in ids) {
            assertEquals(rows.any { it.videoId == id && it.isEffectivelyCompleted }, id in index, id)
        }
    }

    private fun entry(id: String) = WatchProgressEntry(
        contentType = "series", parentMetaId = "fixture", parentMetaType = "series",
        videoId = id, title = "Fixture", seasonNumber = 1, episodeNumber = 2,
        lastPositionMs = 0, durationMs = 1_000_000, lastUpdatedEpochMs = 1,
    )
}
