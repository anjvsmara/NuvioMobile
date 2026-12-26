package com.nuvio.app.features.streams

import android.content.Context
import android.content.SharedPreferences

internal actual object LastUsedStorage {
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences("nuvio_extra_last_used", Context.MODE_PRIVATE)
    }

    actual fun load(owner: String, media: String): String? =
        preferences?.getString(lastUsedStorageKey(owner, media), null)

    actual fun save(owner: String, media: String, source: String?): Boolean {
        val editor = preferences?.edit() ?: return false
        val key = lastUsedStorageKey(owner, media)
        if (source == null) editor.remove(key) else editor.putString(key, source)
        // Only on successful source changes or completion, not progress ticks.
        return editor.commit()
    }

    actual fun forgetOwner(owner: String): Boolean {
        val prefs = preferences ?: return false
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(lastUsedOwnerPrefix(owner)) }.forEach { editor.remove(it) }
        return editor.commit()
    }
}
