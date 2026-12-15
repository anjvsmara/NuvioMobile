package com.nuvio.app.features.player.skip

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import com.nuvio.app.features.simkl.SimklConfig
import com.nuvio.app.features.simkl.buildSimklApiUrl
import com.nuvio.app.features.simkl.simklRequestHeaders
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.TimeSource

internal object SimklIdResolver {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http by lazy { createApiHttpClient() }
    private val mutex = Mutex()
    private val clock = TimeSource.Monotonic.markNow()
    private fun nowMs() = clock.elapsedNow().inWholeMilliseconds
    private val admission = SimklResolverAdmission(::nowMs)
    private val generation = MutableStateFlow(0L)
    private var cacheGeneration = 0L

    data class ResolvedIds(
        val simklId: Long,
        val type: String,
        val mal: String? = null,
        val anilist: String? = null,
        val kitsu: String? = null,
        val imdb: String? = null,
        val tvdbSeason: Int? = null
    )

    data class EpisodeMapping(
        val animeEpisode: Int,
        val tvdbSeason: Int,
        val tvdbEpisode: Int
    )

    private val idsCache = LinkedHashMap<String, ResolvedIds>()
    private val episodeCache = LinkedHashMap<String, List<EpisodeMapping>>()
    private val animeSeasonCache = LinkedHashMap<String, List<AnimeSeasonEntry>>()
    private val misses = LinkedHashMap<String, Long>()
    private const val MAX_ENTRIES = 256

    private fun <K, V> MutableMap<K, V>.remember(key: K, value: V) {
        if (!containsKey(key) && size >= MAX_ENTRIES) remove(keys.first())
        put(key, value)
    }

    private fun clearLocked() {
        idsCache.clear()
        episodeCache.clear()
        animeSeasonCache.clear()
        misses.clear()
        cacheGeneration = generation.value
        // A cache reset must never reset a provider refusal or cooldown.
    }

    private suspend fun <T> guarded(fallback: T, block: suspend () -> T): T {
        val requestedGeneration = generation.value
        return mutex.withLock {
            if (cacheGeneration != generation.value) clearLocked()
            if (requestedGeneration != generation.value) return@withLock fallback
            val result = try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                admission.recordFailure(null)
                fallback
            }
            if (requestedGeneration != generation.value) {
                clearLocked()
                fallback
            } else result
        }
    }

    private fun canLookup(key: String): Boolean =
        cacheGeneration == generation.value && SimklConfig.CLIENT_ID.isNotBlank() &&
            admission.mayRequest() && nowMs() >= (misses[key] ?: 0L)

    private fun miss(key: String) { misses.remember(key, nowMs() + 60_000L) }

    // Only fixed SIMKL API routes. The Location header is data, never a request URL.
    private suspend fun fetch(path: String, query: Map<String, String> = emptyMap()): SimklResolverReply? {
        if (cacheGeneration != generation.value || SimklConfig.CLIENT_ID.isBlank() || !admission.mayRequest()) return null
        val redirect = path == "/redirect"
        if (redirect) {
            val wait = admission.redirectWaitMs()
            if (wait > 0) delay(wait)
        }
        if (cacheGeneration != generation.value || !admission.mayRequest()) return null
        return try {
            val result = withTimeoutOrNull(5_000L) {
                fetchSimklResolverReply(http, path, query, admission::recordFailure)
            }
            if (result == null) admission.recordFailure(null)
            result
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            admission.recordFailure(null)
            null
        } finally {
            if (redirect) admission.completeRedirect()
        }
    }

    private fun JsonObject.value(key: String): String? =
        (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
    private fun JsonObject.positiveInt(key: String): Int? = value(key)?.toIntOrNull()?.takeIf { it > 0 }

    suspend fun resolveIds(source: String, id: String, contentTypeHint: String? = null): ResolvedIds? =
        guarded<ResolvedIds?>(null) { resolveIdsLocked(source, id, contentTypeHint) }

    private suspend fun resolveIdsLocked(source: String, id: String, hint: String?): ResolvedIds? {
        val query = simklRedirectQuery(source, id, hint) ?: return null
        val key = source.lowercase() + ":" + id + ":" + query["type"].orEmpty()
        idsCache[key]?.let { return it }
        if (!canLookup(key)) return null
        val target = parseSimklRedirect(fetch("/redirect", query)?.location, query["type"])
        val details = if (target != null) resolveIdsBySimklId(target.id, target.type) else null
        val matched = when (source.lowercase()) {
            "imdb" -> details?.imdb == id
            "mal" -> details?.mal?.toLongOrNull() == id.toLongOrNull()
            "kitsu" -> details?.kitsu?.toLongOrNull() == id.toLongOrNull()
            "anilist" -> details?.anilist?.toLongOrNull() == id.toLongOrNull()
            else -> false
        }
        if (details == null || !matched) {
            miss(key)
            return null
        }
        idsCache.remember(key, details)
        return details
    }

    suspend fun getEpisodeMapping(simklId: Long, type: String = "anime"): List<EpisodeMapping> =
        guarded(emptyList()) { episodeMappingLocked(simklId, type) }

    private suspend fun episodeMappingLocked(simklId: Long, type: String): List<EpisodeMapping> {
        if (simklId <= 0 || type !in setOf("tv", "anime")) return emptyList()
        val key = "episodes:" + type + ":" + simklId
        episodeCache[key]?.let { return it }
        if (!canLookup(key)) return emptyList()
        val text = fetch("/" + type + "/episodes/" + simklId)?.body
        val episodes = text?.let { json.parseToJsonElement(it) as? JsonArray }
        if (episodes == null) { miss(key); return emptyList() }
        val mapping = episodes.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val ep = obj.positiveInt("episode") ?: return@mapNotNull null
            val tvdb = obj.obj("tvdb") ?: return@mapNotNull null
            val season = tvdb.positiveInt("season") ?: return@mapNotNull null
            val tvdbEp = tvdb.positiveInt("episode") ?: return@mapNotNull null
            EpisodeMapping(ep, season, tvdbEp)
        }.distinct()
        if (mapping.isEmpty()) miss(key) else episodeCache.remember(key, mapping)
        return mapping
    }

    suspend fun resolveEpisodeTvdb(source: String, id: String, episode: Int): Pair<Int, Int>? =
        guarded<Pair<Int, Int>?>(null) {
            val ids = resolveIdsLocked(source, id, null) ?: return@guarded null
            val entry = episodeMappingLocked(ids.simklId, ids.type).filter { it.animeEpisode == episode }.singleOrNull()
            entry?.let { it.tvdbSeason to it.tvdbEpisode }
        }

    suspend fun resolveIdsForImdbEpisode(imdbId: String, season: Int, episode: Int): ResolvedIds? =
        guarded<ResolvedIds?>(null) {
            if (season <= 0 || episode <= 0) return@guarded null
            val base = resolveIdsLocked("imdb", imdbId, "series") ?: return@guarded null
            if (base.type != "anime") return@guarded base
            if (base.tvdbSeason == season) return@guarded base
            val seasonId = resolveSeasonSimklId(base.simklId, base.type, season) ?: return@guarded null
            if (seasonId == base.simklId) return@guarded base.takeIf { it.tvdbSeason == null || it.tvdbSeason == season }
            resolveIdsBySimklId(seasonId, base.type)?.takeIf { it.tvdbSeason == null || it.tvdbSeason == season }
        }

    private suspend fun resolveSeasonSimklId(parentSimklId: Long, type: String, tvdbSeason: Int): Long? {
        val key = "seasons:" + type + ":" + parentSimklId
        val cached = animeSeasonCache[key]
        if (cached != null) return cached.filter { it.tvdbSeason == tvdbSeason }.map { it.simklId }.distinct().singleOrNull()
        if (!canLookup(key)) return null
        val text = fetch("/" + type + "/" + parentSimklId, mapOf("extended" to "full_anime_seasons"))?.body
        val detail = text?.let { json.parseToJsonElement(it) as? JsonObject }
        val array = detail?.get("mapped_tvdb_seasons") as? JsonArray
        if (detail?.obj("ids")?.value("simkl")?.toLongOrNull() != parentSimklId || array == null) {
            miss(key)
            return null
        }
        val seasons = array.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val id = obj.value("simkl_id")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val season = obj.positiveInt("tvdb_season") ?: return@mapNotNull null
            AnimeSeasonEntry(id, season)
        }.distinct()
        if (seasons.isEmpty()) miss(key) else animeSeasonCache.remember(key, seasons)
        return seasons.filter { it.tvdbSeason == tvdbSeason }.map { it.simklId }.distinct().singleOrNull()
    }

    private suspend fun resolveIdsBySimklId(simklId: Long, type: String): ResolvedIds? {
        if (simklId <= 0 || type !in setOf("movies", "tv", "anime")) return null
        val key = "simkl:" + type + ":" + simklId
        idsCache[key]?.let { return it }
        if (!canLookup(key)) return null
        val text = fetch("/" + type + "/" + simklId, mapOf("extended" to "full"))?.body
        val details = text?.let { json.parseToJsonElement(it) as? JsonObject }
        val ids = details?.obj("ids")
        if (ids?.value("simkl")?.toLongOrNull() != simklId || details == null) {
            miss(key)
            return null
        }
        val validIds = ids ?: return null
        return ResolvedIds(
            simklId = simklId,
            type = type,
            mal = validIds.value("mal")?.takeIf { (it.toLongOrNull() ?: 0L) > 0 },
            anilist = validIds.value("anilist")?.takeIf { (it.toLongOrNull() ?: 0L) > 0 },
            kitsu = validIds.value("kitsu")?.takeIf { (it.toLongOrNull() ?: 0L) > 0 },
            imdb = validIds.value("imdb")?.takeIf { Regex("tt[0-9]+").matches(it) },
            tvdbSeason = details.positiveInt("season")
        ).also { idsCache.remember(key, it) }
    }

    fun clearCache() { generation.update { it + 1L } }
}

private data class AnimeSeasonEntry(val simklId: Long, val tvdbSeason: Int)

internal data class SimklResolverReply(val location: String?, val body: String?)

// Uses the resolver's no-follow API client; testable with a non-network mock engine.
internal suspend fun fetchSimklResolverReply(
    http: HttpClient,
    path: String,
    query: Map<String, String>,
    onFailure: (Int, String?) -> Unit,
): SimklResolverReply {
    require(path == "/redirect" || Regex("^/(movies|tv|anime)/(episodes/)?[1-9][0-9]*$").matches(path))
    val redirect = path == "/redirect"
    return http.prepareGet(buildSimklApiUrl(path, query)) {
        simklRequestHeaders().forEach { (name, value) -> header(name, value) }
    }.execute { response ->
        val status = response.status.value
        when {
            redirect && status == 301 -> SimklResolverReply(
                response.headers.getAll(HttpHeaders.Location)?.singleOrNull(), null
            )
            !redirect && status == 200 -> SimklResolverReply(
                null,
                readBoundedResponseBody(
                    response.bodyAsChannel(),
                    response.headers[HttpHeaders.ContentLength]?.toLongOrNull(),
                    8 * 1024 * 1024,
                ),
            )
            else -> {
                onFailure(status, response.headers[HttpHeaders.RetryAfter])
                SimklResolverReply(null, null)
            }
        }
    }
}
