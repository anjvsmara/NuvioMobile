package com.nuvio.app.features.anilist

import com.nuvio.app.features.calendar.CalendarSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

internal data class AniListAiringScope(
    val selection: CalendarSelection,
    val authorization: AniListAuthScope,
    val viewerId: Long,
)

internal data class CachedAniListSchedule(
    val episodes: Map<Int, AniListAiringStamp>,
    val expiresAt: Long,
)

internal data class AniListAiringSchedulesState(
    val scope: AniListAiringScope? = null,
    val schedules: Map<Long, CachedAniListSchedule> = emptyMap(),
    val retryAt: Long = 0L,
)

/** Process-local presentation cache. A batch replaces prior schedules only after all its pages pass validation. */
internal class AniListAiringSchedules(
    private val fetch: suspend (AniListAuthScope, List<Long>, () -> Boolean) -> Map<Long, Map<Int, AniListAiringStamp>>,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val loading = Mutex()
    private val mutableState = MutableStateFlow(AniListAiringSchedulesState())
    val state = mutableState.asStateFlow()

    suspend fun refresh(
        scope: AniListAiringScope,
        mediaIds: List<Long>,
        isCurrent: () -> Boolean,
    ): Long = loading.withLock {
        if (!isCurrent()) throw CancellationException("AniList schedule scope changed")
        var current = mutableState.value.takeIf { it.scope == scope } ?: AniListAiringSchedulesState(scope)
        current = current.copy(schedules = current.schedules.filterValues { it.expiresAt > now() })
        mutableState.value = current
        if (current.retryAt > now()) return@withLock current.retryAt

        val missing = mediaIds.distinct().filterNot(current.schedules::containsKey)
        for (batch in missing.chunked(AniListApiClient.AIRING_SCHEDULE_BATCH_SIZE)) {
            if (!isCurrent()) throw CancellationException("AniList schedule scope changed")
            try {
                val complete = fetch(scope.authorization, batch, isCurrent)
                if (!isCurrent()) throw CancellationException("AniList schedule scope changed")
                if (complete.keys != batch.toSet()) throw AniListApiException(200, message = "Incomplete schedule batch")
                val expiresAt = now() + SCHEDULE_TTL_MS
                current = current.copy(
                    schedules = current.schedules + complete.mapValues { CachedAniListSchedule(it.value, expiresAt) },
                    retryAt = 0L,
                )
                mutableState.value = current
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!isCurrent()) throw CancellationException("AniList schedule scope changed")
                val retryAt = maxOf(now() + RETRY_DELAY_MS, (error as? AniListApiException)?.retryAtEpochMs ?: 0L)
                mutableState.value = current.copy(retryAt = retryAt)
                return@withLock retryAt
            }
        }
        mediaIds.mapNotNull { current.schedules[it]?.expiresAt }.minOrNull() ?: now() + SCHEDULE_TTL_MS
    }

    private companion object {
        const val SCHEDULE_TTL_MS = 6L * 60 * 60 * 1_000
        const val RETRY_DELAY_MS = 10L * 60 * 1_000
    }
}
