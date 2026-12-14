package com.nuvio.app.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileSettingsSelectionGateTest {
    @Test
    fun staleCompletionAndAbaAreRejected() {
        val gate = ProfileSettingsSelectionGate()
        assertNull(gate.current)
        val a = gate.begin()
        assertTrue(gate.complete(a, "account", 1, "profile-a"))
        val first = gate.current
        val b = gate.begin()
        assertNull(gate.current)
        assertFalse(gate.complete(a, "account", 1, "profile-a"))
        assertTrue(gate.complete(b, "account", 2, "profile-b"))
        val nextA = gate.begin()
        assertTrue(gate.complete(nextA, "account", 1, "profile-a"))
        assertNotEquals(first, gate.current)
        assertEquals(nextA, gate.current?.generation)
    }

    @Test
    fun invalidIdentityAndDuplicateCompletionAreRejected() {
        val gate = ProfileSettingsSelectionGate()
        assertFalse(gate.complete(0, "account", 1, "instance"))
        val ticket = gate.begin()
        assertFalse(gate.complete(ticket, "", 1, "instance"))
        assertFalse(gate.complete(ticket, "account", 0, "instance"))
        assertFalse(gate.complete(ticket, "account", 1, ""))
        assertTrue(gate.complete(ticket, "account", 1, "instance"))
        assertFalse(gate.complete(ticket, "other", 1, "other-instance"))
        assertEquals("account", gate.current?.ownerId)
    }
}
