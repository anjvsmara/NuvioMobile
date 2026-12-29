package com.nuvio.app.features.usenet

import java.util.Locale

/** [indexerOrder] is the indexer's priority, lowest first; indexers of equal priority tie. */
internal data class StreamRankingCandidate<T>(val value: T, val facts: StreamRankingFacts, val key: String,
    val reliability: Int = 1, val indexerOrder: Int = 0)
internal data class StreamRankingResult<T>(val candidate: StreamRankingCandidate<T>, val score: Int,
    val tier: String?, val matches: List<String>, val overflow: Boolean = false)

/** Compiled once per settings snapshot, never inside a comparison or on a video player's tick. */
internal class StreamRankingEngine(val profile: StreamRankingProfile) {
    private class Condition(val source: StreamRankingCondition) {
        private val regex = if (source.operator == StreamRankingOperator.MATCHES) UserPattern(source.value) else null
        private val values = source.value.split(',').map { it.trim().lowercase(Locale.ROOT) }.toSet()
        fun matches(facts: StreamRankingFacts, now: Long): Boolean {
            val numeric = when (source.field) {
                StreamRankingField.RESOLUTION -> facts.resolution.toDouble()
                StreamRankingField.SIZE_GB -> facts.sizeBytes?.toDouble()?.div(GIB)
                StreamRankingField.AGE_DAYS -> facts.publishedAt?.let { (now - it).coerceAtLeast(0).toDouble() / 86_400_000 }
                else -> null
            }
            if (source.field in NUMERIC_FIELDS) {
                if (numeric == null) return false
                val requested = source.value.toDouble()
                return when (source.operator) {
                    StreamRankingOperator.IS -> numeric == requested
                    StreamRankingOperator.IS_NOT -> numeric != requested
                    StreamRankingOperator.AT_LEAST -> numeric >= requested
                    StreamRankingOperator.AT_MOST -> numeric <= requested
                    else -> false
                }
            }
            val actual = when (source.field) {
                StreamRankingField.TITLE -> listOf(facts.title)
                StreamRankingField.GROUP -> listOf(facts.group).filter { it.isNotEmpty() }
                StreamRankingField.QUALITY -> listOf(facts.quality.name)
                StreamRankingField.CODEC -> listOf(facts.codec)
                StreamRankingField.VISUAL -> facts.visual
                StreamRankingField.AUDIO -> facts.audio
                StreamRankingField.LANGUAGE -> facts.languages
                StreamRankingField.INDEXER -> listOf(facts.indexer).filter { it.isNotEmpty() }
                StreamRankingField.MEDIA_TYPE -> listOf(facts.mediaType)
                else -> emptyList()
            }
            if (actual.isEmpty()) return false
            return when (source.operator) {
                StreamRankingOperator.IS -> actual.any { it.lowercase(Locale.ROOT) in values }
                StreamRankingOperator.IS_NOT -> actual.none { it.lowercase(Locale.ROOT) in values }
                StreamRankingOperator.CONTAINS -> actual.any { it.contains(source.value, ignoreCase = true) }
                StreamRankingOperator.MATCHES -> actual.any { regex!!.containsMatchIn(it) }
                else -> false
            }
        }
    }
    private class Rule(val source: StreamRankingRule) {
        private val conditions = source.conditions.map(::Condition)
        fun matches(facts: StreamRankingFacts, now: Long) = if (source.matchAny) conditions.any { it.matches(facts, now) }
            else conditions.all { it.matches(facts, now) }
    }
    init { profile.validate() }
    private val rules = profile.rules.filter { it.enabled }.map(::Rule)
    private val scoring = rules.filter { it.source.action == StreamRankingAction.BOOST }
    private val filtering = rules.filter { it.source.action != StreamRankingAction.BOOST }

    /** [preference] orders candidates of equal reliability before the profile's own sort. */
    fun <T> rank(candidates: List<StreamRankingCandidate<T>>, now: Long = System.currentTimeMillis(),
        preference: Comparator<T>? = null): List<StreamRankingResult<T>> {
        val priority = Comparator<StreamRankingCandidate<T>> { a, b ->
            val reliability = a.reliability.compareTo(b.reliability)
            if (reliability != 0) reliability else preference?.compare(a.value, b.value) ?: 0
        }
        var accepted = candidates
        for (rule in filtering) {
            val filtered = accepted.filter {
                rule.matches(it.facts, now) == (rule.source.action == StreamRankingAction.REQUIRE)
            }
            if (rule.source.minimumRemaining == 0 || filtered.count { it.reliability < 2 } >= rule.source.minimumRemaining) accepted = filtered
        }
        data class Ranked<T>(val result: StreamRankingResult<T>, val keys: Map<StreamRankingKey, Double?>)
        val ranked = accepted.map { candidate ->
            val facts = candidate.facts
            val matching = scoring.filter { it.matches(facts, now) }
            val score = matching.sumOf { it.source.score }
            val tier = profile.tierOf(facts)
            val language = profile.preferredLanguages.indexOfFirst { it in facts.languages }
            val preferredSize = if (facts.mediaType == "series") profile.preferredEpisodeSizeGb else profile.preferredMovieSizeGb
            val keys = mapOf(
                StreamRankingKey.TIER to (if (tier < 0) 0 else profile.tiers.size - tier).toDouble(),
                StreamRankingKey.SCORE to score.toDouble(),
                StreamRankingKey.LANGUAGE to (if (language < 0) 0 else profile.preferredLanguages.size - language).toDouble(),
                StreamRankingKey.SIZE_PREFERENCE to (if (preferredSize > 0 && facts.sizeBytes != null && facts.sizeBytes > preferredSize * GIB) 0.0 else 1.0),
                StreamRankingKey.RESOLUTION to facts.resolution.takeIf { it > 0 }?.toDouble(),
                StreamRankingKey.QUALITY to QUALITY_VALUES[facts.quality]?.toDouble(),
                StreamRankingKey.SIZE to facts.sizeBytes?.let { sizeAsShown(it).toDouble() },
                StreamRankingKey.AGE to facts.publishedAt?.toDouble(),
                StreamRankingKey.INDEXER to -candidate.indexerOrder.toDouble()
            )
            Ranked(StreamRankingResult(candidate, score, profile.tiers.getOrNull(tier)?.name, matching.map { it.source.name }), keys)
        }.sortedWith { left, right ->
            var compared = priority.compare(left.result.candidate, right.result.candidate)
            for (sort in profile.sort) {
                if (compared != 0) break
                val a = left.keys[sort.key]
                val b = right.keys[sort.key]
                // Missing metadata stays last in both directions, without pretending unknown means zero.
                compared = when { a == null && b == null -> 0; a == null -> 1; b == null -> -1
                    else -> a.compareTo(b) * if (sort.descending) -1 else 1 }
            }
            if (compared == 0) compared = left.result.candidate.facts.title.compareTo(right.result.candidate.facts.title, ignoreCase = true)
            if (compared == 0) {
                val sizeSort = profile.sort.firstOrNull { it.key == StreamRankingKey.SIZE }
                val a = left.result.candidate.facts.sizeBytes
                val b = right.result.candidate.facts.sizeBytes
                if (sizeSort != null && a != null && b != null) {
                    compared = if (sizeSort.descending) b.compareTo(a) else a.compareTo(b)
                }
            }
            if (compared == 0) compared = left.result.candidate.key.compareTo(right.result.candidate.key)
            compared
        }.map { it.result }
        if (profile.topPerBucket == 0) return ranked
        val counts = mutableMapOf<Triple<Int, Int, StreamReleaseQuality>, Int>()
        val leaders = mutableListOf<StreamRankingResult<T>>()
        val overflow = mutableListOf<StreamRankingResult<T>>()
        ranked.forEach {
            val key = Triple(it.candidate.reliability, it.candidate.facts.resolution, it.candidate.facts.quality)
            val count = counts.getOrDefault(key, 0)
            counts[key] = count + 1
            if (count < profile.topPerBucket) leaders += it else overflow += it.copy(overflow = true)
        }
        // Reliability is authoritative even when adding variety; known dead releases cannot jump the queue.
        return (leaders + overflow).sortedWith { a, b -> priority.compare(a.candidate, b.candidate) }
    }

    companion object {
        const val GIB = 1073741824.0

        /**
         * A size in hundredths of a GB, as results show it. Indexers report the same release a few
         * bytes apart, so sizes that look equal are ordered by the next key rather than by those bytes.
         */
        fun sizeAsShown(bytes: Long): Long = Math.round(bytes / (GIB / 100))
        private val NUMERIC_FIELDS = setOf(StreamRankingField.SIZE_GB, StreamRankingField.AGE_DAYS, StreamRankingField.RESOLUTION)
        private val QUALITY_VALUES = mapOf(StreamReleaseQuality.REMUX to 7, StreamReleaseQuality.BLURAY to 6,
            StreamReleaseQuality.WEB_DL to 5, StreamReleaseQuality.WEBRIP to 4, StreamReleaseQuality.HDTV to 3,
            StreamReleaseQuality.DVD to 2, StreamReleaseQuality.CAM to 1)
    }
}

/** A small process cache; editing a profile replaces its compiled matchers instead of growing it forever. */
internal object StreamRankingEngines {
    private val engines = object : LinkedHashMap<StreamRankingProfile, StreamRankingEngine>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StreamRankingProfile, StreamRankingEngine>?) = size > 8
    }
    @Synchronized fun get(profile: StreamRankingProfile): StreamRankingEngine = engines.getOrPut(profile) { StreamRankingEngine(profile) }
}
