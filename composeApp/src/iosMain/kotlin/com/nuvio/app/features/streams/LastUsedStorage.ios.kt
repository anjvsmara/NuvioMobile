package com.nuvio.app.features.streams

import platform.Foundation.NSUserDefaults

internal actual object LastUsedStorage {
    actual fun load(owner: String, media: String): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(lastUsedStorageKey(owner, media))

    actual fun save(owner: String, media: String, source: String?): Boolean {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = lastUsedStorageKey(owner, media)
        if (source == null) defaults.removeObjectForKey(key) else defaults.setObject(source, forKey = key)
        return true
    }

    actual fun forgetOwner(owner: String): Boolean {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.dictionaryRepresentation().keys.filterIsInstance<String>()
            .filter { it.startsWith(lastUsedOwnerPrefix(owner)) }.forEach(defaults::removeObjectForKey)
        return true
    }
}
