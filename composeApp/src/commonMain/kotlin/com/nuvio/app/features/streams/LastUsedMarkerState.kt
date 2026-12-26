package com.nuvio.app.features.streams

/** Pure local marker admission. Call only under the owner lifecycle lock. */
internal class LastUsedMarkerState(
    private val read: (String, String) -> String?,
    private val write: (String, String, String?) -> Boolean,
) {
    data class Lease internal constructor(val owner: String, val media: String, val serial: Long)
    private var serial = 0L
    private var active: Lease? = null
    private var confirmed = false

    fun begin(owner: String, media: String): Lease {
        val lease = Lease(owner, media, ++serial)
        active = lease
        confirmed = false
        return lease
    }

    /** An external handoff of this exact viewing must not revoke the internal player's lease. */
    fun borrow(owner: String, media: String, serial: Long): Lease? =
        active?.takeIf { it.owner == owner && it.media == media && it.serial == serial }

    /** An unsuccessful selection does not call this and leaves the stored source alone. */
    fun confirm(lease: Lease, fingerprint: String?): Boolean {
        if (active != lease || confirmed) return false
        val previous = read(lease.owner, lease.media)
        if (previous != fingerprint && !write(lease.owner, lease.media, fingerprint)) return false
        confirmed = true
        return previous != fingerprint
    }

    /** Completion terminates the lease, including on a storage failure. */
    fun complete(lease: Lease): Boolean {
        if (active != lease) return false
        active = null
        confirmed = false
        return read(lease.owner, lease.media) != null && write(lease.owner, lease.media, null)
    }

    fun invalidate() {
        active = null
        confirmed = false
    }

    fun forget(owner: String) {
        if (active?.owner == owner) invalidate()
    }
}
