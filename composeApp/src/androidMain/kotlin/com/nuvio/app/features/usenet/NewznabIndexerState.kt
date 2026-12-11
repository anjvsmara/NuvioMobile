package com.nuvio.app.features.usenet

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Capabilities and limit cooldowns per indexer, kept across restarts so neither
 * costs API hits again. Keyed by a hash of the endpoint and key: no secret is
 * stored, and an edited indexer starts fresh.
 */
internal class NewznabIndexerStates(private val storage: NewznabStateStorage, private val now: () -> Long) {
    private val json = Json { ignoreUnknownKeys = true }
    private var loaded: MutableMap<String, NewznabIndexerState>? = null
    private var loadedGeneration = 0

    /** Loaded on first use, and again after an account reset cleared the storage. */
    private val states: MutableMap<String, NewznabIndexerState>
        get() {
            loaded?.takeIf { loadedGeneration == storage.generation }?.let { return it }
            loadedGeneration = storage.generation
            return runCatching { json.decodeFromString<Map<String, NewznabIndexerState>>(storage.load() ?: "{}") }
                .getOrDefault(emptyMap()).toMutableMap().also { loaded = it }
        }
    private val changes = MutableStateFlow(0)
    /** Increments on every change, so settings can show statuses that searches update. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    @Synchronized
    fun get(indexer: UsenetIndexer): NewznabIndexerState? = states[key(indexer)]

    @Synchronized
    fun update(indexer: UsenetIndexer, change: (NewznabIndexerState) -> NewznabIndexerState) {
        val key = key(indexer)
        states[key] = change(states[key] ?: NewznabIndexerState()).copy(touchedAt = now())
        // Deleted or edited indexers stop being touched; forget them and bound the size.
        states.entries.removeAll { now() - it.value.touchedAt > RETENTION_MS }
        while (states.size > MAX_ENTRIES) states.remove(states.minBy { it.value.touchedAt }.key)
        storage.save(json.encodeToString(states.toMap()))
        changes.value += 1
    }

    private fun key(indexer: UsenetIndexer) = indexer.stateKey()

    private companion object {
        const val RETENTION_MS = 30L * 24 * 3600 * 1000
        const val MAX_ENTRIES = 100
    }
}
