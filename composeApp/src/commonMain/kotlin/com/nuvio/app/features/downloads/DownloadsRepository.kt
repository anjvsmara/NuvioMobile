package com.nuvio.app.features.downloads

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.buildP2pMagnetUri
import com.nuvio.app.features.p2p.canonicalP2pInfoHash
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlin.random.Random
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.player.SubtitleRequestExtras
import com.nuvio.app.features.player.addonSubtitleRequests
import com.nuvio.app.features.streams.StreamItem
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object DownloadsRepository {
    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    private val _hasUnseenCompleted = MutableStateFlow(false)
    val hasUnseenCompleted: StateFlow<Boolean> = _hasUnseenCompleted.asStateFlow()

    private val repositoryLock = SynchronizedObject()
    private val attempts = DownloadAttemptGate()
    private data class ActiveHandle(val item: DownloadItem, val handle: DownloadsTaskHandle) {
        val fileName: String get() = item.fileName
    }
    private val activeHandles = mutableMapOf<String, ActiveHandle>()
    // Android transfers can continue in the OS while their old UI observers
    // are detached. Retain their cancellation handles for account cleanup.
    private val detachedHandles = mutableMapOf<String, DownloadsTaskHandle>()
    private var loadedSelection: DownloadSelection? = null
    private var quarantinedLegacyTorrentItems = emptyList<DownloadItem>()
    private var quarantinedScopedItems = emptyList<DownloadItem>()
    private var profileTransitionPending = false
    // Consent settings are reloaded by explicit profile selection before
    // this owner is eligible for a new torrent admission.
    private var torrentReadyOwnerKey: String? = null
    private var hasLoaded = false
    private var nextDownloadOrdinal = 0L

    private class DownloadSelection(
        val profileIndex: Int,
        val ownerId: String?,
        val instanceId: String?,
        val auth: AuthState,
        val backend: ServerConfiguration,
    ) {
        val torrentOwnerKey: String? = (auth as? AuthState.Authenticated)
            ?.takeUnless { it.isAnonymous }
            ?.let {
                torrentDownloadOwnerMaterial(it.userId, ownerId, backend.backendUrl, profileIndex, instanceId)
            }?.let(ProfilePinCrypto::sha256Hex)

        fun isCurrent(): Boolean {
            val selected = ProfileRepository.state.value.activeProfile
            return profileIndex == ProfileRepository.activeProfileId &&
                (selected == null || selected.profileIndex == profileIndex) &&
                ownerId == selected?.userId && instanceId == selected?.id &&
                auth === AuthRepository.state.value &&
                backend === ServerConfigurationRepository.active.value
        }
    }

    private fun captureSelection(): DownloadSelection {
        val profile = ProfileRepository.state.value.activeProfile
        return DownloadSelection(
            ProfileRepository.activeProfileId, profile?.userId, profile?.id,
            AuthRepository.state.value, ServerConfigurationRepository.active.value,
        )
    }

    fun ensureLoaded() {
        synchronized(repositoryLock) {
            if (profileTransitionPending || isReady()) return
            loadFromDisk()
        }
    }

    private fun isReady(): Boolean =
        !profileTransitionPending && hasLoaded && loadedSelection?.isCurrent() == true

    internal fun beginProfileChange() {
        synchronized(repositoryLock) {
            profileTransitionPending = true
            torrentReadyOwnerKey = null
            detachActiveObservers()
            loadedSelection = null
            quarantinedLegacyTorrentItems = emptyList()
            quarantinedScopedItems = emptyList()
            hasLoaded = false
            _hasUnseenCompleted.value = false
            _uiState.value = DownloadsUiState()
            notifyLiveStatusPlatform()
        }
    }

    fun onProfileChanged() {
        synchronized(repositoryLock) {
            profileTransitionPending = false
            loadFromDisk()
            torrentReadyOwnerKey = loadedSelection?.torrentOwnerKey?.takeIf { isReady() }
        }
    }

    /** An implicit profile replacement must retire old permits even for A-B-A.
     * Do not reload P2P consent from an unselected numeric slot. HTTP is unchanged.
     */
    internal fun invalidateTorrentProfileSelection() = synchronized(repositoryLock) {
        torrentReadyOwnerKey = null
        TorrentDownloadAdmission.revokeAll()
        val torrentIds = activeHandles.filterValues { it.item.torrentSource != null }.keys.toList()
        torrentIds.forEach(::cancelActiveHandle)
        val items = _uiState.value.items
        val paused = items.map {
            if (it.torrentSource != null && it.status == DownloadStatus.Downloading) {
                it.copy(status = DownloadStatus.Paused, errorMessage = null)
            } else it
        }
        if (paused != items) {
            _uiState.value = _uiState.value.copy(items = paused)
            notifyLiveStatusPlatform()
        }
    }

    private fun detachActiveObservers() {
        attempts.invalidateAll()
        val handles = activeHandles.values.toList()
        activeHandles.clear()
        handles.forEach { active ->
            if (active.item.torrentSource != null) {
                TorrentDownloadAdmission.revoke(active.item)
                active.handle.cancel()
            } else {
                active.handle.detach()
                detachedHandles[active.fileName] = active.handle
            }
        }
        TorrentDownloadAdmission.revokeAll()
    }

    private fun cancelActiveHandle(downloadId: String) {
        attempts.retire(downloadId)
        val active = activeHandles.remove(downloadId)
        val item = active?.item ?: _uiState.value.items.firstOrNull { it.id == downloadId }
        item?.let(TorrentDownloadAdmission::revoke)
        active?.handle?.cancel()
        val fileName = active?.fileName ?: _uiState.value.items.firstOrNull { it.id == downloadId }?.fileName
        if (fileName != null) detachedHandles.remove(fileName)?.cancel()
    }

    fun markCompletedSeen() {
        _hasUnseenCompleted.value = false
    }

    fun clearLocalState() {
        synchronized(repositoryLock) {
            attempts.invalidateAll()
            torrentReadyOwnerKey = null
            TorrentDownloadAdmission.revokeAll()
            val handles = activeHandles.values.map { it.handle } + detachedHandles.values
            activeHandles.clear()
            detachedHandles.clear()
            loadedSelection = null
            quarantinedLegacyTorrentItems = emptyList()
            quarantinedScopedItems = emptyList()
            profileTransitionPending = false
            hasLoaded = false
            handles.forEach(DownloadsTaskHandle::cancel)
            _hasUnseenCompleted.value = false
            _uiState.value = DownloadsUiState()
            notifyLiveStatusPlatform()
        }
    }

    fun findPlayableDownloadByVideoId(videoId: String?): DownloadItem? {
        ensureLoaded()
        val normalizedVideoId = videoId?.trim().orEmpty()
        if (normalizedVideoId.isBlank()) return null
        return _uiState.value.items.firstOrNull { item ->
            item.videoId == normalizedVideoId && item.hasPlayableLocalFile()
        }
    }

    fun findPlayableDownload(
        parentMetaId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        videoId: String? = null,
    ): DownloadItem? {
        ensureLoaded()
        val items = _uiState.value.items
        val normalizedParentMetaId = parentMetaId.trim()

        findPlayableDownloadByVideoId(videoId)?.let { return it }

        return if (seasonNumber != null && episodeNumber != null) {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == seasonNumber &&
                    item.episodeNumber == episodeNumber &&
                    item.hasPlayableLocalFile()
            }
        } else {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == null &&
                    item.episodeNumber == null &&
                    item.hasPlayableLocalFile()
            }
        }
    }

    fun playableLocalFileUri(item: DownloadItem): String? {
        synchronized(repositoryLock) {
            ensureLoaded()
            if (!isReady()) return null
            val currentItem = _uiState.value.items.singleOrNull {
                it.id == item.id && it.fileName == item.fileName && it.status == DownloadStatus.Completed
            } ?: return null
            val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
                localFileUri = currentItem.localFileUri.takeIf { currentItem.torrentSource == null },
                destinationFileName = currentItem.fileName,
            ) ?: return null

            if (!isReady()) return null
            if (resolvedUri != currentItem.localFileUri) {
                mutateItem(currentItem.id) { current ->
                    if (current.fileName == currentItem.fileName) {
                        current.copy(
                            localFileUri = resolvedUri,
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    } else {
                        current
                    }
                }
            }

            return resolvedUri
        }
    }

    fun enqueueFromStream(
        contentType: String,
        videoId: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        episodeThumbnail: String?,
        stream: StreamItem,
    ): DownloadEnqueueResult {
        synchronized(repositoryLock) {
            ensureLoaded()
            if (!isReady()) return DownloadEnqueueResult.UnsupportedFormat

            val directUrl = stream.playableDirectUrl?.trim()?.takeIf { it.isNotBlank() }
            val selection = loadedSelection ?: return DownloadEnqueueResult.UnsupportedFormat
            val torrentSource = if (directUrl == null) {
                val infoHash = stream.p2pInfoHash ?: return DownloadEnqueueResult.MissingUrl
                if (!DownloadsPlatformDownloader.supportsTorrentDownloads || !P2pSettingsRepository.isVisible ||
                    selection.torrentOwnerKey == null
                ) return DownloadEnqueueResult.UnsupportedFormat
                P2pSettingsRepository.ensureLoaded()
                if (!P2pSettingsRepository.uiState.value.p2pEnabled) return DownloadEnqueueResult.P2pDisabled
                val canonical = runCatching { canonicalP2pInfoHash(infoHash) }.getOrNull()
                    ?: return DownloadEnqueueResult.UnsupportedFormat
                DownloadTorrentSource(canonical, stream.p2pFileIdx, stream.behaviorHints.filename, stream.p2pTrackers)
            } else null
            val sourceUrl = directUrl ?: torrentSource?.let { buildP2pMagnetUri(it.infoHash, it.trackers) }
                ?: return DownloadEnqueueResult.MissingUrl

            // A ClearKey file would be stored encrypted, with no keys to play it back.
            if ((torrentSource == null && !sourceUrl.isSupportedDownloadUrl()) || stream.behaviorHints.clearKeys != null) {
                return DownloadEnqueueResult.UnsupportedFormat
            }

            val now = DownloadsClock.nowEpochMs()
            val logicalKey = buildLogicalKey(
                parentMetaId = parentMetaId,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
            )

            var replacedExisting = false
            val currentItems = _uiState.value.items.toMutableList()
            val existing = currentItems.firstOrNull { it.logicalContentKey == logicalKey }
            val downloadId = if (torrentSource == null) nextDownloadId(now) else newTorrentAttemptKey()
            val baseFileName = buildFileName(
                title = title,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                fallbackTitle = stream.streamLabel,
                sourceUrl = sourceUrl,
                sourceFileName = stream.behaviorHints.filename,
                downloadId = downloadId,
            )
            val ownerKey = selection.torrentOwnerKey.takeIf { torrentSource != null }
            val fileName = if (ownerKey == null) baseFileName else "td_${ownerKey}_$baseFileName"

            val item = DownloadItem(
                id = downloadId,
                contentType = contentType,
                parentMetaId = parentMetaId,
                parentMetaType = parentMetaType,
                videoId = videoId,
                title = title,
                logo = logo,
                poster = poster,
                background = background,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                episodeThumbnail = episodeThumbnail,
                streamTitle = stream.streamLabel,
                streamSubtitle = stream.streamSubtitle,
                providerName = stream.addonName,
                providerAddonId = stream.addonId,
                sourceUrl = sourceUrl,
                sourceHeaders = if (torrentSource == null) sanitizeRequestHeaders(stream.behaviorHints.proxyHeaders?.request) else emptyMap(),
                sourceResponseHeaders = if (torrentSource == null) sanitizeResponseHeaders(stream.behaviorHints.proxyHeaders?.response) else emptyMap(),
                subtitleRequests = addonSubtitleRequests(
                    type = contentType,
                    videoId = videoId,
                    extras = SubtitleRequestExtras.from(stream.behaviorHints, sourceUrl),
                ),
                sourceSubtitles = stream.externalSubtitles,
                localFileUri = null,
                fileName = fileName,
                status = DownloadStatus.Downloading,
                downloadedBytes = 0L,
                totalBytes = null,
                errorMessage = null,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                torrentSource = torrentSource,
                torrentOwnerKey = ownerKey,
                torrentAttemptKey = torrentSource?.let { newTorrentAttemptKey() },
            )
            if (torrentSource != null && !admitTorrent(selection, item)) return DownloadEnqueueResult.P2pDisabled
            if (!isReady()) {
                TorrentDownloadAdmission.revoke(item)
                return DownloadEnqueueResult.UnsupportedFormat
            }

            if (existing != null) {
                replacedExisting = true
                cancelActiveHandle(existing.id)
                DownloadsPlatformDownloader.removeFile(playableLocalFileUri(existing) ?: existing.localFileUri.takeIf { existing.torrentSource == null })
                DownloadsPlatformDownloader.removePartialFile(existing.fileName)
                currentItems.removeAll { it.id == existing.id }
            }
            currentItems.add(0, item)
            publish(currentItems)
            persist()
            startDownload(item)

            return if (replacedExisting) {
                DownloadEnqueueResult.Replaced
            } else {
                DownloadEnqueueResult.Started
            }
        }
    }

    fun pauseDownload(downloadId: String) {
        synchronized(repositoryLock) {
            ensureLoaded()
            if (!isReady()) return
            val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
            if (item.status != DownloadStatus.Downloading) return

            cancelActiveHandle(downloadId)
            mutateItem(downloadId) { current ->
                current.copy(
                    status = DownloadStatus.Paused,
                    updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    errorMessage = null,
                )
            }
        }
    }

    fun pauseActiveDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Downloading }
            .map { it.id }
            .forEach(::pauseDownload)
    }

    fun resumePausedDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Paused }
            .map { it.id }
            .forEach(::resumeDownload)
    }

    fun resumeDownload(downloadId: String) {
        synchronized(repositoryLock) {
            ensureLoaded()
            if (!isReady()) return
            val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
            if (item.status != DownloadStatus.Paused && item.status != DownloadStatus.Failed) return
            val selection = loadedSelection ?: return
            if (item.torrentSource != null && (!DownloadsPlatformDownloader.supportsTorrentDownloads ||
                    !torrentDownloadOwnsFile(selection.torrentOwnerKey, item.torrentOwnerKey, item.fileName)
                )) return

            val reset = item.copy(
                status = DownloadStatus.Downloading,
                errorMessage = null,
                localFileUri = null,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                torrentAttemptKey = item.torrentSource?.let { newTorrentAttemptKey() },
            )
            if (reset.torrentSource != null && !admitTorrent(selection, reset)) return

            replaceItem(reset)
            persist()
            startDownload(reset)
        }
    }

    fun retryDownload(downloadId: String) {
        resumeDownload(downloadId)
    }

    internal fun reattachBackgroundDownload(downloadId: String) {
        synchronized(repositoryLock) {
            if (!isReady()) return
            val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
            if (item.torrentSource != null) return
            cancelActiveHandle(downloadId)
            val restored = DownloadsPlatformDownloader.restoreItem(item)
            replaceItem(restored)
            persist()
            if (restored.status == DownloadStatus.Downloading) startDownload(restored)
        }
    }

    fun cancelDownload(downloadId: String) {
        synchronized(repositoryLock) {
            ensureLoaded()
            if (!isReady()) return
            val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return

            cancelActiveHandle(downloadId)
            DownloadsPlatformDownloader.removeFile(playableLocalFileUri(item) ?: item.localFileUri.takeIf { item.torrentSource == null })
            DownloadsPlatformDownloader.removePartialFile(item.fileName)

            publish(_uiState.value.items.filterNot { it.id == downloadId })
            persist()
        }
    }

    private fun loadFromDisk() {
        detachActiveObservers()
        val selection = captureSelection()
        loadedSelection = selection
        _hasUnseenCompleted.value = false
        hasLoaded = selection.isCurrent()
        if (!hasLoaded) {
            _uiState.value = DownloadsUiState()
            notifyLiveStatusPlatform()
            return
        }
        val payload = DownloadsStorage.loadPayload(selection.profileIndex).orEmpty().trim()
        val legacyItems = DownloadsCodec.decodeItems(payload)
        // No legacy numeric slot record establishes ownership of a torrent.
        // Keep ambiguous records in their original storage, out of the active list.
        quarantinedLegacyTorrentItems = legacyItems.filter { it.torrentSource != null }
        val ownerKey = selection.torrentOwnerKey
        val scopedItems = ownerKey?.let { DownloadsStorage.loadTorrentPayload(it) }
            ?.let(DownloadsCodec::decodeItems).orEmpty()
        val (ownedTorrents, rejectedScopedItems) = scopedItems.partition {
            it.torrentSource != null && torrentDownloadOwnsFile(ownerKey, it.torrentOwnerKey, it.fileName)
        }
        quarantinedScopedItems = rejectedScopedItems

        var shouldPersistNormalized = false
        val normalized = (legacyItems.filter { it.torrentSource == null } + ownedTorrents)
            .map { item ->
                val restored = DownloadsPlatformDownloader.restoreItem(item)
                // A restored torrent never grants a new process-local permit.
                val statusNormalized = if (restored.torrentSource != null && restored.status == DownloadStatus.Downloading) {
                    restored.copy(status = DownloadStatus.Paused, errorMessage = null)
                } else restored

                val localUriNormalized = normalizeCompletedLocalFileUri(statusNormalized)
                if (localUriNormalized != item) {
                    shouldPersistNormalized = true
                }
                localUriNormalized
            }

        if (!selection.isCurrent()) {
            hasLoaded = false
            _uiState.value = DownloadsUiState()
            notifyLiveStatusPlatform()
            return
        }
        _uiState.value = DownloadsUiState(normalized)
        notifyLiveStatusPlatform()
        if (shouldPersistNormalized) {
            persist()
        }
        normalized.filter { it.status != DownloadStatus.Downloading }
            .forEach { detachedHandles.remove(it.fileName) }
        normalized.filter { it.status == DownloadStatus.Downloading && it.id !in activeHandles }
            .forEach(::startDownload)
    }

    private fun startDownload(item: DownloadItem) {
        val selection = loadedSelection ?: return
        if (!isReady()) return
        if (item.torrentSource != null && !TorrentDownloadAdmission.isAdmitted(item)) {
            mutateItem(item.id) { it.copy(status = DownloadStatus.Paused, errorMessage = null) }
            return
        }
        val attempt = attempts.begin(item.id)
        detachedHandles.remove(item.fileName)
        val request = DownloadPlatformRequest(item)

        fun applyCallback(terminal: Boolean = false, action: () -> Unit) {
            synchronized(repositoryLock) {
                if (loadedSelection !== selection || !selection.isCurrent() || !attempts.accepts(attempt)) return
                if (terminal) {
                    attempts.finish(attempt)
                    activeHandles.remove(item.id)
                    TorrentDownloadAdmission.revoke(item)
                }
                action()
            }
        }

        val handle = try {
            DownloadsPlatformDownloader.start(
                request = request,
                onProgress = { downloadedBytes, totalBytes ->
                    applyCallback {
                        mutateItem(item.id) { current ->
                            if (current.status != DownloadStatus.Downloading) {
                                current
                            } else {
                                current.copy(
                                    downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                                    totalBytes = totalBytes?.takeIf { it > 0L },
                                    updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                                    errorMessage = null,
                                )
                            }
                        }
                    }
                },
                onSuccess = { localFileUri, totalBytes ->
                    applyCallback(terminal = true) {
                        mutateItem(item.id) { current ->
                            if (current.status != DownloadStatus.Downloading) return@mutateItem current
                            current.copy(
                                status = DownloadStatus.Completed,
                                localFileUri = localFileUri,
                                downloadedBytes = if (totalBytes != null && totalBytes > 0L) {
                                    totalBytes
                                } else {
                                    current.downloadedBytes
                                },
                                totalBytes = totalBytes?.takeIf { it > 0L } ?: current.totalBytes,
                                errorMessage = null,
                                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                            )
                        }
                    }
                },
                onFailure = { message ->
                    applyCallback(terminal = true) {
                        mutateItem(item.id) { current ->
                            if (current.status != DownloadStatus.Downloading) {
                                current
                            } else {
                                current.copy(
                                    status = DownloadStatus.Failed,
                                    errorMessage = message.ifBlank { runBlocking { getString(Res.string.download_failed) } },
                                    updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                                )
                            }
                        }
                    }
                },
                onPaused = {
                    applyCallback(terminal = true) {
                        mutateItem(item.id) { current ->
                            if (current.status != DownloadStatus.Downloading) return@mutateItem current
                            current.copy(status = DownloadStatus.Paused, errorMessage = null)
                        }
                    }
                },
            )
        } catch (error: Throwable) {
            attempts.finish(attempt)
            TorrentDownloadAdmission.revoke(item)
            if (item.torrentSource == null || error !is Exception) throw error
            if (loadedSelection === selection && selection.isCurrent()) {
                mutateItem(item.id) { it.copy(status = DownloadStatus.Paused, errorMessage = null) }
            }
            return
        }

        // A platform can finish synchronously before start() returns.
        if (attempts.accepts(attempt) && loadedSelection === selection && selection.isCurrent()) {
            activeHandles[item.id] = ActiveHandle(item, handle)
        } else {
            if (item.torrentSource != null) {
                TorrentDownloadAdmission.revoke(item)
                handle.cancel()
                attempts.finish(attempt)
            } else {
                handle.detach()
                if (attempts.finish(attempt)) detachedHandles[item.fileName] = handle
            }
        }
    }

    private fun mutateItem(downloadId: String, transform: (DownloadItem) -> DownloadItem) {
        var changed = false
        val updated = _uiState.value.items.map { item ->
            if (item.id == downloadId) {
                changed = true
                transform(item)
            } else {
                item
            }
        }

        if (changed) {
            publish(updated)
            persist()
        }
    }

    private fun replaceItem(item: DownloadItem) {
        val updated = _uiState.value.items.map { existing ->
            if (existing.id == item.id) item else existing
        }
        publish(updated)
    }

    private fun publish(items: List<DownloadItem>) {
        val previousStatuses = _uiState.value.items.associate { it.id to it.status }
        if (items.any { it.status == DownloadStatus.Completed && previousStatuses[it.id].let { status -> status != null && status != DownloadStatus.Completed } }) {
            _hasUnseenCompleted.value = true
        }
        _uiState.value = DownloadsUiState(
            items = items,
        )
        notifyLiveStatusPlatform()
    }

    private fun notifyLiveStatusPlatform() {
        runCatching {
            DownloadsLiveStatusPlatform.onItemsChanged(_uiState.value.items)
        }
    }

    private fun persist() {
        val selection = loadedSelection ?: return
        if (!isReady()) return
        val items = _uiState.value.items
        DownloadsStorage.savePayload(
            selection.profileIndex,
            DownloadsCodec.encodeItems(items.filter { it.torrentSource == null } + quarantinedLegacyTorrentItems),
        )
        selection.torrentOwnerKey?.let { ownerKey ->
            val owned = items.filter {
                it.torrentSource != null && torrentDownloadOwnsFile(ownerKey, it.torrentOwnerKey, it.fileName)
            }
            DownloadsStorage.saveTorrentPayload(ownerKey, DownloadsCodec.encodeItems(owned + quarantinedScopedItems))
        }
    }

    private fun newTorrentAttemptKey(): String =
        Random.nextLong().toULong().toString(16).padStart(16, '0') +
            Random.nextLong().toULong().toString(16).padStart(16, '0')

    private fun admitTorrent(selection: DownloadSelection, item: DownloadItem): Boolean {
        if (!selection.isCurrent() || selection.torrentOwnerKey == null ||
            selection.torrentOwnerKey != torrentReadyOwnerKey ||
            !torrentDownloadOwnsFile(selection.torrentOwnerKey, item.torrentOwnerKey, item.fileName)
        ) return false
        P2pSettingsRepository.ensureLoaded()
        val settings = P2pSettingsRepository.uiState.value
        if (!P2pSettingsRepository.isVisible || !settings.p2pEnabled) return false
        val auth = selection.auth as? AuthState.Authenticated ?: return false
        val client = SupabaseProvider.client
        val session = client.auth.sessionStatus.value as? SessionStatus.Authenticated ?: return false
        if (session.session.user?.id != auth.userId) return false
        return TorrentDownloadAdmission.admit(item) {
            val now = P2pSettingsRepository.uiState.value
            selection.isCurrent() && SupabaseProvider.client === client &&
                client.auth.sessionStatus.value === session && P2pSettingsRepository.isVisible &&
                now.p2pEnabled && now.enableUpload == settings.enableUpload &&
                now.torrentProfile == settings.torrentProfile && now.cacheSize == settings.cacheSize
        }
    }

    private fun nextDownloadId(nowEpochMs: Long): String {
        nextDownloadOrdinal += 1L
        return buildString {
            append(nowEpochMs.toString(36))
            append('_')
            append(nextDownloadOrdinal.toString(36))
        }
    }

    private fun normalizeCompletedLocalFileUri(item: DownloadItem): DownloadItem {
        if (item.status != DownloadStatus.Completed) return item
        val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
            localFileUri = item.localFileUri.takeIf { item.torrentSource == null },
            destinationFileName = item.fileName,
        ) ?: return item
        return if (resolvedUri != item.localFileUri) {
            item.copy(localFileUri = resolvedUri)
        } else {
            item
        }
    }

    private fun DownloadItem.hasPlayableLocalFile(): Boolean =
        status == DownloadStatus.Completed &&
            DownloadsPlatformDownloader.resolveLocalFileUri(
                localFileUri = localFileUri.takeIf { torrentSource == null },
                destinationFileName = fileName,
            ) != null
}

@Serializable
private data class StoredDownloadsPayload(
    val items: List<DownloadItem> = emptyList(),
)

private object DownloadsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decodeItems(payload: String): List<DownloadItem> =
        runCatching {
            json.decodeFromString<StoredDownloadsPayload>(payload).items
        }.getOrDefault(emptyList())

    fun encodeItems(items: Collection<DownloadItem>): String =
        json.encodeToString(
            StoredDownloadsPayload(
                items = items.toList(),
            ),
        )
}

private fun sanitizeRequestHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (
                normalizedKey.isBlank() ||
                normalizedValue.isBlank() ||
                normalizedKey.equals("Accept-Encoding", ignoreCase = true) ||
                normalizedKey.equals("Range", ignoreCase = true)
            ) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

private fun sanitizeResponseHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (normalizedKey.isBlank() || normalizedValue.isBlank()) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

private fun buildLogicalKey(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
): String = if (seasonNumber != null && episodeNumber != null) {
    "${parentMetaId.trim()}|$seasonNumber|$episodeNumber"
} else {
    "${parentMetaId.trim()}|movie"
}

private fun buildFileName(
    title: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    fallbackTitle: String,
    sourceUrl: String,
    sourceFileName: String?,
    downloadId: String,
): String {
    val baseTitle = if (seasonNumber != null && episodeNumber != null) {
        buildString {
            append(title)
            append(" S")
            append(seasonNumber.toString().padStart(2, '0'))
            append('E')
            append(episodeNumber.toString().padStart(2, '0'))
            if (!episodeTitle.isNullOrBlank()) {
                append(' ')
                append(episodeTitle)
            }
        }
    } else {
        title.ifBlank { fallbackTitle }
    }

    val extension = downloadFileExtension(sourceUrl, sourceFileName)
    return buildString {
        append(baseTitle.sanitizeFileName().ifBlank { "download" }.take(92))
        append('_')
        append(downloadId)
        append('.')
        append(extension)
    }
}

private fun String.sanitizeFileName(): String =
    trim().replace(Regex("[^A-Za-z0-9._ -]"), "_")

internal fun downloadFileExtension(sourceUrl: String, sourceFileName: String?): String {
    val urlPath = sourceUrl.substringBefore('?').substringBefore('#')
        .substringAfter("://", missingDelimiterValue = "")
        .substringAfter('/', missingDelimiterValue = "")
    return urlPath.substringAfterLast('/').downloadExtensionOrNull()
        ?: sourceFileName?.substringAfterLast('/')?.substringAfterLast('\\')?.downloadExtensionOrNull()
        ?: "mp4"
}

private fun String.downloadExtensionOrNull(): String? {
    val suffix = substringAfterLast('.', missingDelimiterValue = "").lowercase().trim()
    return suffix.takeIf {
        it.length in 2..5 && it.all { char -> char in 'a'..'z' || char in '0'..'9' } &&
            it !in setOf("m3u8", "mpd", "torrent")
    }
}

private fun String.isSupportedDownloadUrl(): Boolean {
    val normalized = trim().lowercase()
    if (normalized.startsWith("magnet:")) return false
    if (normalized.endsWith(".m3u8") || normalized.contains(".m3u8?")) return false
    if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
    if (normalized.endsWith(".torrent") || normalized.contains(".torrent?")) return false
    return normalized.startsWith("http://") || normalized.startsWith("https://")
}
