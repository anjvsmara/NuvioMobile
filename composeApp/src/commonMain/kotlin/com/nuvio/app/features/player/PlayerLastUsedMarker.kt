package com.nuvio.app.features.player

import com.nuvio.app.features.streams.LastUsedRepository
import com.nuvio.app.features.streams.isLastUsedDigest
import com.nuvio.app.features.streams.lastUsedFingerprint
import com.nuvio.app.features.streams.lastUsedMediaKey
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration

internal fun PlayerScreenRuntime.currentLastUsedMediaKey(): String? {
    val session = playbackSession
    return lastUsedMediaKey(session.parentMetaType, session.parentMetaId, session.videoId, session.seasonNumber, session.episodeNumber)
}

internal fun PlayerScreenRuntime.observeLastUsedSnapshot(snapshot: PlayerPlaybackSnapshot) {
    if (lastUsedOwner == null) return
    val sourceKey = sourcePlaybackKey
    if (lastUsedObservedKey != sourceKey) {
        val first = lastUsedObservedKey == null
        lastUsedObservedKey = sourceKey
        lastUsedCompleted = first && args.lastUsedCompleted
        lastUsedPlayback = if (lastUsedCompleted) null else LastUsedRepository.begin(lastUsedOwner, currentLastUsedMediaKey())
        lastUsedConfirmed = lastUsedCompleted
        // A launch restored after a configuration change carries the exact previously observed digest.
        val restored = args.lastUsedFingerprint?.takeIf { first && it.isLastUsedDigest() }
        lastUsedFingerprint = restored ?: activeStream
            ?.takeIf { stream ->
                stream.addonId == activeProviderAddonId &&
                    (stream.playableDirectUrl == activeSourceUrl ||
                        (activeTorrentInfoHash != null && stream.p2pInfoHash == activeTorrentInfoHash))
            }?.lastUsedFingerprint()
    }
    if (!lastUsedConfirmed && snapshot.isPlaying && !snapshot.isLoading &&
        !snapshot.isOpening && !snapshot.isEnded && !snapshot.endedEarly && !isShortPlaceholderDuration(snapshot.durationMs)
    ) {
        // The accepted engine snapshot, not a click or a resolver success, confirms this source.
        lastUsedConfirmed = true
        LastUsedRepository.confirm(lastUsedPlayback, lastUsedFingerprint)
    }
}

internal fun PlayerScreenRuntime.finishLastUsedIfCompleted(completed: Boolean) {
    if (!completed || lastUsedObservedKey != sourcePlaybackKey || playbackSnapshotKey != activePlaybackKey) return
    val marker = lastUsedPlayback ?: return
    lastUsedPlayback = null
    lastUsedConfirmed = true
    lastUsedCompleted = true
    LastUsedRepository.complete(marker)
}
