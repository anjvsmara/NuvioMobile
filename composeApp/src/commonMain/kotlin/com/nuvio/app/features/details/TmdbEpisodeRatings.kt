package com.nuvio.app.features.details

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.library.LibraryClock
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.buildTmdbUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json

// Official TMDB season endpoint. Never label these scores as IMDb scores.
internal object TmdbEpisodeRatings {
    private data class Entry(val expires: Long, val episodes: List<ExternalEpisodeRating>)
    private val mutex = Mutex()
    private val cache = linkedMapOf<Int, Entry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val permits = Semaphore(3)

    suspend fun get(tmdbId: Int, addonEpisodes: List<AddonEpisodeAirDate>): Map<Pair<Int, Int>, Double> {
        val key = TmdbSettingsRepository.effectiveApiKey().takeIf { it.isNotBlank() } ?: return emptyMap()
        val now = LibraryClock.nowEpochMs()
        val cached = mutex.withLock { cache[tmdbId]?.takeIf { it.expires > now }?.episodes }
        val episodes = cached ?: fetchAll(tmdbId, key).also { result ->
            if (result.isNotEmpty()) mutex.withLock {
                cache[tmdbId] = Entry(LibraryClock.nowEpochMs() + 30L * 60L * 1000L, result)
                while (cache.size > 64) cache.remove(cache.keys.first())
            }
        }
        return alignTmdbEpisodeRatings(addonEpisodes, episodes)
    }

    private suspend fun fetchAll(id: Int, key: String): List<ExternalEpisodeRating> = coroutineScope {
        val seasons = request<TmdbRatingShow>("tv/$id", key)?.seasons.orEmpty()
            .mapNotNull { it.season }.distinct()
        seasons.map { season ->
            async {
                permits.withPermit {
                    request<TmdbRatingSeason>("tv/$id/season/$season", key)?.episodes.orEmpty().mapNotNull { ep ->
                        val number = ep.episode ?: return@mapNotNull null
                        val score = ep.score?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 && (ep.voteCount ?: 0) > 0 }
                        ExternalEpisodeRating(ep.season ?: season, number, ep.airDate, score)
                    }
                }
            }
        }.awaitAll().flatten()
    }

    private suspend inline fun <reified T> request(endpoint: String, key: String): T? = try {
        val response = httpRequestRaw(method = "GET", url = buildTmdbUrl(endpoint, key), headers = mapOf("Accept" to "application/json"), body = "")
        if (response.status in 200..299) json.decodeFromString<T>(response.body) else null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

@Serializable private data class TmdbRatingShow(val seasons: List<TmdbRatingSeasonRef> = emptyList())
@Serializable private data class TmdbRatingSeasonRef(@SerialName("season_number") val season: Int? = null)
@Serializable private data class TmdbRatingSeason(val episodes: List<TmdbRatingEpisode> = emptyList())
@Serializable private data class TmdbRatingEpisode(
    @SerialName("season_number") val season: Int? = null,
    @SerialName("episode_number") val episode: Int? = null,
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("vote_average") val score: Double? = null,
    @SerialName("vote_count") val voteCount: Int? = null,
)

// Prefer the exact season/number when dates agree. For different season numbering,
// accept only an unambiguous date match. Do not guess scores for unmatched episodes.
internal fun alignTmdbEpisodeRatings(
    addon: List<AddonEpisodeAirDate>,
    external: List<ExternalEpisodeRating>,
): Map<Pair<Int, Int>, Double> {
    fun day(raw: String?): Long? = parseIsoCalendarDate(raw?.trim()?.take(10))?.let(::isoEpochDay)
    val byNumber = external.groupBy { it.season to it.episode }
    val byDay = external.filter { day(it.airDate) != null }.groupBy { day(it.airDate) }
    val sameNumbering = addon.mapNotNull { a -> a.season?.takeIf { it > 0 } }.toSet() ==
        external.map { it.season }.filter { it > 0 }.toSet()
    val addonDateCounts = addon.mapNotNull { day(it.released) }.groupingBy { it }.eachCount()
    return buildMap {
        for (a in addon) {
            val season = a.season ?: continue
            val episode = a.episode ?: continue
            val key = season to episode
            val date = day(a.released)
            val exact = byNumber[key]?.singleOrNull()
            val exactDate = day(exact?.airDate)
            val match = when {
                exact != null && date != null && exactDate != null && kotlin.math.abs(date - exactDate) <= 1L -> exact
                exact != null && sameNumbering && (date == null || exactDate == null) -> exact
                season > 0 && date != null && addonDateCounts[date] == 1 ->
                    (byDay[date].orEmpty() + byDay[date - 1].orEmpty() + byDay[date + 1].orEmpty())
                        .filter { it.season > 0 }.singleOrNull()
                else -> null
            }
            match?.rating?.takeIf { it.isFinite() && it > 0.0 && it <= 10.0 }?.let { put(key, it) }
        }
    }
}
