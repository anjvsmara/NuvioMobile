package com.nuvio.app.features.home

import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.simkl.SimklSyncRepository
import com.nuvio.app.features.simkl.SimklMutationOrigin
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.simkl.SimklRewatchMode
import com.nuvio.app.features.simkl.isSimklRewatchPlanEligible
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.tracking.RewatchRunPosition
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class RewatchPresentationScope(
    val origin: SimklMutationOrigin,
    val cacheGeneration: Int,
)

internal data class OptimisticRewatchRuns(
    val owner: RewatchPresentationScope? = null,
    val runs: Map<String, RewatchRunPosition> = emptyMap(),
) {
    fun forScope(scope: RewatchPresentationScope): Map<String, RewatchRunPosition> =
        if (owner == scope) runs else emptyMap()
}

/**
 * Runs advanced locally by a Continue Watching mark, kept over the account read until the read
 * reports the same or a later episode. The classic mark is held by the provider's optimistic
 * progress; a rewatch has no such provider row, so the run itself is advanced here.
 */
internal object ContinueWatchingRewatchMarks {
    private val _state = MutableStateFlow(OptimisticRewatchRuns())
    val state: StateFlow<OptimisticRewatchRuns> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun captureScope(profileId: Int): RewatchPresentationScope? {
        if (!canPresentRewatch()) return null
        val origin = SimklSyncRepository.captureMutationOrigin(profileId) ?: return null
        val scope = RewatchPresentationScope(origin, ContinueWatchingEnrichmentCache.generation.value)
        return scope.takeIf(::isCurrent)
    }

    private fun canPresentRewatch(): Boolean =
        WatchProgressRepository.uiState.value.source == WatchProgressSource.SIMKL &&
            TrackingSettingsRepository.uiState.value.simklRewatchMode != SimklRewatchMode.OFF &&
            isSimklRewatchPlanEligible(SimklAuthRepository.uiState.value.accountType) &&
            SimklAuthRepository.bookmarkSession.value?.let {
                SimklAuthRepository.isBookmarkSessionCurrent(it)
            } == true &&
            SimklSyncRepository.state.value.hasLoaded

    fun isCurrent(owner: RewatchPresentationScope): Boolean =
        owner.cacheGeneration == ContinueWatchingEnrichmentCache.generation.value &&
            SimklSyncRepository.isMutationOriginCurrent(owner.origin) &&
            canPresentRewatch()

    fun rowRuns(
        accountRuns: List<RewatchRunPosition>,
        optimistic: OptimisticRewatchRuns = _state.value,
    ): List<RewatchRunPosition> {
        if (!canPresentRewatch()) return emptyList()
        val owner = optimistic.owner ?: return accountRuns
        if (!isCurrent(owner)) return accountRuns
        return mergeOptimisticRewatchRuns(accountRuns, optimistic.forScope(owner))
    }

    fun recordMark(item: ContinueWatchingItem, owner: RewatchPresentationScope) {
        if (!isCurrent(owner)) return
        val optimisticRun = optimisticRewatchRunFor(
            item = item,
            accountRuns = SimklSyncRepository.state.value.snapshot.rewatchRuns,
            optimisticRuns = _state.value.forScope(owner),
            nowEpochMs = WatchProgressClock.nowEpochMs(),
        ) ?: return
        _state.update { current ->
            if (!isCurrent(owner)) current else
                OptimisticRewatchRuns(owner, current.forScope(owner) + (optimisticRun.contentId to optimisticRun))
        }
        scope.launch {
            withTimeoutOrNull(OPTIMISTIC_RUN_HOLD_MS) {
                SimklSyncRepository.state.first { state ->
                    !isCurrent(owner) || accountCaughtUpWithOptimisticRun(state.snapshot.rewatchRuns, optimisticRun)
                }
            }
            _state.update { current ->
                if (current.owner == owner && current.runs[optimisticRun.contentId] == optimisticRun) {
                    current.copy(runs = current.runs - optimisticRun.contentId)
                } else current
            }
        }
    }

    fun forgetRun(owner: RewatchPresentationScope, contentId: String) {
        _state.update { current ->
            if (current.owner == owner) current.copy(runs = current.runs - contentId) else current
        }
    }

    private const val OPTIMISTIC_RUN_HOLD_MS = 30_000L
}

/**
 * The run position a Continue Watching mark asks for, before the account read sees it.
 *
 * Only the card the run itself offered may advance the run. A flat anime session has no season, so
 * its next step is the next number.
 */
internal fun optimisticRewatchRunFor(
    item: ContinueWatchingItem,
    accountRuns: List<RewatchRunPosition>,
    optimisticRuns: Map<String, RewatchRunPosition>,
    nowEpochMs: Long,
): RewatchRunPosition? {
    val accountRun = accountRuns.firstOrNull { candidate -> candidate.matches(item.parentMetaId) } ?: return null
    val run = optimisticRuns[accountRun.contentId]
        ?.takeIf { optimistic -> optimistic.isAtOrPast(accountRun) }
        ?: accountRun
    val markedSeason = item.seasonNumber
    val markedEpisode = item.episodeNumber ?: return null
    if (item.isNextUp) {
        if (item.nextUpSeedSeasonNumber != run.seasonNumber || item.nextUpSeedEpisodeNumber != run.episodeNumber) {
            return null
        }
    } else {
        if (markedSeason == null) return null
        if (markedSeason != run.seasonNumber) return null
        if (markedEpisode != run.episodeNumber && markedEpisode != run.episodeNumber + 1) return null
    }
    val advancedSeason = if (run.seasonNumber == 0) 0 else markedSeason ?: run.seasonNumber
    val advancedEpisode = if (run.seasonNumber == 0) run.episodeNumber + 1 else markedEpisode
    return run.copy(
        seasonNumber = advancedSeason,
        episodeNumber = advancedEpisode,
        markedAtEpochMs = nowEpochMs,
    )
}

/**
 * Replaces the account runs with the optimistic ones a Continue Watching mark just advanced.
 *
 * The optimistic entry is keyed by the run's own content id, which is what the row matches. It is
 * kept until the account read reports the same or a later episode, so a stale read cannot pull the
 * row back below the mark the user just made.
 */
internal fun mergeOptimisticRewatchRuns(
    accountRuns: List<RewatchRunPosition>,
    optimisticRuns: Map<String, RewatchRunPosition>,
): List<RewatchRunPosition> {
    if (optimisticRuns.isEmpty()) return accountRuns
    val accountIds = accountRuns.mapTo(mutableSetOf()) { run -> run.contentId }
    return (
        accountRuns.map { run -> optimisticRuns[run.contentId] ?: run } +
            optimisticRuns.values.filter { run -> run.contentId !in accountIds }
        ).sortedByDescending { run -> run.markedAtEpochMs }
}

/**
 * Whether the account caught up with a run a Continue Watching mark advanced, so the optimistic
 * entry can go.
 *
 * The account's run of the series has reached the marked episode or moved past it, in the
 * catalogue's order across seasons, or the account runs the series no more. Both happen when the
 * mark completes a session: Simkl reports a session that covers every episode of its item as
 * completed, and the series then runs on another season's session or not at all.
 */
internal fun accountCaughtUpWithOptimisticRun(
    accountRuns: List<RewatchRunPosition>,
    optimistic: RewatchRunPosition,
): Boolean {
    val run = accountRuns.firstOrNull { candidate -> candidate.matches(optimistic.contentId) } ?: return true
    return run.isAtOrPast(optimistic)
}

/**
 * Whether this run stands at [other]'s episode or after it, in the catalogue's order across seasons.
 * An episode number alone says nothing once the runs sit in different seasons.
 */
internal fun RewatchRunPosition.isAtOrPast(other: RewatchRunPosition): Boolean =
    compareValuesBy(
        this,
        other,
        RewatchRunPosition::seasonNumber,
        RewatchRunPosition::episodeNumber,
    ) >= 0

/**
 * The runs whose card is the one on screen: the row seeds the series at the run's own position.
 *
 * A run older than the canonical watch leaves the canonical card on screen, and a dismissal of that
 * card has to hold.
 */
internal fun runsLeadingTheirSeries(
    candidates: List<CompletedSeriesCandidate>,
    runs: List<RewatchRunPosition>,
): List<RewatchRunPosition> = runs.filter { run ->
    candidates.any { candidate ->
        run.matches(candidate.content.id) &&
            candidate.seasonNumber == run.seasonNumber &&
            candidate.episodeNumber == run.episodeNumber
    }
}

/**
 * Whether a Next Up card stands for the rewatch run of its series. The run moves the card's seed
 * onto its own position, so a card seeded anywhere else is the canonical card.
 */
internal fun isRewatchRunCard(
    runs: List<RewatchRunPosition>,
    contentId: String,
    seedSeason: Int?,
    seedEpisode: Int?,
): Boolean {
    val run = runs.firstOrNull { candidate -> candidate.matches(contentId) } ?: return false
    return run.seasonNumber == seedSeason && run.episodeNumber == seedEpisode
}
