package com.nuvio.app.features.usenet

/** Requests to an indexer are paused until [until] because it reported a limit. */
internal class IndexerCooldownException(val until: Long) : IllegalStateException("Indexer limit reached")

/** The indexer answered with an HTTP error status and no Newznab error that says more. */
internal class IndexerHttpException(val code: Int) : IllegalStateException("Indexer HTTP $code")

/**
 * True when the indexer refused the search itself (Newznab 200-203, or an HTTP 4xx), which asking
 * again would not change. Not a timeout, an unreachable indexer, a server error or a cooldown, which
 * may pass; nor an authentication failure, 408 or 429.
 */
internal fun isSearchRejection(e: Exception): Boolean = e is NewznabUnsupportedSearchException ||
    (e is IndexerHttpException && e.code in 400..499 && e.code !in setOf(401, 403, 408, 429))
