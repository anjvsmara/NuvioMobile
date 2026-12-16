package com.nuvio.app.features.anilist

import com.nuvio.app.features.tracking.TrackingHistoryItem
import com.nuvio.app.features.tracking.TrackingHistoryWriter
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.tracking.TrackingListWriter
import com.nuvio.app.features.tracking.TrackingMediaKind
import com.nuvio.app.features.tracking.TrackingMediaReference
import com.nuvio.app.features.tracking.TrackingMutationResolution
import com.nuvio.app.features.tracking.TrackingMutationResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingScrobbleAction
import com.nuvio.app.features.tracking.TrackingScrobbleEvent
import com.nuvio.app.features.tracking.TrackingScrobbler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AniListTrackingWrites internal constructor(
    private val sync: AniListSyncRepository,
    private val api: AniListApiClient,
    private val resolver: AniListIdResolver,
) : TrackingScrobbler, TrackingHistoryWriter, TrackingListWriter {
    override val providerId = TrackingProviderId.ANILIST
    // Preserve completion delivery when playback resumed above the tracking bar.
    override val acceptsSessionlessScrobbles: Boolean = true
    private val writeLock = Mutex()
    private var retryScope: AniListAuthScope? = null
    private var retryAfterEpochMs = 0L

    private fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    override suspend fun scrobble(profileId: Int, action: TrackingScrobbleAction, event: TrackingScrobbleEvent) {
        if (action != TrackingScrobbleAction.STOP || event.admission?.invoke() == false) return
        if (!event.progressPercent.isFinite() || event.progressPercent < COMPLETION_THRESHOLD_PERCENT) return
        val scope = scope(profileId)
        if (event.admission?.invoke() == false) return
        val reference = event.media
        // Non-anime items may be mirrored to all trackers. Do not queue unrelated
        // movies/shows unless the resolver actually identifies an AniList entry.
        if (reference.kind != TrackingMediaKind.MOVIE && !reference.catalog?.contentType.equals("movie", true) && (reference.episode?.number ?: 0) <= 0 &&
            parseAniListAnimeVideoId(reference.catalog?.videoId)?.episode == null) return
        val queuedAt = nowMs()
        writeLock.withLock {
            if (event.admission?.invoke() == false) return@withLock
            val knownTarget = if (reference.kind == TrackingMediaKind.ANIME) null else resolve(reference) ?: return@withLock
            if (event.admission?.invoke() == false) return@withLock
            val viewerId = sync.pendingOwner(scope)
            if (event.admission?.invoke() == false) return@withLock
            val projection = sync.currentProjection()
            val candidates = reference.catalog?.contentId?.let(projection::franchiseMediaIds).orEmpty()
            val knownId = knownTarget?.mediaId ?: reference.ids.anilist ?: candidates.singleOrNull()
            val known = knownId?.let(projection.entryByMediaId::get)
            val pending = AniListPendingCompletion(reference.copy(posterUrl = null), queuedAt, knownId, known?.id, known?.effectiveProgress(), known?.updatedAt, known?.status)
            sync.mutate(scope) { snapshot ->
                if (event.admission?.invoke() == false) return@mutate snapshot to Unit
                check(snapshot.viewerId == 0L || snapshot.viewerId == viewerId) { "AniList viewer changed" }
                val existing = snapshot.pendingCompletions
                val next = if (existing.any { it.key == pending.key }) existing else existing + pending
                snapshot.copy(viewerId = viewerId, pendingCompletions = next) to Unit
            }
            if (event.admission?.invoke() != false) drainPendingLocked(scope, immediate = true)
        }
    }

    internal suspend fun retryPending(scope: AniListAuthScope) {
        if (sync.currentSnapshot()?.pendingCompletions.isNullOrEmpty()) return
        if (!writeLock.tryLock()) return
        try {
            drainPendingLocked(scope, immediate = false)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Read refresh remains usable even if the queued mutation failed.
        } finally {
            writeLock.unlock()
        }
    }

    private suspend fun drainPendingLocked(scope: AniListAuthScope, immediate: Boolean) {
        if (sync.currentScope() != scope) return
        val now = nowMs()
        if (retryScope != scope) {
            retryScope = scope
            retryAfterEpochMs = 0L
        }
        if (now < retryAfterEpochMs) return
        retryAfterEpochMs = now + if (immediate) 5_000L else 60_000L
        try {
            val snapshot = sync.currentSnapshot() ?: return
            if (snapshot.pendingCompletions.isEmpty()) return
            if (snapshot.viewerId <= 0 || snapshot.viewerId != sync.pendingOwner(scope)) return
            // Resolve a bounded batch, then coalesce completions for the same
            // AniList media only after identity resolution.
            val batch = snapshot.pendingCompletions.take(20)
            val attempted = batch.mapTo(mutableSetOf()) { it.key }
            val resolved = batch.mapNotNull { pending ->
                val target = resolve(pending.reference) ?: return@mapNotNull null
                pending to target
            }
            // Move attempted items to the tail so unresolved mappings cannot starve other titles.
            if (snapshot.pendingCompletions.size > batch.size) sync.mutate(scope) { latest ->
                latest.copy(pendingCompletions = latest.pendingCompletions.sortedBy { it.key in attempted }) to Unit
            }
            for ((mediaId, group) in resolved.groupBy { it.second.mediaId }) {
                if (sync.currentScope() != scope) return
                val (media, current) = api.mediaById(scope, mediaId) ?: continue
                if (media.id != mediaId) continue
                val barrier = sync.currentSnapshot()?.manualWriteBarriers?.get(mediaId)
                val decisions = group.map { (pending, target) ->
                    val total = media.totalEpisodeCount()
                    val episode = target.episode.takeIf { total <= 0 || it <= total } ?: 0
                    Triple(pending, episode, pendingCompletionDecision(pending, mediaId, episode, current, barrier))
                }
                val highest = decisions.filter { it.third == PendingCompletionDecision.SEND }.maxOfOrNull { it.second }
                val saved = highest?.let { writeProgress(scope, media, current, it) }
                // Only acknowledge after successful write/read or a detected
                // conflict. A thrown network error leaves every intent durable.
                val done = decisions.mapTo(mutableSetOf()) { it.first.key }
                sync.mutate(scope) { latest ->
                    latest.copy(pendingCompletions = latest.pendingCompletions.filterNot { it.key in done }.map { remaining ->
                        if (saved != null && remaining.knownMediaId == mediaId && remaining.knownEntryId == current?.id &&
                            (remaining.knownProgress ?: 0) <= (current?.effectiveProgress() ?: 0)) {
                            remaining.copy(knownEntryId = saved.id, knownProgress = saved.effectiveProgress(), knownUpdatedAt = saved.updatedAt, knownStatus = saved.status)
                        } else remaining
                    }) to Unit
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            retryAfterEpochMs = maxOf(nowMs() + 60_000L, (error as? AniListApiException)?.retryAtEpochMs ?: 0L)
            throw error
        }
    }

    private suspend fun cancelOlderPending(scope: AniListAuthScope, mediaId: Long) {
        val barrier = nowMs()
        val viewerId = sync.pendingOwner(scope)
        sync.mutate(scope) { snapshot ->
            check(snapshot.viewerId == 0L || snapshot.viewerId == viewerId) { "AniList viewer changed" }
            snapshot.copy(
                viewerId = viewerId,
                pendingCompletions = snapshot.pendingCompletions.filterNot { it.knownMediaId == mediaId && it.queuedAtEpochMs <= barrier },
                manualWriteBarriers = snapshot.manualWriteBarriers + (mediaId to barrier),
            ) to Unit
        }
    }

    override suspend fun addToHistory(profileId: Int, items: Collection<TrackingHistoryItem>): TrackingMutationResult {
        val scope = scope(profileId)
        val targets = mutableMapOf<Long, Int>()
        var notFound = 0
        items.forEach { item ->
            val target = resolve(item.media)
            if (target == null) {
                notFound += 1
            } else {
                targets[target.mediaId] = maxOf(targets[target.mediaId] ?: 0, target.episode)
            }
        }
        writeLock.withLock {
            targets.forEach { (mediaId, episode) ->
                updateProgress(scope, mediaId, episode, onlyIfGreater = true)
            }
        }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound)
    }

    override suspend fun removeFromHistory(
        profileId: Int,
        items: Collection<TrackingMediaReference>,
    ): TrackingMutationResult {
        val scope = scope(profileId)
        val targets = mutableMapOf<Long, Int>()
        var notFound = 0
        items.forEach { media ->
            val target = resolve(media)
            if (target == null) {
                notFound += 1
            } else {
                targets[target.mediaId] = minOf(targets[target.mediaId] ?: Int.MAX_VALUE, target.episode)
            }
        }
        writeLock.withLock {
            targets.forEach { (mediaId, episode) ->
                cancelOlderPending(scope, mediaId)
                val (media, current) = currentEntry(scope, mediaId) ?: return@forEach
                current ?: return@forEach
                val progress = current.effectiveProgress()
                if (progress < episode) return@forEach
                val nextProgress = (episode - 1).coerceAtLeast(0)
                val nextStatus = when {
                    current.status == AniListListStatus.COMPLETED && nextProgress > 0 -> AniListListStatus.CURRENT
                    current.status == AniListListStatus.COMPLETED -> AniListListStatus.PLANNING
                    else -> current.status
                }
                val bookmarkReceipt = sync.bookmarkEvidence.value
                val saved = api.saveEntry(scope, mediaId, status = nextStatus, progress = nextProgress)
                sync.applyEntry(scope, saved, media, bookmarkReceipt)
            }
        }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound)
    }

    override suspend fun moveToList(
        profileId: Int,
        items: Collection<TrackingMediaReference>,
        destination: TrackingListStatus,
    ): TrackingMutationResult {
        val scope = scope(profileId)
        var notFound = 0
        val resolutions = mutableListOf<TrackingMutationResolution>()
        writeLock.withLock {
            items.forEach { media ->
                val target = resolve(media)
                if (target == null) {
                    notFound += 1
                    return@forEach
                }
                setStatusLocked(scope, target.mediaId, aniListStatusFor(destination))
                resolutions += TrackingMutationResolution(listStatus = destination, mediaKind = TrackingMediaKind.ANIME)
            }
        }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound, resolutions = resolutions)
    }

    override suspend fun removeFromList(
        profileId: Int,
        items: Collection<TrackingMediaReference>,
    ): TrackingMutationResult {
        val scope = scope(profileId)
        var notFound = 0
        writeLock.withLock {
            items.forEach { media ->
                val target = resolve(media)
                if (target == null) {
                    notFound += 1
                    return@forEach
                }
                deleteEntryLocked(scope, target.mediaId)
            }
        }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound)
    }

    internal suspend fun setStatus(scope: AniListAuthScope, mediaId: Long, status: String) = writeLock.withLock {
        setStatusLocked(scope, mediaId, status)
    }

    private suspend fun setStatusLocked(scope: AniListAuthScope, mediaId: Long, status: String) {
        cancelOlderPending(scope, mediaId)
        val (media, current) = currentEntry(scope, mediaId) ?: throw AniListNotFoundException("AniList media not found")
        val total = media.totalEpisodeCount()
        val progress = when {
            status == AniListListStatus.COMPLETED && total > 0 -> total
            else -> null
        }
        if (current?.status == status && progress == null) return
        val bookmarkReceipt = sync.bookmarkEvidence.value
        val saved = api.saveEntry(scope, mediaId, status = status, progress = progress)
        sync.applyEntry(scope, saved, media, bookmarkReceipt)
    }

    internal suspend fun deleteEntry(scope: AniListAuthScope, mediaId: Long) = writeLock.withLock {
        deleteEntryLocked(scope, mediaId)
    }

    private suspend fun deleteEntryLocked(scope: AniListAuthScope, mediaId: Long) {
        cancelOlderPending(scope, mediaId)
        val (_, current) = currentEntry(scope, mediaId) ?: return
        current ?: return
        val bookmarkReceipt = sync.bookmarkEvidence.value
        val deleted = api.deleteEntry(scope, current.id)
        sync.removeEntry(scope, mediaId, bookmarkReceipt.takeIf { deleted })
    }

    internal suspend fun setScore(scope: AniListAuthScope, mediaId: Long, scoreRaw: Int) {
        writeLock.withLock {
            val (media, current) = currentEntry(scope, mediaId) ?: throw AniListNotFoundException("AniList media not found")
            if (current == null && scoreRaw <= 0) return
            val bookmarkReceipt = sync.bookmarkEvidence.value
            val saved = api.saveEntry(
                scope,
                mediaId,
                status = if (current == null) AniListListStatus.COMPLETED else null,
                progress = if (current == null && media.totalEpisodeCount() > 0) media.totalEpisodeCount() else null,
                scoreRaw = scoreRaw,
            )
            sync.applyEntry(scope, saved, media, bookmarkReceipt)
        }
    }

    internal suspend fun resolve(media: TrackingMediaReference): AniListTarget? = try {
        resolver.resolve(media, sync.currentSnapshot())
    } catch (error: CancellationException) {
        throw error
    } catch (error: AniListAuthException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun updateProgress(scope: AniListAuthScope, mediaId: Long, episode: Int, onlyIfGreater: Boolean) {
        val (media, current) = currentEntry(scope, mediaId) ?: return
        if (media.id != mediaId || episode <= 0) return
        val total = media.totalEpisodeCount()
        val progress = if (total > 0) episode.coerceAtMost(total) else episode
        if (onlyIfGreater && (current?.effectiveProgress() ?: 0) >= progress) return
        writeProgress(scope, media, current, progress)
    }

    private suspend fun writeProgress(scope: AniListAuthScope, media: AniListMedia, current: AniListEntry?, progress: Int): AniListEntry? {
        if (progress <= 0 || (current?.effectiveProgress() ?: 0) >= progress) return current
        val total = media.totalEpisodeCount()
        var status = AniListListStatus.CURRENT
        if (current?.status == AniListListStatus.REPEATING) status = AniListListStatus.REPEATING
        if (total > 0 && progress >= total) status = AniListListStatus.COMPLETED
        val bookmarkReceipt = sync.bookmarkEvidence.value
        val saved = api.saveEntry(scope, media.id, status = status, progress = progress)
        if (saved.progress < progress) throw AniListApiException(200, message = "AniList did not confirm progress")
        sync.applyEntry(scope, saved, media, bookmarkReceipt)
        return saved.copy(media = media)
    }

    private suspend fun currentEntry(scope: AniListAuthScope, mediaId: Long): Pair<AniListMedia, AniListEntry?>? =
        api.mediaById(scope, mediaId)

    private fun scope(profileId: Int): AniListAuthScope = sync.currentScope().also {
        if (it.profileId != profileId) throw CancellationException("AniList profile changed")
    }

    companion object {
        const val COMPLETION_THRESHOLD_PERCENT = 80.0
    }
}
