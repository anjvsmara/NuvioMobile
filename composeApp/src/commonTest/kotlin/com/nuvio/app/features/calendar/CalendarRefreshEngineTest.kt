package com.nuvio.app.features.calendar

import kotlinx.coroutines.CancellationException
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
