package com.nuvio.app.core.network

/** OkHttp can attach a stale cache candidate even when a network response replaces it. */
internal fun httpCacheSource(hasCacheResponse: Boolean, networkStatus: Int?): String = when {
    hasCacheResponse && networkStatus == 304 -> "conditional"
    networkStatus != null -> "network_only"
    hasCacheResponse -> "cache_only"
    else -> "unknown"
}
