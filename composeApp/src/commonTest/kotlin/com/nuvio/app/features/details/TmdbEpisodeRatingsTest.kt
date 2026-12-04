package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TmdbEpisodeRatingsTest {
    @Test fun exactEpisodeAndDateMatch() {
        assertEquals(mapOf((1 to 2) to 8.2), alignTmdbEpisodeRatings(
            listOf(AddonEpisodeAirDate(1, 2, "2026-12-04")),
            listOf(ExternalEpisodeRating(1, 2, "2026-12-04", 8.2)),
        ))
    }

    @Test fun differentlyNumberedEpisodeMatchesOnlyUniqueDate() {
        assertEquals(mapOf((1 to 12) to 8.2), alignTmdbEpisodeRatings(
            listOf(AddonEpisodeAirDate(1, 12, "2026-12-04")),
            listOf(ExternalEpisodeRating(2, 1, "2026-12-04", 8.2)),
        ))
    }

    @Test fun mismatchingDatesDoNotCopyScore() {
        assertTrue(alignTmdbEpisodeRatings(
            listOf(AddonEpisodeAirDate(1, 2, "2026-12-04")),
            listOf(ExternalEpisodeRating(1, 2, "2026-11-20", 9.1)),
        ).isEmpty())
    }

    @Test fun ambiguousDatesDoNotCopyScore() {
        assertTrue(alignTmdbEpisodeRatings(
            listOf(AddonEpisodeAirDate(1, 12, "2026-12-04")),
            listOf(ExternalEpisodeRating(2, 1, "2026-12-04", 8.1), ExternalEpisodeRating(2, 2, "2026-12-04", 8.2)),
        ).isEmpty())
    }
}
