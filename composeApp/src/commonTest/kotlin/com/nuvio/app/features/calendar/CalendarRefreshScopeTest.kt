package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarRefreshScopeTest {
    private val a = CalendarCacheOwner("a", 1, false, "https://server.example")
    private val b = a.copy(accountId = "b")

    @Test
    fun oldAccountCannotPublishAfterSwitchEvenWithSameProfileNumber() {
        val scope = CalendarRefreshScope()
        scope.select(a)
        val old = checkNotNull(scope.lease())
        assertTrue(scope.isCurrent(old, a))
        scope.select(b)
        assertFalse(scope.isCurrent(old, b))
        assertTrue(scope.isCurrent(checkNotNull(scope.lease()), b))
    }

    @Test
    fun switchAwayAndBackInvalidatesOldLease() {
        val scope = CalendarRefreshScope()
        scope.select(a)
        val old = checkNotNull(scope.lease())
        scope.select(a.copy(profileId = 2))
        scope.select(a)
        assertFalse(scope.isCurrent(old, a))
    }

    @Test
    fun signOutAndExplicitWipeInvalidateInFlightWork() {
        val scope = CalendarRefreshScope()
        scope.select(a)
        val old = checkNotNull(scope.lease())
        scope.invalidate()
        assertNull(scope.lease())
        scope.select(a)
        assertFalse(scope.isCurrent(old, a))
    }

    @Test
    fun activeOwnerIsCheckedEvenBeforeTransitionObserverRuns() {
        val scope = CalendarRefreshScope()
        scope.select(a)
        val old = checkNotNull(scope.lease())
        assertFalse(scope.isCurrent(old, null))
        assertFalse(scope.isCurrent(old, a.copy(backendUrl = "https://other.example")))
        scope.select(a)
        assertTrue(scope.isCurrent(old, a))
    }
}
