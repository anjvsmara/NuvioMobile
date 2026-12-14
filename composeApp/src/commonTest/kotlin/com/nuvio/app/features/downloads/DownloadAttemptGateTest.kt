package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadAttemptGateTest {
    @Test
    fun retryDoesNotAcceptEarlierCallbacks() {
        val gate = DownloadAttemptGate()
        val first = gate.begin("item")
        assertTrue(gate.accepts(first))
        val retry = gate.begin("item")
        assertFalse(gate.accepts(first))
        assertFalse(gate.finish(first))
        assertTrue(gate.accepts(retry))
        assertTrue(gate.finish(retry))
        assertFalse(gate.accepts(retry))
        assertFalse(gate.finish(retry))
    }

    @Test
    fun profileChangeAndCancellationRetireAttempts() {
        val gate = DownloadAttemptGate()
        val a = gate.begin("same-id")
        val other = gate.begin("other-id")
        gate.invalidateAll()
        assertFalse(gate.accepts(a))
        assertFalse(gate.accepts(other))
        val b = gate.begin("same-id")
        assertFalse(gate.finish(a))
        assertTrue(gate.accepts(b))
        gate.retire("same-id")
        assertFalse(gate.accepts(b))
        val nextA = gate.begin("same-id")
        assertFalse(gate.accepts(a))
        assertFalse(gate.accepts(b))
        assertTrue(gate.accepts(nextA))
    }

    @Test
    fun finishingOneTransferDoesNotRetireAnother() {
        val gate = DownloadAttemptGate()
        val first = gate.begin("first")
        val second = gate.begin("second")
        assertTrue(gate.finish(first))
        assertTrue(gate.accepts(second))
        gate.retire("missing")
        assertTrue(gate.accepts(second))
    }
}
