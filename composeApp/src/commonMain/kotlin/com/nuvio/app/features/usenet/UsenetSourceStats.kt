package com.nuvio.app.features.usenet

import kotlinx.serialization.Serializable

/** Where [UsenetSourceStats] persists; the app uses private platform preferences. */
internal interface UsenetStatsStorage {
    fun load(): String?
    fun save(value: String)
    /** Removes the saved counts at once; the chosen period and content stay. */
    fun clear()
    fun loadPreference(name: String): String?
    fun savePreference(name: String, value: String)
    /** Changes when the stored counts are cleared from outside, so a loaded copy is dropped. */
    val generation: Int get() = 0
}

/** Counts split by what they were for; only the parts with events exist. */
@Serializable
internal data class Split<T>(val movie: T? = null, val show: T? = null, val other: T? = null) {
    fun update(kind: ContentKind?, empty: T, change: (T) -> T): Split<T> = when (kind) {
        ContentKind.MOVIE -> copy(movie = change(movie ?: empty))
        ContentKind.SHOW -> copy(show = change(show ?: empty))
        null -> copy(other = change(other ?: empty))
    }

    fun select(content: StatsContent, plus: (T, T) -> T): T? = when (content) {
        StatsContent.ALL -> listOfNotNull(movie, show, other).reduceOrNull(plus)
        StatsContent.MOVIES -> movie
        StatsContent.SHOWS -> show
    }
}

/** One source's counts: per local day for the last [UsenetSourceStats.DAYS] days, and since it was first counted. */
@Serializable
internal data class SourceRecord<T>(
    val since: Long,
    val touchedAt: Long,
    val total: Split<T> = Split(),
    /** By local epoch day. */
    val days: Map<Long, Split<T>> = emptyMap(),
)

@Serializable
internal data class StoredUsenetStats(
    val indexers: Map<String, SourceRecord<IndexerCounts>> = emptyMap(),
    val providers: Map<String, SourceRecord<ProviderCounts>> = emptyMap(),
)
