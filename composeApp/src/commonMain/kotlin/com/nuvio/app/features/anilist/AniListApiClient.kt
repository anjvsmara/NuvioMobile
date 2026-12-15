package com.nuvio.app.features.anilist

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.contentLength
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal class AniListApiClient(
    private val store: AniListAuthStore,
    private val client: HttpClient = createApiHttpClient(),
    private val monotonicNow: () -> Long = aniListMonotonicClock(),
    private val now: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private val throttle = Mutex()
    private val trackingWaiters = atomic(0)
    private val budget = AniListRateBudget(monotonicNow)

    suspend fun viewer(scope: AniListAuthScope): AniListViewer {
        val data = execute(VIEWER_QUERY, buildJsonObject { }, scope)
        val viewer = data["Viewer"]?.takeUnless { it is JsonNull } ?: throw AniListApiException(200, message = "Missing viewer")
        return aniListJson.decodeFromJsonElement(AniListViewer.serializer(), viewer)
    }

    suspend fun collection(scope: AniListAuthScope, userId: Long): List<AniListEntry> {
        val entries = linkedMapOf<Long, AniListEntry>()
        for (chunk in 1..MAX_COLLECTION_CHUNKS) {
            val data = execute(COLLECTION_QUERY, buildJsonObject {
                put("userId", userId)
                put("chunk", chunk)
            }, scope)
            val collection = data["MediaListCollection"] as? JsonObject
                ?: throw AniListApiException(200, message = "Missing AniList collection")
            val lists = collection["lists"] as? JsonArray
                ?: throw AniListApiException(200, message = "Missing AniList lists")
            val hasNext = (collection["hasNextChunk"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
                ?: throw AniListApiException(200, message = "Missing collection pagination")
            lists.forEach { element ->
                val list = element as? JsonObject
                    ?: throw AniListApiException(200, message = "Invalid AniList list")
                run {
                    val rows = list["entries"] as? JsonArray
                        ?: throw AniListApiException(200, message = "Missing AniList entries")
                    rows.forEach { item ->
                        val entry = decodeCompleteEntry(item, requireMedia = true)
                        val previous = entries[entry.mediaId]
                        if (previous == null || entry.updatedAt >= previous.updatedAt) entries[entry.mediaId] = entry
                    }
                }
            }
            if (!hasNext) return entries.values.toList()
        }
        throw AniListApiException(200, message = "AniList collection pagination exceeded safety limit")
    }

    suspend fun mediaById(scope: AniListAuthScope?, mediaId: Long): Pair<AniListMedia, AniListEntry?>? =
        decodeMediaWithEntry(execute(if (scope == null) PUBLIC_MEDIA_BY_ID_QUERY else MEDIA_BY_ID_QUERY,
            buildJsonObject { put("id", mediaId) }, scope, allowNotFound = true), requireEntry = scope != null)

    suspend fun mediaByMalId(scope: AniListAuthScope?, malId: Long): Pair<AniListMedia, AniListEntry?>? =
        decodeMediaWithEntry(execute(if (scope == null) PUBLIC_MEDIA_BY_MAL_QUERY else MEDIA_BY_MAL_QUERY,
            buildJsonObject { put("idMal", malId) }, scope, allowNotFound = true), requireEntry = scope != null)

    suspend fun mediaPage(scope: AniListAuthScope?, ids: List<Long>): List<AniListMedia> {
        if (ids.isEmpty()) return emptyList()
        val data = execute(
            MEDIA_PAGE_QUERY,
            buildJsonObject { putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } } },
            scope,
            allowNotFound = true,
        )
        val media = ((data["Page"] as? JsonObject)?.get("media") as? JsonArray) ?: return emptyList()
        return media.mapNotNull { element ->
            runCatching { aniListJson.decodeFromJsonElement(AniListMedia.serializer(), element) }.getOrNull()
        }
    }

    suspend fun airingSchedule(
        scope: AniListAuthScope,
        mediaIds: List<Long>,
        isCurrent: () -> Boolean,
    ): Map<Long, Map<Int, AniListAiringStamp>> {
        val ids = mediaIds.distinct()
        require(ids.size <= AIRING_SCHEDULE_BATCH_SIZE && ids.all { it in 1..Int.MAX_VALUE.toLong() })
        if (ids.isEmpty()) return emptyMap()
        val schedules = ids.associateWith { linkedMapOf<Int, AniListAiringStamp>() }
        for (page in 1..MAX_AIRING_SCHEDULE_PAGES) {
            val data = execute(
                AIRING_SCHEDULE_QUERY,
                buildJsonObject {
                    put("page", page)
                    putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } }
                },
                scope,
                scheduleRead = isCurrent,
            )
            val result = data["Page"] as? JsonObject ?: incompleteAiringSchedule()
            val info = result["pageInfo"] as? JsonObject ?: incompleteAiringSchedule()
            if ((info["currentPage"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() != page) incompleteAiringSchedule()
            val hasNext = (info["hasNextPage"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
                ?: incompleteAiringSchedule()
            val rows = result["airingSchedules"] as? JsonArray ?: incompleteAiringSchedule()
            if (hasNext && rows.isEmpty()) incompleteAiringSchedule()
            var added = false
            for (row in rows) {
                val node = row as? JsonObject ?: incompleteAiringSchedule()
                val mediaId = (node["mediaId"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: incompleteAiringSchedule()
                val episode = (node["episode"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: incompleteAiringSchedule()
                val airingAt = (node["airingAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: incompleteAiringSchedule()
                val episodes = schedules[mediaId] ?: incompleteAiringSchedule()
                val stamp = AniListAiringStamp(mediaId, episode, airingAt)
                if (episode <= 0 || airingAt <= 0 || stamp.iso() == null) incompleteAiringSchedule()
                val existing = episodes[episode]
                if (existing != null && existing != stamp) incompleteAiringSchedule()
                if (existing == null) {
                    episodes[episode] = stamp
                    added = true
                }
            }
            if (!hasNext) return schedules.mapValues { it.value.toMap() }
            if (!added) incompleteAiringSchedule()
        }
        incompleteAiringSchedule()
    }

    private fun incompleteAiringSchedule(): Nothing =
        throw AniListApiException(200, message = "Incomplete AniList airing schedule")

    suspend fun saveEntry(
        scope: AniListAuthScope,
        mediaId: Long,
        status: String? = null,
        progress: Int? = null,
        scoreRaw: Int? = null,
    ): AniListEntry {
        val variables = buildJsonObject {
            put("mediaId", mediaId)
            status?.let { put("status", it) }
            progress?.let { put("progress", it) }
            scoreRaw?.let { put("scoreRaw", it) }
        }
        val data = execute(SAVE_ENTRY_MUTATION, variables, scope)
        val saved = data["SaveMediaListEntry"]?.takeUnless { it is JsonNull }
            ?: throw AniListApiException(200, message = "AniList did not save the entry")
        return decodeCompleteEntry(saved, requireMedia = false).also {
            if (it.mediaId != mediaId) throw AniListApiException(200, message = "Unexpected saved media ID")
        }
    }

    suspend fun deleteEntry(scope: AniListAuthScope, entryId: Long): Boolean {
        val data = execute(DELETE_ENTRY_MUTATION, buildJsonObject { put("id", entryId) }, scope, allowNotFound = true)
        return (data["DeleteMediaListEntry"] as? JsonObject)?.get("deleted")?.jsonPrimitive?.contentOrNull
            ?.toBooleanStrictOrNull() ?: false
    }

    private fun decodeCompleteEntry(raw: kotlinx.serialization.json.JsonElement, requireMedia: Boolean): AniListEntry {
        val objectValue = raw as? JsonObject ?: throw AniListApiException(200, message = "Invalid AniList entry")
        val progress = (objectValue["progress"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val status = (objectValue["status"] as? JsonPrimitive)?.contentOrNull
        val updatedAt = (objectValue["updatedAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        if (progress == null || progress < 0 || status.isNullOrBlank() || updatedAt == null) {
            throw AniListApiException(200, message = "Incomplete AniList progress")
        }
        val entry = aniListJson.decodeFromJsonElement(AniListEntry.serializer(), raw)
        if (entry.id <= 0 || entry.mediaId <= 0 || (requireMedia && entry.media?.id != entry.mediaId)) {
            throw AniListApiException(200, message = "Invalid AniList entry identity")
        }
        return entry
    }

    private fun decodeMediaWithEntry(data: JsonObject, requireEntry: Boolean): Pair<AniListMedia, AniListEntry?>? {
        if (data.isEmpty() || data["Media"] == JsonNull) return null
        val element = data["Media"] as? JsonObject ?: throw AniListApiException(200, message = "Missing media")
        val media = aniListJson.decodeFromJsonElement(AniListMedia.serializer(), element)
        if (!requireEntry) return media to null
        if (!element.containsKey("mediaListEntry")) throw AniListApiException(200, message = "Missing media history")
        val entry = element["mediaListEntry"]?.takeUnless { it is JsonNull }?.let { raw ->
            decodeCompleteEntry(raw, requireMedia = false).also {
                if (it.mediaId != media.id) throw AniListApiException(200, message = "Mismatched media history")
            }
        }?.copy(media = media)
        return media to entry
    }

    private suspend fun execute(
        query: String,
        variables: JsonObject,
        scope: AniListAuthScope?,
        allowNotFound: Boolean = false,
        scheduleRead: (() -> Boolean)? = null,
    ): JsonObject {
        var attempt = 0
        while (true) {
            attempt += 1
            val payload = buildJsonObject {
                put("query", query)
                put("variables", variables)
            }.toString()
            val (response, token) = dispatch(payload, scope, scheduleRead)
            scope?.let(store::checkScope)
            if (scheduleRead?.invoke() == false) throw CancellationException("AniList schedule scope changed")
            val root = response.root
            val errorMessage = root?.errorMessage()
            if (response.status == 429 || root?.isRateLimited() == true) {
                throw AniListApiException(429, retryAtEpochMs = response.retryAtEpochMs, message = errorMessage)
            }
            if (response.status == 401 || (response.status == 400 && errorMessage.isInvalidTokenMessage())) {
                if (scheduleRead == null && scope != null && token != null) {
                    store.clearAuth(scope, AniListAuthError.AUTHORIZATION_REVOKED, token)
                }
                throw AniListAuthException(AniListAuthError.AUTHORIZATION_REVOKED)
            }
            val data = root?.get("data") as? JsonObject
            if (response.status == 404 || (data == null && errorMessage?.contains("not found", ignoreCase = true) == true)) {
                if (allowNotFound) return data ?: JsonObject(emptyMap())
                throw AniListNotFoundException(errorMessage)
            }
            if (scheduleRead == null && response.status >= 500 && attempt < MAX_ATTEMPTS && !query.startsWith("mutation")) {
                delay(1_500L * attempt)
                continue
            }
            if (response.status !in 200..299 || data == null) {
                throw AniListApiException(response.status, message = errorMessage)
            }
            val errors = root?.get("errors")
            if ((errors as? JsonArray)?.isNotEmpty() == true || scheduleRead != null && errors != null && errors !is JsonArray) {
                throw AniListApiException(response.status, message = errorMessage ?: "Partial AniList response")
            }
            return data
        }
    }

    private suspend fun dispatch(
        payload: String,
        scope: AniListAuthScope?,
        scheduleRead: (() -> Boolean)?,
    ): Pair<AniListRawResponse, String?> {
        val schedule = scheduleRead != null
        if (!schedule) trackingWaiters.incrementAndGet()
        try {
            while (true) {
                scope?.let(store::checkScope)
                if (scheduleRead?.invoke() == false) throw CancellationException("AniList schedule scope changed")
                var waitMs = 0L
                val result = throttle.withLock {
                    val blocked = budget.blockedForMs()
                    if (blocked > 120_000L || schedule && blocked > 0L) {
                        throw AniListApiException(429, retryAtEpochMs = budget.retryAtEpochMs(now()))
                    }
                    waitMs = budget.waitMs()
                    if (schedule && trackingWaiters.value > 0) waitMs = maxOf(waitMs, 100L)
                    if (waitMs > 0L) return@withLock null
                    // Capture the scoped token only after the wait; public reads never attach a token.
                    val token = scope?.let {
                        store.accessToken(it) ?: throw AniListAuthException(AniListAuthError.AUTHORIZATION_REVOKED)
                    }
                    if (scheduleRead?.invoke() == false) throw CancellationException("AniList schedule scope changed")
                    scope?.let(store::checkScope)
                    try {
                        val raw = client.prepareRequest(AniListConfig.GRAPHQL_URL) {
                            method = HttpMethod.Post
                            header("Accept", "application/json")
                            header("User-Agent", "Nuvio Extra")
                            token?.let { header("Authorization", "Bearer $it") }
                            setBody(TextContent(payload, ContentType.Application.Json))
                        }.execute { response ->
                            val status = response.status.value
                            val limit = response.headers["X-RateLimit-Limit"]
                            val remaining = response.headers["X-RateLimit-Remaining"]
                            val retryAfter = response.headers["Retry-After"]
                            val reset = response.headers["X-RateLimit-Reset"]
                            // Honor server admission before reading a potentially failed body or checking scope.
                            budget.observe(status, limit, remaining, retryAfter, reset, now())
                            val body = readBoundedResponseBody(response.bodyAsChannel(), response.contentLength())
                            val root = runCatching { aniListJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
                            if (status != 429 && root?.isRateLimited() == true) {
                                budget.observe(429, limit, remaining, retryAfter, reset, now())
                            }
                            AniListRawResponse(status, root, budget.retryAtEpochMs(now()))
                        }
                        raw to token
                    } finally {
                        budget.complete()
                    }
                }
                if (result != null) return result
                delay(waitMs)
            }
        } finally {
            if (!schedule) trackingWaiters.decrementAndGet()
        }
    }

    private fun JsonObject.isRateLimited(): Boolean =
        (get("errors") as? JsonArray)?.any { error ->
            ((error as? JsonObject)?.get("status") as? JsonPrimitive)?.contentOrNull?.toIntOrNull() == 429
        } == true

    private fun JsonObject.errorMessage(): String? =
        (this["errors"] as? JsonArray)?.firstNotNullOfOrNull { element ->
            ((element as? JsonObject)?.get("message"))?.let { message ->
                runCatching { message.jsonPrimitive.contentOrNull }.getOrNull()
            }
        }

    private fun String?.isInvalidTokenMessage(): Boolean =
        this != null && (contains("invalid token", ignoreCase = true) || contains("unauthorized", ignoreCase = true))

    private data class AniListRawResponse(
        val status: Int,
        val root: JsonObject?,
        val retryAtEpochMs: Long,
    )

    companion object {
        private const val MAX_ATTEMPTS = 3
        private const val MAX_COLLECTION_CHUNKS = 100
        internal const val AIRING_SCHEDULE_BATCH_SIZE = 12
        private const val MAX_AIRING_SCHEDULE_PAGES = 200

        private val MEDIA_FIELDS = "id idMal siteUrl status(version: 2) format episodes duration seasonYear " +
            "bannerImage genres averageScore isAdult title { userPreferred romaji english native } " +
            "coverImage { extraLarge large medium color } startDate { year month day } " +
            "nextAiringEpisode { episode airingAt }"

        private val ENTRY_FIELDS = "id mediaId status progress repeat score(format: POINT_100) updatedAt createdAt"

        private val VIEWER_QUERY = "query { Viewer { id name siteUrl avatar { large medium } } }"

        private val COLLECTION_QUERY = "query (\$userId: Int, \$chunk: Int) { MediaListCollection(userId: \$userId, type: ANIME, chunk: \$chunk, perChunk: 500, " +
            "forceSingleCompletedList: true) { hasNextChunk lists { status isCustomList entries { $ENTRY_FIELDS " +
            "media { $MEDIA_FIELDS } } } } }"

        private val MEDIA_BY_ID_QUERY = "query (\$id: Int) { Media(id: \$id, type: ANIME) { $MEDIA_FIELDS " +
            "mediaListEntry { $ENTRY_FIELDS } } }"

        private val MEDIA_BY_MAL_QUERY = "query (\$idMal: Int) { Media(idMal: \$idMal, type: ANIME) { $MEDIA_FIELDS " +
            "mediaListEntry { $ENTRY_FIELDS } } }"

        private val PUBLIC_MEDIA_BY_ID_QUERY = "query (\$id: Int) { Media(id: \$id, type: ANIME) { $MEDIA_FIELDS } }"
        private val PUBLIC_MEDIA_BY_MAL_QUERY = "query (\$idMal: Int) { Media(idMal: \$idMal, type: ANIME) { $MEDIA_FIELDS } }"

        private val MEDIA_PAGE_QUERY = "query (\$ids: [Int]) { Page(perPage: 50) { media(id_in: \$ids, type: ANIME) " +
            "{ $MEDIA_FIELDS } } }"

        private const val AIRING_SCHEDULE_QUERY = "query (\$ids: [Int], \$page: Int) {" +
            " Page(page: \$page, perPage: 50) { pageInfo { currentPage hasNextPage }" +
            " airingSchedules(mediaId_in: \$ids, sort: [ID]) { mediaId episode airingAt } } }"

        private val SAVE_ENTRY_MUTATION = "mutation (\$mediaId: Int, \$status: MediaListStatus, \$progress: Int, " +
            "\$scoreRaw: Int) { SaveMediaListEntry(mediaId: \$mediaId, status: \$status, progress: \$progress, " +
            "scoreRaw: \$scoreRaw) { $ENTRY_FIELDS } }"

        private val DELETE_ENTRY_MUTATION = "mutation (\$id: Int) { DeleteMediaListEntry(id: \$id) { deleted } }"
    }
}
