package com.nuvio.app.features.anilist

import kotlin.time.TimeSource

internal fun aniListMonotonicClock(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}

/** Single-client admission; all accesses are serialized with the transport. */
internal class AniListRateBudget(private val monotonicNow: () -> Long) {
    private var spacingMs = 4_000L
    private var nextAt = 0L
    private var blockedUntil = 0L

    fun blockedForMs(): Long = (blockedUntil - monotonicNow()).coerceAtLeast(0L)
    fun waitMs(): Long = (maxOf(nextAt, blockedUntil) - monotonicNow()).coerceAtLeast(0L)

    fun complete() {
        nextAt = deadline(spacingMs)
    }

    fun observe(
        status: Int,
        limit: String?,
        remaining: String?,
        retryAfter: String?,
        reset: String?,
        epochNow: Long,
    ) {
        val cap = limit?.trim()?.toLongOrNull()?.takeIf { it in 1L..100_000L }
        if (cap != null) {
            // Aim for at most half the advertised capacity; never exceed the old 2.1s pace.
            spacingMs = ((120_000L + cap - 1L) / cap).coerceAtLeast(2_100L)
        } else {
            spacingMs = maxOf(spacingMs, 4_000L)
        }
        val left = remaining?.trim()?.toLongOrNull()?.takeIf { it >= 0L && (cap == null || it <= cap) }
        if (status != 429 && (left == null || left > 1L)) return
        val retryMs = retryAfter?.trim()?.toLongOrNull()
            ?.takeIf { it > 0L && it <= Long.MAX_VALUE / 1_000L }?.times(1_000L) ?: 0L
        val resetMs = reset?.trim()?.toLongOrNull()
            ?.takeIf { it > 0L && it <= Long.MAX_VALUE / 1_000L }?.times(1_000L)
            ?.let { (it - epochNow.coerceAtLeast(0L)).coerceAtLeast(0L) } ?: 0L
        val hold = maxOf(retryMs, resetMs).takeIf { it > 0L } ?: 60_000L
        blockedUntil = maxOf(blockedUntil, deadline(hold))
    }

    fun retryAtEpochMs(epochNow: Long): Long {
        val now = epochNow.coerceAtLeast(0L)
        return now + blockedForMs().coerceAtMost(Long.MAX_VALUE - now)
    }

    private fun deadline(wait: Long): Long {
        val now = monotonicNow().coerceAtLeast(0L)
        return now + wait.coerceIn(0L, Long.MAX_VALUE - now)
    }
}
