package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LastUsedMarkerStateTest {
    private val disk = mutableMapOf<Pair<String, String>, String>()
    private var writes = 0
    private var fail = false
    private fun state() = LastUsedMarkerState({ o, m -> disk[o to m] }, { o, m, v ->
        if (fail) false else {
            writes++
            if (v == null) disk.remove(o to m) else disk[o to m] = v
            true
        }
    })

    @Test fun failedSelectionLeavesMarkerAndStaleCallbacksCannotReplaceOrResurrect() {
        val s = state()
        val a = s.begin("A", "1")
        assertTrue(disk.isEmpty())
        assertTrue(s.confirm(a, "addon1"))
        assertFalse(s.confirm(a, "addon1"))
        assertEquals(1, writes)
        val failed = s.begin("A", "1")
        assertEquals("addon1", disk["A" to "1"])
        assertFalse(s.confirm(a, "stale"))
        val b = s.begin("A", "1")
        assertFalse(s.confirm(failed, "stale"))
        assertTrue(s.confirm(b, "plugin2"))
        assertFalse(s.complete(a))
        assertTrue(s.complete(b))
        assertFalse(s.confirm(b, "stale"))
        assertTrue(disk.isEmpty())
    }

    @Test fun exactMediaOwnerAndRestartRemainIsolated() {
        val s = state()
        assertTrue(s.confirm(s.begin("A", "1"), "addon1"))
        assertTrue(s.confirm(s.begin("A", "2"), "addon2"))
        val other = s.begin("B", "1")
        assertTrue(s.confirm(other, "plugin2"))
        s.forget("A")
        assertTrue(s.complete(other))
        assertEquals("addon1", disk["A" to "1"])
        val restart = state()
        assertFalse(restart.confirm(restart.begin("A", "1"), "addon1"))
        assertTrue(restart.confirm(restart.begin("A", "1"), null))
        assertNull(disk["A" to "1"])
        assertEquals("addon2", disk["A" to "2"])
    }

    @Test fun storageFailureCanRetryAndInvalidationRejectsLateCallbacks() {
        val s = state()
        val lease = s.begin("A", "1")
        fail = true
        assertFalse(s.confirm(lease, "source"))
        fail = false
        assertTrue(s.confirm(lease, "source"))
        s.invalidate()
        assertFalse(s.complete(lease))
        val deleted = s.begin("A", "1")
        s.forget("A")
        assertFalse(s.confirm(deleted, "stale"))
    }
}
