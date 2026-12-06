package com.nuvio.app.features.calendar

import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.network.createApiHttpClient
import io.github.jan.supabase.postgrest.postgrest
import com.nuvio.app.core.network.ServerConfigurationRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.auth
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val CALENDAR_PUSH_BATCH_SIZE = 100

@Serializable
data class CalendarRemoteSeries(
    @SerialName("content_id") val contentId: String,
    @SerialName("content_type") val contentType: String = "series",
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val episodes: List<CalendarEpisode> = emptyList(),
    @SerialName("fetched_at") val fetchedAt: Long,
    @SerialName("next_refresh_at") val nextRefreshAt: Long,
    @SerialName("updated_at") val updatedAt: String,
) {
    fun toCalendarSeries(): CalendarSeries = CalendarSeries(
        contentId = contentId,
        contentType = contentType,
        name = name,
        poster = poster,
        background = background,
        logo = logo,
        episodes = episodes,
        fetchedAt = fetchedAt,
        nextRefreshAt = nextRefreshAt,
    )
}

private val pushJson = Json {
    encodeDefaults = true
    explicitNulls = false
}

internal fun encodeCalendarPush(series: List<CalendarSeries>): JsonElement =
    pushJson.encodeToJsonElement(ListSerializer(CalendarSeries.serializer()), series)

/**
 * Pinned RPC transport for the raw Calendar cache. Do not use the shared Postgrest
 * RPC's implicit session: the SDK resolves its Authorization at request time.
 * Adding a second Authorization header is not a safe override (SDK 3.4.1 appends).
 * A separate non-redirecting API client avoids the shared SDK's fallback and
 * implicit session headers. The shared backend cooldown is retained.
 * Runtime RPC remains off until the server ownership and payload contract
 * have also been verified.
 */
@OptIn(SupabaseInternal::class)
internal object CalendarSync {
    private val readJson = Json { ignoreUnknownKeys = true }
    private val transport by lazy {
        CalendarRpcTransport(createApiHttpClient(), SupabaseProvider.calendarRateLimitCoordinator)
    }

    suspend fun pull(owner: CalendarCacheOwner, since: String?, isCurrent: () -> Boolean): List<CalendarRemoteSeries> {
        val params = buildJsonObject {
            put("p_profile_id", owner.profileId)
            if (since != null) put("p_since", since)
        }
        return readJson.decodeFromString(
            ListSerializer(CalendarRemoteSeries.serializer()),
            rpc(owner, "sync_pull_calendar_series", params, isCurrent),
        )
    }

    suspend fun push(owner: CalendarCacheOwner, series: List<CalendarSeries>, isCurrent: () -> Boolean) {
        series.chunked(CALENDAR_PUSH_BATCH_SIZE).forEach { batch ->
            val params = buildJsonObject {
                put("p_series", encodeCalendarPush(batch))
                put("p_profile_id", owner.profileId)
            }
            rpc(owner, "sync_push_calendar_series", params, isCurrent)
        }
    }

    private fun checkOwner(owner: CalendarCacheOwner, isCurrent: () -> Boolean) {
        if (owner.isAnonymous || currentCalendarOwner() != owner || !isCurrent()) {
            throw CancellationException("Calendar scope changed")
        }
    }

    private suspend fun rpc(
        owner: CalendarCacheOwner,
        function: String,
        params: JsonObject,
        isCurrent: () -> Boolean,
    ): String {
        currentCoroutineContext().ensureActive()
        checkOwner(owner, isCurrent)
        val configuration = ServerConfigurationRepository.active.value
        val client: SupabaseClient = SupabaseProvider.client
        // A client from a backend that is being replaced must not be reused.
        if (client.supabaseHttpUrl.trimEnd('/') != owner.backendUrl ||
            client.supabaseKey != configuration.publishableKey ||
            configuration.backendUrl.trimEnd('/') != owner.backendUrl
        ) throw CancellationException("Calendar backend changed")
        val session = client.auth.currentSessionOrNull()
            ?: throw CancellationException("Calendar session unavailable")
        if (session.user?.id != owner.accountId || session.accessToken.isBlank()) {
            throw CancellationException("Calendar session changed")
        }
        val pinned = CalendarRpcSession(owner, session.accessToken, configuration.publishableKey)
        fun sessionCurrent(): Boolean {
            val current = client.auth.currentSessionOrNull()
            return currentCalendarOwner() == owner && isCurrent() &&
                ServerConfigurationRepository.active.value == configuration &&
                current != null && current.user?.id == owner.accountId && current.accessToken == session.accessToken
        }
        return transport.call(
            owner, pinned, function, client.postgrest.config.defaultSchema, params, ::sessionCurrent,
        )
    }
}

/** Only the Calendar transport uses this builder; no token is kept in state or logged. */
internal fun HttpRequestBuilder.configureCalendarRpcRequest(
    accessToken: String,
    schema: String,
    params: JsonObject,
) {
    require(accessToken.isNotBlank())
    method = HttpMethod.Post
    contentType(ContentType.Application.Json)
    headers["Content-Profile"] = schema
    headers.remove(HttpHeaders.Authorization)
    bearerAuth(accessToken)
    setBody(params.toString())
}
