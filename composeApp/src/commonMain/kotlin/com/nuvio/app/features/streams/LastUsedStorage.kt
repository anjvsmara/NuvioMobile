package com.nuvio.app.features.streams

// Each entry is one exact owner/media/source digest. Never store URLs or credentials.
internal expect object LastUsedStorage {
    fun load(owner: String, media: String): String?
    fun save(owner: String, media: String, source: String?): Boolean
    fun forgetOwner(owner: String): Boolean
}

internal const val LAST_USED_KEY_PREFIX = "extra_last_used_v1_"
internal fun lastUsedOwnerPrefix(owner: String): String = "$LAST_USED_KEY_PREFIX${owner}_"
internal fun lastUsedStorageKey(owner: String, media: String): String = lastUsedOwnerPrefix(owner) + media
internal fun String.isLastUsedDigest(): Boolean = length == 64 && all { it in '0'..'9' || it in 'a'..'f' }
