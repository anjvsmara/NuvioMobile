package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileIndex: Int): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey, profileIndex), null)

    actual fun savePayload(profileIndex: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey, profileIndex), payload)
            ?.apply()
    }

    actual fun loadTorrentPayload(ownerKey: String): String? =
        torrentDownloadStorageKey(ownerKey)?.let { preferences?.getString(it, null) }

    actual fun saveTorrentPayload(ownerKey: String, payload: String) {
        val key = torrentDownloadStorageKey(ownerKey) ?: return
        preferences?.edit()?.putString(key, payload)?.apply()
    }
}
