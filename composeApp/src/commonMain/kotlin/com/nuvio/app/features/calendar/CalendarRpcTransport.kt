package com.nuvio.app.features.calendar

import com.nuvio.app.core.network.BackendRateLimitCoordinator
import com.nuvio.app.core.network.readBoundedResponseBody
import com.nuvio.app.core.network.shouldApplyBackendCooldown
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

// Do not use a data class: the default toString must not expose credentials.
internal class CalendarRpcSession(
    val owner: CalendarCacheOwner,
    val accessToken: String,
    val publishableKey: String,
)

internal class CalendarRpcFailure(val status: Int? = null) :
    Exception(if (status == null) "Calendar transport failed" else "Calendar RPC HTTP $status")

/** Called with a dedicated API client configured without redirects or SDK fallback. */
internal class CalendarRpcTransport(
    private val client: HttpClient,
    private val rateLimit: BackendRateLimitCoordinator,
) {
    suspend fun call(
        owner: CalendarCacheOwner,
        session: CalendarRpcSession,
        function: String,
        schema: String,
        params: JsonObject,
        isCurrent: () -> Boolean,
    ): String {
        val origin = normalizeCalendarBackend(owner.backendUrl)
        // Never send an authenticated RPC over cleartext, or to a path/query URL.
        require(origin != null && origin.startsWith("https://"))
        require(function == "sync_pull_calendar_series" || function == "sync_push_calendar_series")
        require(params["p_profile_id"]?.jsonPrimitive?.intOrNull == owner.profileId)
        require(schema.isNotBlank())
        require(session.accessToken.isNotBlank() && session.publishableKey.isNotBlank())

        suspend fun guard() {
            currentCoroutineContext().ensureActive()
            if (owner.isAnonymous || owner != session.owner || !isCurrent()) {
                throw CancellationException("Calendar session changed")
            }
        }
        guard()
        rateLimit.awaitPermission()
        guard()
        return try {
            client.prepareRequest("$origin/rest/v1/rpc/$function") {
                configureCalendarRpcRequest(session.accessToken, schema, params)
                headers["apikey"] = session.publishableKey
                headers[HttpHeaders.Accept] = "application/json"
            }.execute { response ->
                guard()
                val retryAfter = response.headers[HttpHeaders.RetryAfter]
                if (shouldApplyBackendCooldown(response.status.value, retryAfter)) rateLimit.record(retryAfter)
                if (!response.status.isSuccess()) throw CalendarRpcFailure(response.status.value)
                val body = readBoundedResponseBody(response.bodyAsChannel(), response.contentLength())
                guard()
                body
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CalendarRpcFailure) {
            throw e
        } catch (_: Exception) {
            // Do not keep server error bodies, request headers or URLs in exceptions.
            guard()
            throw CalendarRpcFailure()
        }
    }
}
