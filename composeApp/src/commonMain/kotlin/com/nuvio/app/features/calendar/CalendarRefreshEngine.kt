package com.nuvio.app.features.calendar

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.PerformanceLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

internal const val CALENDAR_FETCH_CONCURRENCY = 3
internal const val CALENDAR_FETCH_BATCH_SIZE = 6

/**
 * Upstream refresh policy with a caller-owned, explicit lease. The caller must
 * build targets from verified source state and provide a readiness predicate.
 * This engine never receives presentation data and does not start work on its own.
 */
internal class CalendarRefreshEngine(
    private val cache: CalendarScopedCache,
    private val now: () -> Long = { EpisodeReleaseDatePlatform.nowEpochMs() },
    private val fetch: suspend (CalendarTarget) -> EpisodeScheduleResult = ::fetchEpisodeSchedule,
    private val pull: suspend (CalendarCacheOwner, String?, () -> Boolean) -> List<CalendarRemoteSeries> = CalendarSync::pull,
    private val push: suspend (CalendarCacheOwner, List<CalendarSeries>, () -> Boolean) -> Unit = CalendarSync::push,
    private val allowRemote: Boolean = true,
) {
    private val refreshMutex = Mutex()
    private val fetchPermits = Semaphore(CALENDAR_FETCH_CONCURRENCY)

    suspend fun refresh(
        lease: CalendarRefreshLease,
        targets: List<CalendarTarget>,
        only: Set<String>? = null,
        sourcesCurrent: () -> Boolean,
    ) = refreshMutex.withLock {
        fun valid(): Boolean = cache.isCurrent(lease) && sourcesCurrent()
        suspend fun guard() {
            currentCoroutineContext().ensureActive()
            if (!valid()) throw CancellationException("Calendar refresh scope changed")
        }
        fun publish(snapshot: CalendarSnapshot) {
            if (!cache.publish(lease, snapshot, sourcesCurrent)) {
                throw CancellationException("Calendar snapshot scope changed")
            }
        }
        guard()
        var snapshot = cache.snapshot(lease) ?: throw CancellationException("Calendar cache not bound")
        val tracked = targets.distinctBy { it.contentId }
        val selected = tracked.filter { only == null || it.contentId in only }
        if (only != null) {
            val byId = snapshot.series.associateBy { it.contentId }
            val at = now()
            if (selected.none { isCalendarDue(byId[it.contentId], snapshot.retries[it.contentId]?.retryAt, at) }) {
                return@withLock
            }
        }

        if (allowRemote && !lease.owner.isAnonymous) {
            val rows = try {
                pull(lease.owner, calendarPullSince(snapshot.cursor), ::valid)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Raw local fallback remains usable. Never sign out a newer
                // account because an old Calendar request failed.
                emptyList()
            }
            guard()
            snapshot = snapshot.withRemote(rows)
            publish(snapshot)
        }

        val byId = snapshot.series.associateBy { it.contentId }
        val startedAt = now()
        val due = selected.filter {
            isCalendarDue(byId[it.contentId], snapshot.retries[it.contentId]?.retryAt, startedAt)
        }
        if (InAppLogger.isEnabled) {
            PerformanceLog.event("Calendar", "RefreshEngine", "work", "targets=${selected.size} due=${due.size}")
        }
        // Local Calendar is screen-owned: leaving mid-batch cancels outstanding
        // requests. Checkpoint each finished result so reopening does not fetch
        // that same row again. Serialize writes and retain all lease/source guards.
        // The remote-enabled path retains its existing batch publication contract.
        val checkpointMutex = Mutex()
        for (batch in due.chunked(CALENDAR_FETCH_BATCH_SIZE)) {
            guard()
            val results = coroutineScope {
                batch.map { target ->
                    async {
                        fetchPermits.withPermit {
                            guard()
                            val result = target to fetch(target)
                            if (!allowRemote) {
                                checkpointMutex.withLock {
                                    guard()
                                    snapshot = snapshot.withResults(listOf(result), now())
                                    publish(snapshot)
                                }
                            }
                            result
                        }
                    }
                }.awaitAll()
            }
            guard()
            if (allowRemote) {
                snapshot = snapshot.withResults(results, now())
                publish(snapshot)
            }
        }

        if (allowRemote && !lease.owner.isAnonymous && snapshot.pending.isNotEmpty()) {
            guard()
            val rows = snapshot.series.filter { it.contentId in snapshot.pending }
            val pushed = try {
                push(lease.owner, rows, ::valid)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            guard()
            if (pushed) {
                snapshot = snapshot.copy(pending = emptySet())
                publish(snapshot)
            }
        }
        guard()
        publish(snapshot.pruned(tracked.mapTo(HashSet()) { it.contentId }, now()))
    }
}
