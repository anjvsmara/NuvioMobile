package com.nuvio.app.features.streams

/** Local marker policy: persist only digests, never the raw source or owner material. */
internal object LastUsedIdentity {
    private fun encode(parts: List<String>): String = parts.joinToString("") { "${it.length}:$it" }

    private fun hash(parts: List<String>, digest: (String) -> String): String? =
        digest(encode(parts)).takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }

    fun owner(
        account: String,
        backend: String,
        profileId: Int,
        instance: String,
        digest: (String) -> String,
    ): String? {
        if (account.isBlank() || backend.isBlank() || profileId <= 0 || instance.isBlank()) return null
        return hash(listOf("last-used-owner-v1", account, backend, profileId.toString(), instance), digest)
    }

    fun media(
        type: String,
        parentId: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        digest: (String) -> String,
    ): String? {
        if (type.isBlank() || parentId.isBlank() || videoId.isBlank()) return null
        if ((season == null) != (episode == null)) return null
        if (type.equals("series", ignoreCase = true) && season == null) return null
        return hash(listOf("last-used-media-v1", type.lowercase(), parentId, videoId,
            season?.toString().orEmpty(), episode?.toString().orEmpty()), digest)
    }

    /** The caller must supply a strong locator, never a title, row index or metadata-only fallback. */
    fun source(
        providerId: String,
        sourceName: String?,
        kind: String,
        locator: String,
        qualifiers: List<String>,
        digest: (String) -> String,
    ): String? {
        if (providerId.isBlank() || locator.isBlank() || kind !in setOf("torrent", "video-hash", "direct-url", "nzb", "youtube")) return null
        return hash(listOf("last-used-source-v1", providerId, sourceName.orEmpty(), kind, locator) + qualifiers, digest)
    }

    /** Ambiguous duplicates, missing entries and absent records must never display a badge. */
    fun uniqueIndex(stored: String?, candidates: List<String?>): Int? {
        if (stored == null) return null
        var match: Int? = null
        candidates.forEachIndexed { index, candidate ->
            if (candidate == stored) {
                if (match != null) return null
                match = index
            }
        }
        return match
    }
}
