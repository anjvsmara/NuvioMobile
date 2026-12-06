package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarSelectionGateTest {
    private val backend = "https://example.test"
    private val owner = CalendarCacheOwner("account-a", 1, false, backend)

    @Test
    fun readinessIsNotPublishedUntilSelectionFinishes() {
        val gate = CalendarSelectionGate()
        val ticket = gate.invalidate()
        assertNull(gate.selected.value)
        assertTrue(gate.complete(ticket, owner.accountId, owner.profileId, backend))
        assertTrue(gate.accepts(checkNotNull(gate.selected.value), owner))
    }

    @Test
    fun transitionAndWipeRejectOldCompletionEvenIfProfileNumberIsReused() {
        val gate = CalendarSelectionGate()
        val first = gate.invalidate()
        gate.complete(first, owner.accountId, 1, backend)
        val old = checkNotNull(gate.selected.value)
        val interrupted = gate.invalidate()
        assertFalse(gate.accepts(old, owner))
        val latest = gate.invalidate()
        assertFalse(gate.complete(interrupted, owner.accountId, 1, backend))
        assertTrue(gate.complete(latest, "account-b", 1, backend))
        assertFalse(gate.accepts(old, owner))
        assertFalse(gate.accepts(checkNotNull(gate.selected.value), owner))
    }

    @Test
    fun sameAccountProfileAndBackendAfterAbaStillHaveDifferentGeneration() {
        val gate = CalendarSelectionGate()
        gate.complete(gate.invalidate(), owner.accountId, 1, backend)
        val old = checkNotNull(gate.selected.value)
        gate.complete(gate.invalidate(), owner.accountId, 2, backend)
        gate.complete(gate.invalidate(), owner.accountId, 1, backend)
        assertFalse(gate.accepts(old, owner))
        assertTrue(gate.accepts(checkNotNull(gate.selected.value), owner))
    }

    @Test
    fun offlineProfileIdentityRejectsChangedAccountInstanceAndBackend() {
        val selection = CalendarSelection(1L, "account-a", 1, backend, "row-a")
        assertTrue(selection.matchesActiveProfile(1, 1, "row-a", "account-a", "$backend/"))
        assertTrue(selection.matchesActiveProfile(1, 1, "row-a", "", backend))
        assertFalse(selection.matchesActiveProfile(2, 1, "row-a", "account-a", backend))
        assertFalse(selection.matchesActiveProfile(1, 2, "row-a", "account-a", backend))
        assertFalse(selection.matchesActiveProfile(1, 1, "row-b", "account-a", backend))
        assertFalse(selection.matchesActiveProfile(1, 1, "row-a", "account-b", backend))
        assertFalse(selection.matchesActiveProfile(1, 1, "row-a", null, backend))
        assertFalse(selection.matchesActiveProfile(1, 1, "row-a", "account-a", "https://other.test"))
        assertFalse(selection.matchesActiveProfile(1, null, null, null, backend))
    }

    @Test
    fun rejectsBackendMismatchAndCredentialBearingOrigin() {
        val gate = CalendarSelectionGate()
        val ticket = gate.invalidate()
        assertFalse(gate.complete(ticket, owner.accountId, 1, "https://user:secret@example.test"))
        assertNull(gate.selected.value)
        assertFalse(gate.complete(ticket, owner.accountId, 1, "https://example.test?key=secret"))
        assertTrue(gate.complete(ticket, owner.accountId, 1, "$backend/"))
        val selected = checkNotNull(gate.selected.value)
        assertEquals(backend, selected.backendUrl)
        assertFalse(gate.accepts(selected, owner.copy(backendUrl = "https://other.test")))
        assertNull(calendarCacheOwner("a", 1, false, "///"))
    }
}
