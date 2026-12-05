package com.nuvio.app.features.anilist

import com.nuvio.app.features.tracking.TrackingMediaReference
import kotlinx.serialization.Serializable

/** Durable completion intent; belongs to the viewer ID of the enclosing snapshot. */
@Serializable
data class AniListPendingCompletion(
    val reference: TrackingMediaReference,
    val queuedAtEpochMs: Long,
    val knownMediaId: Long? = null,
    val knownEntryId: Long? = null,
    val knownProgress: Int? = null,
    val knownUpdatedAt: Long? = null,
    val knownStatus: String? = null,
) {
    internal val key: String get() = buildString {
        append(reference.catalog?.contentId ?: reference.stableKey)
        append('|')
        append(reference.catalog?.videoId.orEmpty())
        append('|')
        append(reference.episode?.season)
        append('|')
        append(reference.episode?.number)
    }
}

internal enum class PendingCompletionDecision { SEND, ACKNOWLEDGE, CONFLICT }

/** An older playback event must not undo a newer explicit history edit. */
internal fun pendingCompletionDecision(
    pending: AniListPendingCompletion,
    mediaId: Long,
    episode: Int,
    remote: AniListEntry?,
    manualBarrierMs: Long?,
): PendingCompletionDecision {
    if (episode <= 0 || (pending.knownMediaId != null && pending.knownMediaId != mediaId)) {
        return PendingCompletionDecision.CONFLICT
    }
    if (manualBarrierMs != null && manualBarrierMs >= pending.queuedAtEpochMs) {
        return PendingCompletionDecision.CONFLICT
    }
    if (remote != null && remote.effectiveProgress() >= episode) return PendingCompletionDecision.ACKNOWLEDGE
    if (pending.knownEntryId != null && remote?.id != pending.knownEntryId) {
        return PendingCompletionDecision.CONFLICT
    }
    if (pending.knownProgress != null && remote != null && remote.effectiveProgress() < pending.knownProgress) {
        return PendingCompletionDecision.CONFLICT
    }
    // AniList's update timestamps have second precision. Treat a concurrent
    // change in that same second conservatively rather than replaying over it.
    val sameBaseline = remote != null && remote.id == pending.knownEntryId &&
        remote.effectiveProgress() == pending.knownProgress && remote.updatedAt == pending.knownUpdatedAt && remote.status == pending.knownStatus
    if (remote != null && !sameBaseline && remote.updatedAt >= pending.queuedAtEpochMs / 1_000L) {
        return PendingCompletionDecision.CONFLICT
    }
    return PendingCompletionDecision.SEND
}
