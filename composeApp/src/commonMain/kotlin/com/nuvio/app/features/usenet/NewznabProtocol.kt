package com.nuvio.app.features.usenet

internal data class UsenetSearchRequest(
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val title: String? = null,
    /** Set when it differs from [title]: releases of foreign titles are often posted under it. */
    val originalTitle: String? = null,
    /** A movie's other names, its alternative titles and translations; null when unknown. */
    val otherTitles: List<String>? = null,
    val year: Int? = null,
    /** A series' searched season's first air year, and the year it last aired: release names give these too. */
    val seasonYear: Int? = null,
    val lastYear: Int? = null,
    /** A series' origin countries (US, GB), which some release names give, as in The.Office.US. */
    val countries: Set<String> = emptySet(),
    /** Other series of its name; null when unknown. */
    val namesakes: List<UsenetNamesake>? = null,
    /** A series' vote count, which a namesake's is weighed against. */
    val votes: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val series: Boolean = false,
    val originalLanguage: String? = null,
    /** The searched episode's air day and name; looked up only when a namesake has that episode too. */
    val episodeFacts: UsenetEpisodeFacts? = null,
)

/**
 * Another series of a series' name: its first air year, origin countries and vote count, and its
 * episode of the searched number when it has one.
 */
internal data class UsenetNamesake(val year: Int?, val countries: Set<String> = emptySet(), val votes: Int = 0,
    val episode: UsenetEpisodeFacts? = null)

/** An episode's air day, as the millisecond it starts at (UTC), and its name; each null when unknown. */
internal data class UsenetEpisodeFacts(val aired: Long? = null, val name: String? = null)

/** The indexer reported its request or download quota as spent (Newznab 429/500/501). */
internal class NewznabQuotaException : IllegalStateException("Indexer rate limit reached")

/** The indexer accepted the request but not its search parameters (Newznab 200-203). */
internal class NewznabUnsupportedSearchException : IllegalStateException("Indexer does not support this search")

/** The indexer rejected the API key or account (Newznab 100-102). */
internal class NewznabAuthException : IllegalStateException("Indexer authentication failed")
