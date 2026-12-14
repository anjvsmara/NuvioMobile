package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TorrentDownloadLeaseGateTest {
    @Test
    fun restartAndRevokedScopeCannotReusePersistedAttempt() {
        val gate = TorrentDownloadLeaseGate<String>()
        var current = true
        assertFalse(gate.accepts("file", "first"))
        assertTrue(gate.admit("file", "first") { current })
        assertTrue(gate.accepts("file", "first"))
        current = false
        assertFalse(gate.accepts("file", "first"))
        current = true
        assertFalse(gate.accepts("file", "first"))
        assertFalse(TorrentDownloadLeaseGate<String>().accepts("file", "first"))
    }

    @Test
    fun staleCancellationCannotRevokeReplacement() {
        val gate = TorrentDownloadLeaseGate<String>()
        assertTrue(gate.admit("file", "first") { true })
        assertTrue(gate.admit("file", "second") { true })
        assertFalse(gate.accepts("file", "first"))
        assertFalse(gate.revoke("file", "first"))
        assertTrue(gate.accepts("file", "second"))
        assertFalse(gate.admit("other", "third") { false })
        assertFalse(gate.accepts("other", "third"))
        gate.revokeAll()
        assertFalse(gate.accepts("file", "second"))
    }
}
