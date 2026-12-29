package com.nuvio.app.features.usenet

import com.nuvio.app.features.usenet.UsenetCriterion.*

internal fun UsenetCriterion.tags(release: UsenetRelease): Set<String> = when (this) {
        AUDIO_LANGUAGE -> release.audioTags
        SUBTITLE_LANGUAGE -> release.subtitleTags
        INDEXER -> setOf(release.indexerId)
        RESOLUTION -> setOf(if (release.resolution > 0) "${release.resolution}p" else "Unknown")
        else -> release.filterTags[this].orEmpty().ifEmpty { setOf("Unknown") }
    }

/** The filters and the sort priority of [config], applied to a search's releases. */
internal class UsenetResultOrder(config: UsenetSourceConfiguration, seasonEpisodes: Map<Int, Int>?) {
    private val rules: Map<UsenetCriterion, UsenetFilterRules> =
        UsenetCriterion.entries.filter { it.categorical }.associateWith(config::rules)
    private val include = rules.filterValues { it.included.isNotEmpty() }
    private val restrictions: Map<UsenetCriterion, UsenetFilterRules> = rules.filterValues { it.filters }

    /** Kept whatever the other filters say. */
    fun includes(release: UsenetRelease) = include.any { (key, rules) ->
        rules.includes(key.tags(release), key.language, release.originalLanguage)
    }

    fun allows(release: UsenetRelease) = restrictions.all { (key, rules) ->
        rules.allows(key.tags(release), key.language, release.originalLanguage)
    }

    /** The sort priority's order; null when it has no criterion. */
    val comparator: Comparator<UsenetRelease>? = config.effectivePriority.mapNotNull { key ->
        when (key) {
            UsenetCriterion.SIZE -> numeric(config.smallestFirst) { it.episodeSize(seasonEpisodes) }
            UsenetCriterion.AGE -> numeric(config.oldestFirst) { it.publishedAt }
            UsenetCriterion.INDEXER_PRIORITY -> {
                val order = config.indexers.associate { it.id to it.priority }
                compareBy { release: UsenetRelease -> order[release.indexerId] ?: Int.MAX_VALUE }
            }
            else -> rules.getValue(key).takeIf { it.preferred.isNotEmpty() }?.let { selected ->
                compareBy { release: UsenetRelease -> selected.rank(key.tags(release), key.language, release.originalLanguage) }
            }
        }
    }.reduceOrNull { first, next -> first.then(next) }

    /** Unknown values (zero) last either way. */
    private fun numeric(ascending: Boolean, value: (UsenetRelease) -> Long): Comparator<UsenetRelease> =
        compareBy { release ->
            val n = value(release)
            when {
                n <= 0 -> Long.MAX_VALUE
                ascending -> n
                else -> -n
            }
        }
}
