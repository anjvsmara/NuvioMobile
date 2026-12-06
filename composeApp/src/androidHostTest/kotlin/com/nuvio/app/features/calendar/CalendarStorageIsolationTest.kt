package com.nuvio.app.features.calendar

import android.app.Application
import android.content.Context
import com.nuvio.app.core.storage.PlatformLocalAccountDataCleaner
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CalendarStorageIsolationTest {
    private val a = CalendarCacheOwner("test-account", 1, false, "https://server.example", "first-profile")

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_calendar", Context.MODE_PRIVATE).edit().clear().commit()
        CalendarStorage.initialize(context)
        PlatformLocalAccountDataCleaner.initialize(context)
    }

    @AfterTest
    fun clear() {
        RuntimeEnvironment.getApplication().getSharedPreferences("nuvio_calendar", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun persistentCacheRejectsReusedProfileAndOtherOwner() {
        var current = a
        val cache = CalendarScopedCache.persistent { current }
        val lease = assertNotNull(cache.bind(a))
        assertTrue(cache.publish(lease, CalendarSnapshot(cursor = 42L)) { true })
        val b = a.copy(profileInstanceId = "new-profile")
        current = b
        val newLease = assertNotNull(cache.bind(b))
        assertEquals(CalendarSnapshot(), cache.snapshot(newLease))
        assertFalse(cache.publish(lease, CalendarSnapshot(cursor = 99L)) { true })
        current = a
        assertEquals(42L, cache.snapshot(assertNotNull(cache.bind(a)))?.cursor)
        current = a.copy(accountId = "another-account")
        assertEquals(CalendarSnapshot(), cache.snapshot(assertNotNull(cache.bind(current))))
    }

    @Test
    fun wipeClearsAllCalendarPayloadsAndInvalidatedLeaseCannotRecreateThem() {
        val cache = CalendarScopedCache.persistent { a }
        val lease = assertNotNull(cache.bind(a))
        assertTrue(cache.publish(lease, CalendarSnapshot(cursor = 42L)) { true })
        CalendarStorage.savePayload(a.copy(profileId = 2), "other-profile")
        cache.invalidate()
        PlatformLocalAccountDataCleaner.wipe()
        assertNull(CalendarStorage.loadPayload(a))
        assertNull(CalendarStorage.loadPayload(a.copy(profileId = 2)))
        assertFalse(cache.publish(lease, CalendarSnapshot(cursor = 99L)) { true })
    }

    @Test
    fun deletingGuestCacheDoesNotRemoveAnotherProfile() {
        val guest = a.copy(isAnonymous = true, profileInstanceId = "")
        val other = guest.copy(profileId = 2)
        val cache = CalendarScopedCache.persistent { guest }
        val old = assertNotNull(cache.bind(guest))
        assertTrue(cache.publish(old, CalendarSnapshot(cursor = 4L)) { true })
        CalendarStorage.savePayload(other, "other")
        cache.removeOwner(guest) { CalendarStorage.removePayload(guest) }
        assertNull(CalendarStorage.loadPayload(guest))
        assertEquals("other", CalendarStorage.loadPayload(other))
        assertFalse(cache.publish(old, CalendarSnapshot(cursor = 8L)) { true })
        assertEquals(CalendarSnapshot(), cache.snapshot(assertNotNull(cache.bind(guest))))
    }

    @Test
    fun unknownServerProfileIdentityCannotPersistOrReadDisk() {
        val unknown = a.copy(profileInstanceId = "")
        CalendarStorage.savePayload(unknown, "{\"cursor\":42}")
        val cache = CalendarScopedCache.persistent { unknown }
        val lease = assertNotNull(cache.bind(unknown))
        assertEquals(CalendarSnapshot(), cache.snapshot(lease))
        assertTrue(cache.publish(lease, CalendarSnapshot(cursor = 99L)) { true })
        assertEquals("{\"cursor\":42}", CalendarStorage.loadPayload(unknown))
    }
}
