package com.nuvio.app.features.calendar

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarRefreshEngineTest {
    private val account = CalendarCacheOwner("account", 1, false, "https://server.example")
    private val target = CalendarTarget("tt1", "series", "Show", null, null, null)
    private val timestamp = 1_796_515_200_000L
    private fun schedule() = EpisodeScheduleResult.Found(
        EpisodeSchedule("Show", null, null, null,
            listOf(CalendarEpisode("tt1:1:1", 1, 1, released = "2026-12-06T00:00:00Z"))),
    )

    private class Fixture(var active: CalendarCacheOwner?) {
        val disk = mutableMapOf<CalendarCacheOwner, CalendarSnapshot>()
        val cache = CalendarScopedCache({ active }, { disk[it] ?: CalendarSnapshot() }, { owner, snapshot ->
            disk[owner] = snapshot
        })
    }

    @Test
    fun switchingOwnerHidesOldSnapshotAndRejectsOldLease() {
        val f = Fixture(account)
        val a = assertNotNull(f.cache.bind(account))
        assertTrue(f.cache.publish(a, CalendarSnapshot(cursor = 5L)) { true })
        val b = account.copy(accountId = "other")
        f.active = b
        assertNull(f.cache.snapshot(a))
        val next = assertNotNull(f.cache.bind(b))
        assertEquals(CalendarSnapshot(), f.cache.snapshot(next))
        assertFalse(f.cache.publish(a, CalendarSnapshot(cursor = 6L)) { true })
        assertEquals(5L, f.disk[account]?.cursor)
    }

    @Test
    fun invalidationPreventsAnOldRequestAfterReturningToSameOwner() {
        val f = Fixture(account)
        val a = assertNotNull(f.cache.bind(account))
        f.cache.invalidate()
        assertNull(f.cache.state.value)
        val next = assertNotNull(f.cache.bind(account))
        assertFalse(f.cache.publish(a, CalendarSnapshot(cursor = 7L)) { true })
        assertTrue(f.cache.publish(next, CalendarSnapshot(cursor = 8L)) { true })
    }

    @Test
    fun renewingLeaseForSameOwnerRejectsOldSourceResult() {
        val f = Fixture(account)
        val first = assertNotNull(f.cache.bind(account))
        assertTrue(f.cache.publish(first, CalendarSnapshot(cursor = 5L)) { true })
        assertNull(f.cache.bind(account, renewLease = true) { false })
        assertTrue(f.cache.isCurrent(first))
        val next = assertNotNull(f.cache.bind(account, renewLease = true))
        assertFalse(f.cache.isCurrent(first))
        assertFalse(f.cache.publish(first, CalendarSnapshot(cursor = 9L)) { true })
        assertEquals(5L, f.cache.snapshot(next)?.cursor)
    }

    @Test
    fun guestRefreshUsesRawScheduleWithoutRemoteCalls() = runTest {
        val guest = account.copy(isAnonymous = true)
        val f = Fixture(guest)
        val lease = assertNotNull(f.cache.bind(guest))
        var pullCalls = 0
        var pushCalls = 0
        val engine = CalendarRefreshEngine(f.cache, { timestamp }, { schedule() },
            { _, _, _ -> pullCalls++; emptyList() }, { _, _, _ -> pushCalls++ })
        engine.refresh(lease, listOf(target)) { true }
        assertEquals(0, pullCalls)
        assertEquals(0, pushCalls)
        val series = assertNotNull(f.disk[guest]).series.single()
        assertEquals("2026-12-06T00:00:00Z", series.episodes.single().released)
    }

    @Test
    fun profileSwitchDuringFetchDiscardsResultBeforePersistence() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        var pushCalls = 0
        val engine = CalendarRefreshEngine(f.cache, { timestamp }, {
            f.active = account.copy(profileId = 2)
            f.cache.invalidate()
            schedule()
        }, { _, _, _ -> emptyList() }, { _, _, _ -> pushCalls++ })
        val failed = try {
            engine.refresh(lease, listOf(target)) { true }
            false
        } catch (_: CancellationException) { true }
        assertTrue(failed)
        assertEquals(0, pushCalls)
        assertTrue(f.disk.isEmpty())
        assertNull(f.cache.state.value)
    }

    @Test
    fun authenticatedLocalOnlyRuntimeNeverCallsRemoteAndRetainsPendingRows() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        var pullCalls = 0
        var pushCalls = 0
        val engine = CalendarRefreshEngine(f.cache, { timestamp }, { schedule() },
            { _, _, _ -> pullCalls++; emptyList() }, { _, _, _ -> pushCalls++ }, allowRemote = false)
        engine.refresh(lease, listOf(target)) { true }
        assertEquals(0, pullCalls)
        assertEquals(0, pushCalls)
        assertEquals(setOf(target.contentId), f.disk[account]?.pending)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun interruptedLocalBatchKeepsCompletedRowsAndDoesNotRefetchOnReopen() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        val second = target.copy(contentId = "tt2")
        var stall = true
        val calls = mutableListOf<String>()
        val engine = CalendarRefreshEngine(
            f.cache, { timestamp },
            fetch = { item ->
                calls += item.contentId
                if (item == second && stall) awaitCancellation()
                schedule()
            },
            allowRemote = false,
        )
        val job = launch { engine.refresh(lease, listOf(target, second)) { true } }
        runCurrent()
        assertEquals(listOf(target.contentId), f.disk[account]?.series?.map { it.contentId })
        job.cancelAndJoin()

        stall = false
        val next = assertNotNull(f.cache.bind(account, renewLease = true))
        engine.refresh(next, listOf(target, second)) { true }
        assertEquals(1, calls.count { it == target.contentId })
        assertEquals(2, calls.count { it == second.contentId })
        assertEquals(setOf(target.contentId, second.contentId), f.disk[account]?.series?.map { it.contentId }?.toSet())
    }

    @Test
    fun premiereSubsetRefreshKeepsOtherCalendarRowsAndDoesNotCallRemote() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        val other = target.copy(contentId = "tt2")
        var pullCalls = 0
        var pushCalls = 0
        val calls = mutableListOf<String>()
        val engine = CalendarRefreshEngine(
            f.cache, { timestamp },
            fetch = { item -> calls += item.contentId; schedule() },
            pull = { _, _, _ -> pullCalls++; emptyList() },
            push = { _, _, _ -> pushCalls++ },
            allowRemote = false,
        )
        engine.refresh(lease, listOf(other)) { true }
        calls.clear()
        engine.refresh(lease, listOf(other, target), only = setOf(target.contentId)) { true }
        assertEquals(listOf(target.contentId), calls)
        assertEquals(setOf(target.contentId, other.contentId), f.disk[account]?.series?.map { it.contentId }?.toSet())
        assertEquals(0, pullCalls)
        assertEquals(0, pushCalls)
        calls.clear()
        engine.refresh(lease, listOf(other, target), only = setOf(target.contentId)) { true }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun pendingRawRowsSurviveRemoteFailure() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        val engine = CalendarRefreshEngine(f.cache, { timestamp }, { schedule() },
            { _, _, _ -> emptyList() }, { _, _, _ -> error("network failed") })
        engine.refresh(lease, listOf(target)) { true }
        assertEquals(setOf(target.contentId), f.disk[account]?.pending)
    }

    @Test
    fun successfulPushReceivesRawRowsAndAcknowledgesThem() = runTest {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        var pushed = emptyList<CalendarSeries>()
        val engine = CalendarRefreshEngine(f.cache, { timestamp }, { schedule() },
            { _, _, _ -> emptyList() }, { owner, rows, current ->
                assertEquals(account, owner)
                assertTrue(current())
                pushed = rows
            })
        engine.refresh(lease, listOf(target)) { true }
        assertEquals("2026-12-06T00:00:00Z", pushed.single().episodes.single().released)
        assertTrue(assertNotNull(f.disk[account]).pending.isEmpty())
    }

    @Test
    fun readinessLossRejectsPublicationEvenWithSameOwner() {
        val f = Fixture(account)
        val lease = assertNotNull(f.cache.bind(account))
        assertFalse(f.cache.publish(lease, CalendarSnapshot(cursor = 9L)) { false })
        assertTrue(f.disk.isEmpty())
    }
}
