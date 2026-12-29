package com.nuvio.app.features.usenet

import kotlinx.serialization.Serializable

/** Where [NewznabIndexerStates] persists; the app uses private platform preferences. */
internal interface NewznabStateStorage {
    fun load(): String?
    fun save(value: String)
    /** Changes when the stored state is cleared from outside, so a loaded copy is dropped. */
    val generation: Int get() = 0
}

@kotlinx.serialization.Serializable
internal data class NewznabCapabilities(
    val movieParams: Set<String> = setOf("imdbid"),
    val tvParams: Set<String> = setOf("imdbid", "season", "ep"),
    val searchAvailable: Boolean = true,
    val limit: Int = 100,
    /** What the indexer says about itself; null in capabilities saved before it was read. */
    val server: UsenetIndexerMetadata? = null,
)

@Serializable
internal data class NewznabIndexerState(
    val caps: NewznabCapabilities? = null,
    val capsFetchedAt: Long = 0,
    val blockedUntil: Long = 0,
    val touchedAt: Long = 0,
    val problem: UsenetIndexerProblem? = null,
    val apiHitsLeft: Int? = null,
    val grabsLeft: Int? = null,
    /** When the indexer last reported what is left. */
    val leftAt: Long = 0
)
