package com.nuvio.app.features.tmdb

/**
 * Reuse the detail request owned by the same enrichment coroutine. A missing
 * response keeps the previous trailer-specific fetch fallback; no global cache,
 * cross-request sharing, or cancellation handling is introduced here.
 */
internal suspend fun <T : Any> reuseTmdbTrailerDetails(
    shared: suspend () -> T?,
    fallback: suspend () -> T?,
): T? = shared() ?: fallback()
