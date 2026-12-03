package com.nuvio.app.features.anilist

import com.nuvio.app.features.tracking.TrackingMediaReference
import com.nuvio.app.features.tracking.TrackingMutationResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingRatingProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

internal class AniListRatingsProvider(
    private val sync: AniListSyncRepository,
    private val writes: AniListTrackingWrites,
) : TrackingRatingProvider {
    override val providerId = TrackingProviderId.ANILIST
    override val changes: Flow<Any?>
        get() = sync.projectionState

    override fun supports(media: TrackingMediaReference): Boolean {
        if (media.episode != null) return false
        val ids = media.ids
        return ids.anilist != null || ids.mal != null || ids.kitsu != null || ids.anidb != null ||
            exactEntryId(media, sync.currentProjection()) != null
    }

    override fun rating(media: TrackingMediaReference): Double? {
        if (!supports(media)) return null
        val projection = sync.currentProjection()
        val mediaId = exactEntryId(media, projection) ?: return null
        return projection.entryByMediaId[mediaId]?.score
            ?.takeIf { it > 0.0 }
            ?.let { (it / 10.0).coerceIn(1.0, 10.0) }
    }

    override suspend fun rate(
        profileId: Int,
        media: TrackingMediaReference,
        rating: Int?,
    ): TrackingMutationResult {
        if (!supports(media)) return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        require(rating == null || rating in 1..10)
        val scope = sync.currentScope()
        if (scope.profileId != profileId) throw CancellationException("AniList profile changed")
        val projection = sync.currentProjection()
        val mediaId = exactEntryId(media, projection) ?: writes.resolve(media)?.mediaId
            ?: return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        return try {
            writes.setScore(scope, mediaId, (rating ?: 0) * 10)
            TrackingMutationResult(attemptedCount = 1)
        } catch (error: AniListNotFoundException) {
            TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        }
    }

    private fun exactEntryId(media: TrackingMediaReference, projection: AniListProjection): Long? {
        val ids = media.ids
        ids.anilist?.let { return it }
        val keys = listOfNotNull(
            ids.mal?.let { "mal:$it" },
            ids.kitsu?.let { "kitsu:$it" },
            ids.anidb?.let { "anidb:$it" },
        )
        if (keys.isNotEmpty()) {
            return keys.firstNotNullOfOrNull { key -> projection.franchiseMediaIds(key).singleOrNull() }
        }
        return listOfNotNull(media.catalog?.contentId, ids.imdb)
            .firstNotNullOfOrNull { key -> projection.franchiseMediaIds(key).singleOrNull() }
    }
}
