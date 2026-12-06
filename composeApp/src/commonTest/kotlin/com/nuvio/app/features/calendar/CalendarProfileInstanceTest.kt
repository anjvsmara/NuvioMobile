package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CalendarProfileInstanceTest {
    private val owner = CalendarCacheOwner("a", 1, false, "https://server.example", "row-a")

    @Test
    fun reusedProfileIndexHasDifferentStorageAndLeaseIdentity() {
        val replacement = owner.copy(profileInstanceId = "row-b")
        assertNotEquals(owner.storageKey, replacement.storageKey)
        val gate = CalendarSelectionGate()
        gate.complete(gate.invalidate(), owner.accountId, owner.profileId, owner.backendUrl, owner.profileInstanceId)
        val selected = checkNotNull(gate.selected.value)
        assertTrue(gate.accepts(selected, owner))
        assertFalse(gate.accepts(selected, replacement))
    }

    @Test
    fun unidentifiedServerProfileDoesNotUsePersistentCache() {
        assertTrue(owner.canPersist)
        assertFalse(owner.copy(profileInstanceId = "").canPersist)
        assertTrue(owner.copy(profileInstanceId = "", isAnonymous = true).canPersist)
    }
}
