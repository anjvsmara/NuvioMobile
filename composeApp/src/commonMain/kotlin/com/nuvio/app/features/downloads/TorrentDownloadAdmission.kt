package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.P2pDownloadStreamStats
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object TorrentDownloadAdmission {
    private data class Identity(val ownerKey: String, val downloadId: String, val attemptKey: String, val source: DownloadTorrentSource)
    private val lock = SynchronizedObject()
    private val gate = TorrentDownloadLeaseGate<Identity>()
    private val _stats = MutableStateFlow<Map<String, P2pDownloadStreamStats>>(emptyMap())
    val stats = _stats.asStateFlow()

    private fun identity(item: DownloadItem): Identity? {
        val owner = item.torrentOwnerKey ?: return null
        val source = item.torrentSource ?: return null
        val attempt = item.torrentAttemptKey?.takeIf { it.length == 32 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } ?: return null
        if (!torrentDownloadOwnsFile(owner, owner, item.fileName)) return null
        return Identity(owner, item.id, attempt, source)
    }

    fun admit(item: DownloadItem, isCurrent: () -> Boolean): Boolean = synchronized(lock) {
        val identity = identity(item) ?: return@synchronized false
        if (!gate.admit(item.fileName, identity, isCurrent)) return@synchronized false
        _stats.value = _stats.value - item.fileName
        true
    }

    fun isAdmitted(item: DownloadItem): Boolean = synchronized(lock) {
        val identity = identity(item) ?: return@synchronized false
        gate.accepts(item.fileName, identity)
    }

    fun withAdmission(item: DownloadItem, action: () -> Unit): Boolean = synchronized(lock) {
        val identity = identity(item) ?: return@synchronized false
        if (!gate.accepts(item.fileName, identity)) return@synchronized false
        action()
        true
    }

    fun updateStats(item: DownloadItem, stats: P2pDownloadStreamStats) {
        withAdmission(item) { _stats.value = _stats.value + (item.fileName to stats) }
    }

    fun revoke(item: DownloadItem) = synchronized(lock) {
        val identity = identity(item) ?: return@synchronized
        if (gate.revoke(item.fileName, identity)) _stats.value = _stats.value - item.fileName
    }

    fun revokeAll() = synchronized(lock) {
        gate.revokeAll()
        _stats.value = emptyMap()
    }
}
