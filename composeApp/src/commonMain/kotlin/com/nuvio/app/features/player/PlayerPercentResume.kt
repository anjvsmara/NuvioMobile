package com.nuvio.app.features.player

import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.watchprogress.WatchProgressEntry

/**
 * Providers whose playback rows keep only a percentage of the title. The position such a row carries is
 * that percentage of the runtime the provider lists, not of the stream being played, so starting there
 * puts a shorter file past the point the user left, or past its end.
 */
private val percentOnlyResumeProviders = setOf(
    TrackingProviderId.MDBLIST.storageId,
    TrackingProviderId.SIMKL.storageId,
)

/** True for a row whose position only stands for its percentage of the provider's runtime. */
internal fun WatchProgressEntry.isPercentOnlyResume(): Boolean =
    trackingProviderId in percentOnlyResumeProviders && progressPercent?.let { it.isFinite() && it > 0f && it <= 100f } == true

/** The position the player may start this row from: none when the row only holds a percentage. */
internal val WatchProgressEntry.playerResumePositionMs: Long
    get() = if (isPercentOnlyResume()) 0L else lastPositionMs.coerceAtLeast(0L)

/**
 * Only call from a known watch-progress launch, never a generic player launch or server/party seek.
 * A matching position checks consistency with the selected row, not launch provenance.
 * The first seek uses the stream's own duration.
 */
internal fun WatchProgressEntry?.percentOnlyResumeFraction(positionMs: Long): Float? {
    val entry = this?.takeIf { it.isPercentOnlyResume() } ?: return null
    if (positionMs <= 0L || positionMs != entry.lastPositionMs) return null
    return entry.normalizedProgressPercent?.let { (it / 100f).coerceIn(0f, 1f) }
}
