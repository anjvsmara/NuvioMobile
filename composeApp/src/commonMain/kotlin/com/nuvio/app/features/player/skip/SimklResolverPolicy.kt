package com.nuvio.app.features.player.skip

internal data class SimklRedirectTarget(val type: String, val id: Long)

internal fun simklRedirectQuery(source: String, id: String, hint: String?): Map<String, String>? {
    val key = source.lowercase()
    val valid = when (key) {
        "imdb" -> Regex("tt[0-9]{1,19}").matches(id)
        "mal", "kitsu", "anilist" -> id.all { it in '0'..'9' } && (id.toLongOrNull() ?: 0L) > 0L
        else -> false
    }
    if (!valid) return null
    val type = when (hint?.lowercase()) {
        null -> if (key == "imdb") null else "anime"
        "movie", "film", "movies" -> "movie"
        "series", "tv", "show", "tvshow" -> "show"
        "anime" -> "anime"
        else -> return null
    }
    return buildMap {
        put("to", "simkl")
        put(key, id)
        if (type != null) put("type", type)
    }
}

internal fun parseSimklRedirect(location: String?, hint: String?): SimklRedirectTarget? {
    if (location == null || location.length > 2048) return null
    // Exact HTTPS host and canonical title route only; never use the URL for a request.
    val match = Regex("https://simkl\\.com/(movies|tv|anime)/([1-9][0-9]*)(?:/[A-Za-z0-9_%.-]+)?/?").matchEntire(location)
        ?: return null
    val type = match.groupValues[1]
    val compatible = when (hint) {
        null -> true
        "movie" -> type == "movies"
        "show" -> type == "tv" || type == "anime"
        "anime" -> type == "anime"
        else -> false
    }
    if (!compatible) return null
    val id = match.groupValues[2].toLongOrNull()?.takeIf { it > 0L } ?: return null
    return SimklRedirectTarget(type, id)
}

/** Resolver only. The caller serializes access; no sleeps or automatic retry. */
internal class SimklResolverAdmission(private val nowMs: () -> Long) {
    private var blocked = false
    private var holdUntil = 0L
    private var nextRedirect = 0L

    fun mayRequest(): Boolean = !blocked && nowMs() >= holdUntil
    fun redirectWaitMs(): Long = (nextRedirect - nowMs()).coerceAtLeast(0L)
    fun completeRedirect() { nextRedirect = deadline(550L) }

    fun recordFailure(status: Int?, retryAfter: String? = null) {
        when (status) {
            401, 403, 412 -> blocked = true
            429 -> {
                // Exempt resolver traffic normally has no quota signal. Respect refusal conservatively.
                val seconds = retryAfter?.trim()?.toLongOrNull()?.takeIf { it > 0L }
                val wait = seconds?.coerceAtMost(Long.MAX_VALUE / 1000L)?.times(1000L) ?: 60_000L
                holdUntil = maxOf(holdUntil, deadline(wait))
            }
            null, 500, 502, 503, 504 -> holdUntil = maxOf(holdUntil, deadline(60_000L))
        }
    }

    private fun deadline(wait: Long): Long {
        val now = nowMs().coerceAtLeast(0L)
        return now + wait.coerceIn(0L, Long.MAX_VALUE - now)
    }
}
