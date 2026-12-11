package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class UsenetSharedContractsTest {
    @Test fun requestDefaultsAndEpisodeFactsRemainStable() {
        val request = UsenetSearchRequest()
        assertFalse(request.series)
        assertNull(request.episodeFacts)
        assertEquals(emptySet(), request.countries)
        val facts = UsenetEpisodeFacts(123L, "Fixture")
        val namesake = UsenetNamesake(2024, episode = facts)
        assertEquals(facts, namesake.episode)
        assertEquals(0, namesake.votes)
        assertEquals(facts, request.copy(episodeFacts = facts).episodeFacts)
    }

    @Test fun rejectionClassificationKeepsRetryableAndAuthErrorsSeparate() {
        assertTrue(isSearchRejection(NewznabUnsupportedSearchException()))
        for (code in listOf(400, 404, 422, 499)) assertTrue(isSearchRejection(IndexerHttpException(code)))
        for (code in listOf(401, 403, 408, 429, 500, 503)) assertFalse(isSearchRejection(IndexerHttpException(code)))
        assertFalse(isSearchRejection(NewznabQuotaException()))
        assertFalse(isSearchRejection(NewznabAuthException()))
        assertFalse(isSearchRejection(IndexerCooldownException(123L)))
    }

    @Test fun labelDefaultsRemainStable() {
        val labels = UsenetLabels()
        assertEquals("%1\$s (whole season)", labels.sizeSeason)
        assertEquals("%1\$s (whole pack)", labels.sizePack)
        assertEquals("%1\$s whole pack (~%2\$s per episode)", labels.sizePackShare)
    }

    @Test fun statsLegacyJsonAndSplitSelectionRemainStable() {
        val json = Json { ignoreUnknownKeys = true }
        val stats = json.decodeFromString<StoredUsenetStats>("""{"indexers":{"fixture":{"since":1,"touchedAt":2,"total":{"movie":{"searches":3},"show":{"searches":4}}}}}""")
        val record = stats.indexers.getValue("fixture")
        assertEquals(3, record.total.select(StatsContent.MOVIES, IndexerCounts::plus)?.searches)
        assertEquals(7, record.total.select(StatsContent.ALL, IndexerCounts::plus)?.searches)
        assertTrue(record.days.isEmpty())
        assertTrue(stats.providers.isEmpty())
        assertEquals(stats, json.decodeFromString<StoredUsenetStats>(json.encodeToString(stats)))
    }

    @Test fun outcomeLegacyJsonAndDefaultsRemainStable() {
        val json = Json { ignoreUnknownKeys = true }
        val outcome = json.decodeFromString<UnplayableRelease>("""{"kind":"fixture","at":123,"providers":"fixture"}""")
        assertEquals(123L, outcome.at)
        assertNull(outcome.episode)
        assertNull(outcome.posted)
        assertEquals(outcome, json.decodeFromString<UnplayableRelease>(json.encodeToString(outcome)))
        assertEquals(ReleaseOutcome(false, false), ReleaseOutcome())
        assertFalse(SiblingOutcome(2, true).blank)
    }
}
