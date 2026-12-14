package com.nuvio.app.features.downloads

/** Access only under the caller's lock. A persisted item is not a live permit. */
internal class TorrentDownloadLeaseGate<T> {
    private class Lease<T>(val identity: T, val isCurrent: () -> Boolean)
    private val leases = mutableMapOf<String, Lease<T>>()

    fun admit(key: String, identity: T, isCurrent: () -> Boolean): Boolean {
        if (key.isBlank() || !isCurrent()) return false
        leases[key] = Lease(identity, isCurrent)
        return true
    }

    fun accepts(key: String, identity: T): Boolean {
        val lease = leases[key] ?: return false
        if (lease.identity != identity) return false
        if (!lease.isCurrent()) {
            leases.remove(key)
            return false
        }
        return true
    }

    fun revoke(key: String, identity: T): Boolean {
        val lease = leases[key] ?: return false
        if (lease.identity != identity) return false
        leases.remove(key)
        return true
    }

    fun revokeAll() = leases.clear()
}
