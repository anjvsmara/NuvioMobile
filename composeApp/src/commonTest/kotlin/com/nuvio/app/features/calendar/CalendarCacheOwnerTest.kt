package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class CalendarCacheOwnerTest {
    @Test
    fun sameProfileNumberInDifferentAccountsDoesNotShareStorage() {
        assertNotEquals(CalendarCacheOwner("a", 1, false, "https://server.example").storageKey, CalendarCacheOwner("b", 1, false, "https://server.example").storageKey)
    }

    @Test
    fun accountProfilesAndAnonymousModeAreIndependent() {
        val owner = CalendarCacheOwner("a", 1, false, "https://server.example")
        assertNotEquals(owner.storageKey, owner.copy(profileId = 2).storageKey)
        assertNotEquals(owner.storageKey, owner.copy(isAnonymous = true).storageKey)
        assertEquals(owner.storageKey, CalendarCacheOwner("a", 1, false, "https://server.example").storageKey)
    }

    @Test
    fun invalidOrUnauthenticatedIdentityDoesNotGetPersistentStorage() {
        assertNull(calendarCacheOwner(null, 1, false, "https://server.example"))
        assertNull(calendarCacheOwner("", 1, true, "https://server.example"))
        assertNull(calendarCacheOwner(" ", 1, false, "https://server.example"))
        assertNull(calendarCacheOwner("a", 0, false, "https://server.example"))
    }

    @Test
    fun noFallbackToProfileOnlyPayloadOrOldExtraFormat() {
        val key = CalendarCacheOwner("a", 1, false, "https://server.example").storageKey
        assertNotEquals("calendar_payload_1", key)
        assertNotEquals("calendar_v1_a_1", key)
    }

    @Test
    fun differentBackendsDoNotSharePayload() {
        val owner = CalendarCacheOwner("a", 1, false, "https://server.example")
        assertNotEquals(owner.storageKey, owner.copy(backendUrl = "https://other.example").storageKey)
        assertNull(calendarCacheOwner("a", 1, false, ""))
    }

    @Test
    fun legacyViewPreferenceIsRetainedButExplicitNewValueWins() {
        assertEquals(CalendarViewMode.AGENDA, resolveCalendarViewMode(null, "AGENDA"))
        assertEquals(CalendarViewMode.AGENDA, resolveCalendarViewMode("invalid", "AGENDA"))
        assertEquals(CalendarViewMode.MONTH, resolveCalendarViewMode("MONTH", "AGENDA"))
        assertEquals(CalendarViewMode.MONTH, resolveCalendarViewMode(null, null))
    }
}
