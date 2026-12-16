package com.nuvio.app.features.simkl

import com.nuvio.app.features.tracking.TrackingMediaReference
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/** An episode that is about to play, held while the user decides whether it opens a run. */
data class RewatchQuestion(val media: TrackingMediaReference, val instance: Long = 0L)

/**
 * Holds what the user said about recording rewatches, asked before the playbacks they are about.
 *
 * The answer is what [SimklRewatchMode.SEMI_AUTOMATIC] writes from at the end of a playback, so it
 * has to outlive both the question and the playback: a yes for a series covers its episodes until
 * the account runs a session for it, and a no keeps the series quiet for the rest of the app run.
 * Only that series-level answer is kept, nothing reaches the disk, and the next app run asks
 * against what the account holds at that point.
 *
 * The state exists because a question is not a write: nothing is sent until the playback ends and
 * Simkl accepts the scrobble, and a question left unanswered records nothing.
 *
 * An `object` with its own lifetime, so a pending answer survives the popup that asked for it.
 */
object SimklRewatchConsentRepository {
    /**
     * The answers are written from the UI and read from the scrobbler on a background thread, so
     * every access goes through this lock and the series keys are kept as sets: a decision about
     * one series must not forget the previous one.
     */
    private val lock = SynchronizedObject()
    private var nextQuestionInstance = 0L
    private var questionCurrent: () -> Boolean = { false }
    private var questionOrigin: SimklMutationOrigin? = null
    private data class ConsentKey(val origin: SimklMutationOrigin, val series: String)

    /**
     * The series the user said yes to, until the account holds a session for it.
     *
     * The yes opens the run the user was asked about, not every run of the series: once a session
     * is seen the answer is released, and a later run asks again.
     */
    private val grantedSeriesKeys = mutableSetOf<ConsentKey>()

    /** The series the user said no to, for the rest of the app run. */
    private val declinedSeriesKeys = mutableSetOf<ConsentKey>()

    /** The series the user dismissed the question for, until the playback that raised it ends. */
    private val dismissedSeriesKeys = mutableSetOf<ConsentKey>()

    private val _question = MutableStateFlow<RewatchQuestion?>(null)
    val question: StateFlow<RewatchQuestion?> = _question.asStateFlow()

    private val _questionShown = MutableStateFlow(false)
    val questionShown: StateFlow<Boolean> = _questionShown.asStateFlow()

    fun markQuestionShown(expected: RewatchQuestion) = synchronized(lock) {
        if (_question.value == expected && questionCurrent()) _questionShown.value = true
    }

    /**
     * Raises the question for a playback that is about to start, unless the user has already said
     * something about this series: an answer of either kind stands for the whole app run, so the
     * same series is never asked about twice.
     */
    internal fun ask(media: TrackingMediaReference, origin: SimklMutationOrigin) {
        openQuestion(media, origin) { SimklSyncRepository.isMutationOriginCurrent(origin) }
    }

    private fun openQuestion(
        media: TrackingMediaReference,
        origin: SimklMutationOrigin,
        isCurrent: () -> Boolean,
    ): RewatchQuestion? = synchronized(lock) {
        if (!SimklSyncRepository.isMutationOriginCurrent(origin) || !isCurrent()) return@synchronized null
        val seriesKey = ConsentKey(origin, media.seriesKey())
        if (seriesKey in grantedSeriesKeys || seriesKey in declinedSeriesKeys || seriesKey in dismissedSeriesKeys) {
            return@synchronized null
        }
        val existing = _question.value
        if (existing?.media?.seriesKey() == seriesKey.series && questionOrigin == origin && questionCurrent()) return@synchronized existing
        _questionShown.value = false
        questionOrigin = origin
        questionCurrent = { SimklSyncRepository.isMutationOriginCurrent(origin) && isCurrent() }
        RewatchQuestion(media, ++nextQuestionInstance).also { _question.value = it }
    }

    internal suspend fun askAndAwait(
        media: TrackingMediaReference,
        origin: SimklMutationOrigin,
        timeoutMs: Long = 10_000L,
        isCurrent: () -> Boolean,
    ) {
        val open = openQuestion(media, origin, isCurrent) ?: return
        try {
            val shown = withTimeoutOrNull(timeoutMs) {
                merge(
                    questionShown.filter { it && _question.value == open }.map { true },
                    question.filter { it != open }.map { false },
                ).first()
            }
            when (shown) {
                true -> question.first { it != open }
                false -> Unit
                null -> dismiss(open)
            }
        } finally {
            synchronized(lock) {
                if (_question.value == open) {
                    _question.value = null
                    _questionShown.value = false
                    questionOrigin = null
                    questionCurrent = { false }
                }
            }
        }
    }

    /** The user said yes: the series may be written into a run until the account has one. */
    fun grant(expected: RewatchQuestion) = synchronized(lock) {
        if (_question.value != expected) return@synchronized
        if (!questionCurrent()) {
            _question.value = null
            _questionShown.value = false
            return@synchronized
        }
        val origin = questionOrigin ?: return@synchronized
        grantedSeriesKeys += ConsentKey(origin, expected.media.seriesKey())
        _question.value = null
        _questionShown.value = false
    }

    /** The user said no: the series stays out of the account for the rest of this app run. */
    fun decline(expected: RewatchQuestion) = synchronized(lock) {
        if (_question.value != expected) return@synchronized
        if (!questionCurrent()) {
            _question.value = null
            _questionShown.value = false
            return@synchronized
        }
        val origin = questionOrigin ?: return@synchronized
        declinedSeriesKeys += ConsentKey(origin, expected.media.seriesKey())
        _question.value = null
        _questionShown.value = false
    }

    /**
     * Drops a question that was never answered. The dismissal is remembered for the playback that
     * raised it, so a pause and its resume do not ask again; it is cleared when that playback stops.
     */
    fun dismiss(expected: RewatchQuestion) = synchronized(lock) {
        if (_question.value != expected) return@synchronized
        if (!questionCurrent()) {
            _question.value = null
            _questionShown.value = false
            return@synchronized
        }
        val origin = questionOrigin ?: return@synchronized
        dismissedSeriesKeys += ConsentKey(origin, expected.media.seriesKey())
        _question.value = null
        _questionShown.value = false
    }

    /** The playback that raised the dismissed question has ended, so the series may ask again. */
    internal fun clearDismissal(media: TrackingMediaReference, origin: SimklMutationOrigin) {
        synchronized(lock) {
            if (SimklSyncRepository.isMutationOriginCurrent(origin)) dismissedSeriesKeys -= ConsentKey(origin, media.seriesKey())
        }
    }

    /** True when a yes of this app run covers the media's series and no session has replaced it. */
    internal fun grantedFor(media: TrackingMediaReference, origin: SimklMutationOrigin): Boolean = synchronized(lock) {
        SimklSyncRepository.isMutationOriginCurrent(origin) && ConsentKey(origin, media.seriesKey()) in grantedSeriesKeys
    }

    /**
     * The account runs this series now, so the answer has done its job and is released: the next
     * run of the series asks again.
     */
    internal fun releaseGrant(media: TrackingMediaReference, origin: SimklMutationOrigin) {
        synchronized(lock) {
            if (SimklSyncRepository.isMutationOriginCurrent(origin)) grantedSeriesKeys -= ConsentKey(origin, media.seriesKey())
        }
    }

    /**
     * Forgets every answer and closes an open question, for the profile that gave them.
     *
     * The answers are per series and per app run, so they belong to the account that answered: a
     * profile change starts from nothing, the same way the next app run does.
     */
    fun clear() = synchronized(lock) {
        questionCurrent = { false }
        questionOrigin = null
        grantedSeriesKeys.clear()
        declinedSeriesKeys.clear()
        dismissedSeriesKeys.clear()
        _question.value = null
        _questionShown.value = false
    }

    /**
     * The series a reference belongs to, whatever episode it carries. An answer is about the series,
     * because the run it opens covers the episodes that follow the one that was asked about.
     */
    private fun TrackingMediaReference.seriesKey(): String = copy(episode = null).stableKey
}
