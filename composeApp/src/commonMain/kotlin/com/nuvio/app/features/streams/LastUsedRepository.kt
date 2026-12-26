package com.nuvio.app.features.streams

import com.nuvio.app.features.calendar.CalendarCacheOwner
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.profiles.ProfilePinCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class LastUsedScope(val selection: CalendarSelection, val ownerKey: String)
internal data class LastUsedPlayback(val scope: LastUsedScope, val lease: LastUsedMarkerState.Lease)

internal fun lastUsedMediaKey(type: String, parentId: String, videoId: String, season: Int?, episode: Int?): String? =
    LastUsedIdentity.media(type, parentId, videoId, season, episode, ProfilePinCrypto::sha256Hex)

internal fun StreamItem.lastUsedFingerprint(): String? {
    fun fingerprint(kind: String, locator: String, qualifiers: List<String> = emptyList()): String? =
        LastUsedIdentity.source(addonId, sourceName, kind, locator, qualifiers, ProfilePinCrypto::sha256Hex)
    // Do not infer identity from the display name, source order or a resolved engine URL.
    if (serverTarget != null) return null
    nzbUrl?.trim()?.takeIf { it.isNotBlank() }?.let {
        return fingerprint("nzb", it, listOf(fileMustInclude.orEmpty(), usenetSeason?.toString().orEmpty(), usenetEpisode?.toString().orEmpty()))
    }
    p2pInfoHash?.let {
        return fingerprint("torrent", it.lowercase(), listOf(p2pFileIdx?.toString().orEmpty(),
            clientResolve?.service.orEmpty(), clientResolve?.serviceIndex?.toString().orEmpty()))
    }
    ytId?.trim()?.takeIf { it.isNotBlank() }?.let { return fingerprint("youtube", it) }
    if (debridResolved || clientResolve != null || shouldOpenExternally) return null
    return playableDirectUrl?.let { url ->
        // Header variants can refer to different sources; hash the exact sorted pairs as well.
        val headers = behaviorHints.proxyHeaders?.request.orEmpty().entries.sortedBy { it.key }
        fingerprint("direct-url", url, headers.flatMap { listOf(it.key, it.value) })
    }
}

/** Local-only marker state. All admission and storage operations run under the existing
 * profile-selection lifecycle lock, shared by owner-bound local preferences. */
internal object LastUsedRepository {
    private val _revision = MutableStateFlow(0L)
    // If a local deletion fails, never admit that owner again in this process.
    private val blockedOwners = mutableSetOf<String>()
    val revision = _revision.asStateFlow()

    private val state = LastUsedMarkerState(
        read = { owner, media -> runCatching { LastUsedStorage.load(owner, media) }.getOrNull()?.takeIf { it.isLastUsedDigest() } },
        write = { owner, media, source -> runCatching { LastUsedStorage.save(owner, media, source) }.getOrDefault(false) },
    )

    private fun ownerKey(owner: CalendarCacheOwner): String =
        ProfilePinCrypto.sha256Hex("extra-last-used-owner-v1:" + owner.storageKey)

    fun capture(profileId: Int): LastUsedScope? {
        val selected = CalendarRuntimeRepository.selection.value?.takeIf { it.profileId == profileId } ?: return null
        return CalendarRuntimeRepository.withReadyLocalOwner(selected) { owner ->
            val key = ownerKey(owner)
            LastUsedScope(selected, key).takeUnless { key in blockedOwners }
        }
    }

    private fun <T> withScope(scope: LastUsedScope, block: () -> T): T? =
        CalendarRuntimeRepository.withReadyLocalOwner(scope.selection) { owner ->
            if (ownerKey(owner) == scope.ownerKey && scope.ownerKey !in blockedOwners) block() else null
        }

    fun read(scope: LastUsedScope?, media: String?): String? {
        if (scope == null || media == null || !media.isLastUsedDigest()) return null
        return withScope(scope) {
            runCatching { LastUsedStorage.load(scope.ownerKey, media) }.getOrNull()?.takeIf { it.isLastUsedDigest() }
        }
    }

    fun begin(scope: LastUsedScope?, media: String?): LastUsedPlayback? {
        if (scope == null || media == null || !media.isLastUsedDigest()) return null
        return withScope(scope) { LastUsedPlayback(scope, state.begin(scope.ownerKey, media)) }
    }

    fun borrow(scope: LastUsedScope?, media: String?, serial: Long): LastUsedPlayback? {
        if (scope == null || media == null || !media.isLastUsedDigest()) return null
        return withScope(scope) {
            state.borrow(scope.ownerKey, media, serial)?.let { LastUsedPlayback(scope, it) }
        }
    }

    fun confirm(playback: LastUsedPlayback?, fingerprint: String?) {
        if (playback == null) return
        withScope(playback.scope) {
            if (state.confirm(playback.lease, fingerprint?.takeIf { it.isLastUsedDigest() })) _revision.value += 1
        }
    }

    fun complete(playback: LastUsedPlayback?) {
        if (playback == null) return
        withScope(playback.scope) {
            if (state.complete(playback.lease)) _revision.value += 1
        }
    }

    // Called only by the profile-selection lifecycle lock.
    fun invalidate() { state.invalidate() }
    fun forgetOwner(owner: CalendarCacheOwner) {
        val key = ownerKey(owner)
        state.forget(key)
        if (runCatching { LastUsedStorage.forgetOwner(key) }.getOrDefault(false)) blockedOwners.remove(key)
        else blockedOwners.add(key)
        _revision.value += 1
    }
}
