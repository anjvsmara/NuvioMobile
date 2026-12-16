package com.nuvio.app.features.details

internal data class EpisodeText(val title: String?, val overview: String?, val airDate: String? = null)

/** Dates are canonical ISO calendar dates from the existing parser; never infer another episode. */
internal fun matchingEpisodeText(provider: EpisodeText?, addonDate: String?): EpisodeText? =
    provider?.takeIf { addonDate != null && it.airDate == addonDate }

internal fun needsEpisodeTextRecovery(title: String, overview: String?, episode: Int, hasAired: Boolean?): Boolean =
    hasAired == true && episode > 0 && (title.isBlank() || title.trim().equals("Episode $episode", ignoreCase = true) || overview.isNullOrBlank())

internal fun mergeEpisodeText(title: String, overview: String?, episode: Int, provider: EpisodeText?): EpisodeText {
    val providerTitle = provider?.title?.trim()?.takeIf { it.isNotBlank() }
    val replaceTitle = title.isBlank() || title.trim().equals("Episode $episode", ignoreCase = true)
    return EpisodeText(
        if (replaceTitle) providerTitle ?: title else title,
        if (overview.isNullOrBlank()) provider?.overview?.trim()?.takeIf { it.isNotBlank() } ?: overview else overview,
    )
}

/** Use nonempty cached provider fields only when the candidate date has already been verified. */
internal fun episodeTextResolved(title: String, overview: String?, episode: Int, provider: EpisodeText?): Boolean {
    val merged = mergeEpisodeText(title, overview, episode, provider)
    return !needsEpisodeTextRecovery(merged.title.orEmpty(), merged.overview, episode, true)
}

internal fun preferEpisodeText(primary: EpisodeText?, fallback: EpisodeText?, episode: Int): EpisodeText? {
    if (primary == null) return fallback
    if (fallback == null || primary.airDate != fallback.airDate) return primary
    return mergeEpisodeText(primary.title.orEmpty(), primary.overview, episode, fallback).copy(airDate = primary.airDate)
}

/** Caller owns serialization, scope and invalidation. Success covers only episodes eligible at dispatch. */
internal class EpisodeTextRecoveryCache<K>(private val capacity: Int = 64) {
    private data class Entry(
        val texts: Map<Int, EpisodeText>? = null,
        val covered: Set<Int> = emptySet(),
        val holdUntilMs: Long = 0L,
    )
    private val entries = linkedMapOf<K, Entry>()
    init { require(capacity > 0) }

    fun cached(key: K, required: Set<Int> = emptySet()): Map<Int, EpisodeText>? =
        entries[key]?.takeIf { it.covered.containsAll(required) }?.texts

    fun canRequest(key: K, nowMs: Long, required: Set<Int> = emptySet()): Boolean {
        val entry = entries[key]
        if (entry != null) return cached(key, required) == null && nowMs >= entry.holdUntilMs
        return entries.size < capacity || entries.values.any { nowMs >= it.holdUntilMs }
    }

    fun success(key: K, texts: Map<Int, EpisodeText>, nowMs: Long = 0L, covered: Set<Int> = emptySet()) {
        val old = entries[key]
        if (old != null && nowMs < old.holdUntilMs) return
        val combined = old?.texts.orEmpty().toMutableMap()
        texts.filterKeys { it in covered || covered.isEmpty() }.forEach { (number, value) ->
            val previous = combined[number]?.takeIf { it.airDate == value.airDate }
            combined[number] = EpisodeText(value.title?.takeIf { it.isNotBlank() } ?: previous?.title,
                value.overview?.takeIf { it.isNotBlank() } ?: previous?.overview, value.airDate)
        }
        put(key, Entry(combined.toMap(), old?.covered.orEmpty() + covered), nowMs)
    }

    fun failure(key: K, nowMs: Long, retryAfterMs: Long = 60_000L, required: Set<Int> = emptySet()) {
        if (cached(key, required) != null) return
        val wait = retryAfterMs.coerceAtLeast(60_000L)
        val until = if (nowMs > Long.MAX_VALUE - wait) Long.MAX_VALUE else nowMs + wait
        val old = entries[key] ?: Entry()
        put(key, old.copy(holdUntilMs = maxOf(until, old.holdUntilMs)), nowMs)
    }
    fun clear() = entries.clear()
    private fun put(key: K, entry: Entry, nowMs: Long) {
        if (key !in entries && entries.size >= capacity) {
            val evict = entries.entries.firstOrNull { (_, value) -> nowMs >= value.holdUntilMs }?.key ?: return
            entries.remove(evict)
        }
        entries.remove(key)
        entries[key] = entry
    }
}
