package com.nuvio.app.features.usenet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NewznabIndexerStatesTest {
    private class ClearableStorage : NewznabStateStorage {
        var value: String? = null
        override var generation = 0
        override fun load() = value
        override fun save(value: String) { this.value = value }
        fun clear() { value = null; generation += 1 }
    }

    @Test fun `an account reset drops the state already loaded in memory`() {
        val storage = ClearableStorage()
        val states = NewznabIndexerStates(storage) { 1_000L }
        val old = UsenetIndexer(name = "Old", apiUrl = "https://old.test/api", apiKey = "old-key")
        states.update(old) { it.copy(blockedUntil = 5_000L, apiHitsLeft = 3) }
        assertEquals(5_000L, states.get(old)?.blockedUntil)

        storage.clear()
        assertNull(states.get(old))
        // The next write must not bring the previous account's indexers back.
        val new = UsenetIndexer(name = "New", apiUrl = "https://new.test/api", apiKey = "new-key")
        states.update(new) { it.copy(apiHitsLeft = 9) }
        assertFalse(storage.value!!.contains("5000"))
        assertNull(states.get(old))
        assertEquals(9, states.get(new)?.apiHitsLeft)
    }

    @Test fun `legacy persisted capabilities and cooldown survive model relocation`() {
        val storage = ClearableStorage()
        val indexer = UsenetIndexer(name = "Fixture", apiUrl = "https://indexer.test/api", apiKey = "fixture-key")
        val key = indexer.stateKey()
        storage.value = """{"$key":{"caps":{"movieParams":["imdbid","tmdbid"],"tvParams":["imdbid","season","ep"],"limit":50},"capsFetchedAt":100,"blockedUntil":5000,"touchedAt":900,"apiHitsLeft":3,"futureField":true}}"""
        val states = NewznabIndexerStates(storage) { 1_000L }
        val previous = requireNotNull(states.get(indexer))
        assertEquals(setOf("imdbid", "tmdbid"), previous.caps?.movieParams)
        assertEquals(50, previous.caps?.limit)
        assertEquals(true, previous.caps?.searchAvailable)
        assertEquals(5_000L, previous.blockedUntil)
        assertEquals(3, previous.apiHitsLeft)
        assertNull(previous.grabsLeft)
        states.update(indexer) { it.copy(grabsLeft = 7) }
        val reloaded = NewznabIndexerStates(storage) { 1_001L }
        assertEquals(previous.copy(touchedAt = 1_000L, grabsLeft = 7), reloaded.get(indexer))
        assertFalse(storage.value!!.contains("fixture-key"))
    }

    @Test fun `edited indexer key remains isolated across persisted state reload`() {
        val storage = ClearableStorage()
        val original = UsenetIndexer(name = "Fixture", apiUrl = "https://indexer.test/api", apiKey = "fixture-a")
        val edited = original.copy(apiKey = "fixture-b")
        val states = NewznabIndexerStates(storage) { 1_000L }
        states.update(original) { it.copy(blockedUntil = 8_000L) }
        assertNull(states.get(edited))
        states.update(edited) { it.copy(apiHitsLeft = 12) }
        val reloaded = NewznabIndexerStates(storage) { 1_001L }
        assertEquals(8_000L, reloaded.get(original)?.blockedUntil)
        assertEquals(0L, reloaded.get(edited)?.blockedUntil)
        assertEquals(12, reloaded.get(edited)?.apiHitsLeft)
        assertFalse(storage.value!!.contains("fixture-a"))
        assertFalse(storage.value!!.contains("fixture-b"))
    }
}
