package com.nuvio.app.features.downloads

import android.content.Context
import com.nuvio.app.features.p2p.P2pDownloadStreamStats
import com.nuvio.app.features.p2p.P2pSettingsStorage
import com.nuvio.app.features.p2p.P2pStreamingEngine
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

private val torrentDownloadHttpClient = downloadHttpClient.newBuilder()
    .readTimeout(5, TimeUnit.MINUTES)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

internal suspend fun transferTorrentDownload(
    context: Context,
    item: DownloadItem,
    source: DownloadTorrentSource,
    directory: File,
    isAdmitted: () -> Boolean,
    onHeaders: (totalBytes: Long?, validator: String?) -> Unit,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    onStats: (P2pDownloadStreamStats) -> Unit,
): File {
    check(isAdmitted() && item.torrentSource == source) { "Torrent download admission expired" }
    check(torrentDownloadOwnsFile(item.torrentOwnerKey, item.torrentOwnerKey, item.fileName)) {
        "Torrent download destination is not scoped"
    }
    P2pSettingsStorage.initialize(context)
    P2pStreamingEngine.initialize(context)
    return transferFromTorrentStream(source, isAdmitted, onStats) { stream ->
        val uri = URI(stream.url)
        check(uri.scheme == "http" && uri.host in setOf("127.0.0.1", "[::1]", "::1") &&
            uri.userInfo == null && uri.port in 1..65535
        ) { "Invalid native download route" }
        transferAndroidDownload(
            item = item.copy(sourceUrl = stream.url, sourceHeaders = emptyMap(), sourceResponseHeaders = emptyMap()),
            directory = directory,
            validator = null,
            client = torrentDownloadHttpClient,
            onHeaders = { total, validator ->
                check(isAdmitted() && total == stream.fileSize) { "Invalid torrent download length or admission" }
                onHeaders(total, validator)
            },
            onProgress = { bytes, total ->
                check(isAdmitted() && bytes in 0L..stream.fileSize && total == stream.fileSize) {
                    "Invalid torrent download progress or admission"
                }
                onProgress(bytes, total)
            },
        ).also { partial ->
            check(isAdmitted() && partial.length() == stream.fileSize) {
                "Torrent download incomplete or admission expired"
            }
        }
    }
}
