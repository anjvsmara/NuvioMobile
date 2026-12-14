package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object DownloadsStorage {
    private const val payloadKey = "downloads_payload"

    actual fun loadPayload(profileIndex: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(payloadKey, profileIndex))

    actual fun savePayload(profileIndex: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = ProfileScopedKey.of(payloadKey, profileIndex))
    }

    actual fun loadTorrentPayload(ownerKey: String): String? =
        torrentDownloadStorageKey(ownerKey)?.let { NSUserDefaults.standardUserDefaults.stringForKey(it) }

    actual fun saveTorrentPayload(ownerKey: String, payload: String) {
        val key = torrentDownloadStorageKey(ownerKey) ?: return
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
    }
}
