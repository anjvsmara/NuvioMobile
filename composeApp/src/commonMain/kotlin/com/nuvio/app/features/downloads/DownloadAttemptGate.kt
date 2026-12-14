package com.nuvio.app.features.downloads

/** Access under the repository lock. An ID alone does not identify a transfer attempt. */
internal class DownloadAttemptGate {
    class Attempt internal constructor(val downloadId: String)

    private val current = mutableMapOf<String, Attempt>()

    fun begin(downloadId: String): Attempt =
        Attempt(downloadId).also { current[downloadId] = it }

    fun accepts(attempt: Attempt): Boolean = current[attempt.downloadId] === attempt

    fun finish(attempt: Attempt): Boolean {
        if (!accepts(attempt)) return false
        current.remove(attempt.downloadId)
        return true
    }

    fun retire(downloadId: String) {
        current.remove(downloadId)
    }

    fun invalidateAll() {
        current.clear()
    }
}
