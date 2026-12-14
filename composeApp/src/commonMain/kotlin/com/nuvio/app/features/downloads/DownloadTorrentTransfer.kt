package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.P2pDownloadStream
import com.nuvio.app.features.p2p.P2pDownloadStreamStats
import com.nuvio.app.features.p2p.P2pStreamRequest
import com.nuvio.app.features.p2p.P2pStreamingEngine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val torrentTransferMutex = Mutex()

internal suspend fun <T> transferFromTorrentStream(
    source: DownloadTorrentSource,
    isAdmitted: () -> Boolean,
    onStats: (P2pDownloadStreamStats) -> Unit,
    transfer: suspend (P2pDownloadStream) -> T,
): T = coroutineScope {
    val admissionWatcher = launch {
        while (true) {
            check(isAdmitted()) { "Torrent download admission expired" }
            delay(250L)
        }
    }
    try {
        torrentTransferMutex.withLock {
            check(isAdmitted()) { "Torrent download admission expired" }
            val request = P2pStreamRequest(source.infoHash, source.fileIdx, source.filename, source.trackers)
            val stream = P2pStreamingEngine.openDownloadStream(request)
            try {
                check(isAdmitted()) { "Torrent download admission expired" }
                coroutineScope {
                    val sampler = launch {
                        while (true) {
                            val stats = P2pStreamingEngine.downloadStreamStats(stream.id)
                            if (stats != null && isAdmitted()) onStats(stats)
                            delay(1_000L)
                        }
                    }
                    try {
                        transfer(stream).also { check(isAdmitted()) { "Torrent download admission expired" } }
                    } finally {
                        sampler.cancel()
                    }
                }
            } finally {
                P2pStreamingEngine.closeDownloadStream(stream.id)
            }
        }
    } finally {
        admissionWatcher.cancel()
    }
}
