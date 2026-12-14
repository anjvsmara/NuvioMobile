package com.nuvio.app.features.watched

import com.nuvio.app.core.media.isEpisodicType

/** AniList's cumulative history is not equivalent to individual watched episodes. */
internal fun episodicWatchedMutationAllowed(type: String, aniListActiveOrConnected: Boolean): Boolean =
    type.isEpisodicType(includeAnime = !aniListActiveOrConnected)

/** Call with candidates already restricted to the same content ID and episode coordinates.
 * Keep legacy non-anime alias precedence; a newly accepted anime alias must be unique.
 */
internal fun selectWatchedDeleteAlias(remoteType: String, candidates: List<Pair<String, String>>): String? {
    val exact = candidates.firstOrNull { (_, type) -> type.equals(remoteType, ignoreCase = true) }
    if (exact != null) return exact.first
    val legacy = if (remoteType.isEpisodicType(includeAnime = false)) {
        candidates.firstOrNull { (_, type) -> type.isEpisodicType(includeAnime = false) }
    } else null
    if (legacy != null) return legacy.first
    if (!remoteType.isEpisodicType()) return null
    return candidates.singleOrNull { (_, type) -> type.isEpisodicType() }?.first
}
