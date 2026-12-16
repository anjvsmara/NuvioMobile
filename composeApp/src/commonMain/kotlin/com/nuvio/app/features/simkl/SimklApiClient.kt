package com.nuvio.app.features.simkl

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.random.Random
import kotlin.time.TimeSource

private const val SIMKL_MAX_RESPONSE_BODY_BYTES = 8 * 1024 * 1024
private val simklSyncLog = Logger.withTag("SimklSync")

internal enum class SimklHttpMethod {
    GET,
    POST,
    DELETE,
}

internal enum class SimklRetryPolicy {
    TRANSIENT_FAILURES,
    SYNC_WRITE,
    NEVER,
}

internal data class SimklApiRequest(
    val method: SimklHttpMethod,
    val path: String,
    val query: Map<String, String> = emptyMap(),
    val body: String = "",
    val requiresAuthentication: Boolean = true,
    val retryPolicy: SimklRetryPolicy = SimklRetryPolicy.TRANSIENT_FAILURES,
    val scrobbleStopConflictIsSuccess: Boolean = false,
    val expectedIdentity: Pair<Int, Long>? = null,
)

internal data class SimklApiResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String>,
    val isSoftSuccess: Boolean = false,
)

internal class SimklApiException(
    val status: Int?,
    val errorCode: String?,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

internal fun interface SimklHttpEngine {
    suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String,
    ): RawHttpResponse
}

/** Completion-based pacing; used only inside the existing request mutex. */
internal class SimklRequestPacer {
    private var nextCountedAtMs = 0L
    private var nextGetAtMs = 0L
    private var nextWriteAtMs = 0L

    fun waitMs(method: SimklHttpMethod, counted: Boolean, now: Long): Long {
        val methodAt = if (method == SimklHttpMethod.GET) nextGetAtMs else nextWriteAtMs
        return (maxOf(methodAt, if (counted) nextCountedAtMs else 0L) - now).coerceAtLeast(0L)
    }

    fun complete(method: SimklHttpMethod, counted: Boolean, now: Long) {
        if (counted) nextCountedAtMs = maxOf(nextCountedAtMs, now + 550L)
        if (method == SimklHttpMethod.GET) nextGetAtMs = maxOf(nextGetAtMs, now + 100L)
        else nextWriteAtMs = maxOf(nextWriteAtMs, now + 1_100L)
    }
}

internal class SimklApiClient(
    private val engine: SimklHttpEngine,
    private val accessToken: suspend () -> String?,
    private val onUnauthorized: () -> Unit,
    private val nowEpochMs: () -> Long = SimklPlatformClock::nowEpochMs,
    private val sleep: suspend (Long) -> Unit = { delayMs -> delay(delayMs) },
    private val retryJitterMs: () -> Long = { Random.nextLong(RETRY_JITTER_BOUND_MS + 1L) },
    private val refreshAfterUnauthorized: suspend (String) -> String? = { onUnauthorized(); null },
    private val requestIdentity: () -> Pair<Int, Long>? = { null },
    private val quotaAccount: () -> Long? = { null },
    private val dailyResetDelayMs: (Long) -> Long = ::simklDailyResetMs,
    private val loadQuotaHold: suspend () -> Long = { 0L },
    private val saveQuotaHold: suspend (Long) -> Unit = {},
    private val pacingNowMs: () -> Long = nowEpochMs,
) {
    private val requestMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val pacer = SimklRequestPacer()

    // All admission state is confined to the existing serialized client.
    private var restoredQuotaHold: Long? = null
    private var providerHoldUntil = 0L
    private val accountHolds = mutableMapOf<Long, Long>()

    suspend fun execute(request: SimklApiRequest): SimklApiResponse {
        val identity = if (request.requiresAuthentication) {
            request.expectedIdentity ?: requestIdentity()
        } else {
            null
        }
        val account = if (request.requiresAuthentication) quotaAccount()?.takeIf { it > 0L } else null
        return requestMutex.withLock {
        fun requireCurrent() {
            if (request.requiresAuthentication && requestIdentity() != identity) {
                throw SimklApiException(null, "session_changed", "SIMKL session changed")
            }
        }
        requireCurrent()
        val counted = !request.isQuotaExempt()
        if (counted) {
            restoreQuotaHold()
            checkQuotaHold(account)
        }
        requireCurrent()
        var token = if (request.requiresAuthentication) {
            accessToken()?.takeIf(String::isNotBlank)
                ?: throw SimklApiException(
                    status = 401,
                    errorCode = "authentication_required",
                    message = "Simkl authentication is required",
                )
        } else {
            null
        }

        val maxAttempts = when (request.retryPolicy) {
            SimklRetryPolicy.TRANSIENT_FAILURES,
            SimklRetryPolicy.SYNC_WRITE,
            -> MAX_ATTEMPTS
            SimklRetryPolicy.NEVER -> 1
        }
        requireCurrent()
        var burstRetried = false
        var syncWriteLockRetried = false
        var authRetried = false
        var attempt = 0
        while (attempt < maxAttempts) {
            requireCurrent()
            if (counted) checkQuotaHold(account)
            val response = try {
                executeRateLimited(request.method, counted) {
                    requireCurrent()
                    if (counted) checkQuotaHold(account)
                    engine.execute(
                        method = request.method.name,
                        url = buildSimklApiUrl(request.path, request.query),
                        headers = simklRequestHeaders(
                            accessToken = token,
                            contentTypeJson = request.method == SimklHttpMethod.POST,
                        ),
                        body = request.body,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: SimklApiException) {
                throw error
            } catch (error: Throwable) {
                if (attempt == maxAttempts - 1) {
                    throw SimklApiException(
                        status = null,
                        errorCode = "transport_failure",
                        message = "Simkl request failed",
                        cause = error,
                    )
                }
                sleep(retryDelayMs(attempt, retryAfterHeader = null, retryJitterMs()))
                attempt++
                continue
            }

            logSyncReadResponse(
                request = request,
                response = response,
                attempt = attempt + 1,
            )

            // Read quota headers before returning success, including NEVER/scrobble calls.
            val errorCode = if (response.status >= 400) response.errorCode(json) else null
            val remaining = response.headers.headerValue("x-ratelimit-remaining")?.trim()?.toLongOrNull()
            val now = nowEpochMs()
            if (counted && response.status in 200..299 && remaining == 0L) {
                recordQuotaHold(account, now, dailyResetDelayMs(now), durable = true)
            }
            if (counted && response.status == 429) {
                when (errorCode) {
                    "rate_limit" -> {
                        // On burst responses Retry-After describes the daily reset, not the short throttle.
                        recordQuotaHold(null, now, 1_000L, durable = false)
                        if (request.method == SimklHttpMethod.GET && !burstRetried &&
                            request.retryPolicy != SimklRetryPolicy.NEVER && attempt < maxAttempts - 1
                        ) {
                            burstRetried = true
                            sleep(1_000L)
                            attempt++
                            continue
                        }
                    }
                    "user_limit_exceeded", "app_limit_exceeded" -> {
                        val wait = retryAfterQuotaMs(response.headers.headerValue("retry-after"))
                            ?: dailyResetDelayMs(now)
                        recordQuotaHold(
                            if (errorCode == "user_limit_exceeded") account else null,
                            now, wait, durable = true,
                        )
                    }
                    else -> recordQuotaHold(
                        null, now, max(
                            if (remaining == 0L) dailyResetDelayMs(now) else 60_000L,
                            retryAfterQuotaMs(response.headers.headerValue("retry-after")) ?: 0L,
                        ), durable = true,
                    )
                }
                throw response.toApiException(json)
            }
            if (counted && response.status == 412) {
                recordQuotaHold(null, now,
                    max(60_000L, retryAfterQuotaMs(response.headers.headerValue("retry-after")) ?: 0L),
                    durable = true)
                throw response.toApiException(json)
            }
            requireCurrent()
            if (
                request.retryPolicy == SimklRetryPolicy.SYNC_WRITE &&
                response.status == 400 &&
                !syncWriteLockRetried &&
                errorCode.equals("rate_limit", ignoreCase = true) &&
                attempt < maxAttempts - 1
            ) {
                syncWriteLockRetried = true
                sleep(SYNC_WRITE_LOCK_RETRY_DELAY_MS)
                attempt++
                continue
            }

            when (classifySimklResponse(response.status, request.scrobbleStopConflictIsSuccess)) {
                SimklResponseAction.SUCCESS -> return@withLock response.toApiResponse()
                SimklResponseAction.SOFT_SUCCESS -> {
                    return@withLock response.toApiResponse(isSoftSuccess = true)
                }
                SimklResponseAction.REAUTHENTICATE -> {
                    val rejected = token
                    if (request.requiresAuthentication && rejected != null && !authRetried &&
                        response.errorCode(json) != "user_token_required"
                    ) {
                        authRetried = true
                        val replacement = refreshAfterUnauthorized(rejected)
                        if (!replacement.isNullOrBlank() && replacement != rejected) {
                            token = replacement
                            continue
                        }
                    }
                    throw response.toApiException(json)
                }
                SimklResponseAction.FAIL -> throw response.toApiException(json)
                SimklResponseAction.RETRY -> {
                    if (attempt == maxAttempts - 1) throw response.toApiException(json)
                    sleep(
                        retryDelayMs(
                            attempt = attempt,
                            retryAfterHeader = response.headers.headerValue("retry-after"),
                            jitterMs = retryJitterMs(),
                        ),
                    )
                    attempt++
                }
            }
        }

        error("Simkl request loop completed without a response")
        }
    }

    private suspend fun restoreQuotaHold() {
        if (restoredQuotaHold != null) return
        restoredQuotaHold = try {
            loadQuotaHold().coerceAtLeast(0L)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw SimklApiException(null, "quota_state_unavailable", "SIMKL quota state unavailable", error)
        }
    }

    private fun checkQuotaHold(account: Long?) {
        val now = nowEpochMs()
        accountHolds.entries.removeAll { it.value <= now }
        val userHold = if (account == null) accountHolds.values.maxOrNull() ?: 0L else accountHolds[account] ?: 0L
        val until = maxOf(restoredQuotaHold ?: 0L, providerHoldUntil, userHold)
        if (now < until) {
            throw SimklApiException(429, "quota_cooldown", "SIMKL request deferred until quota cooldown ends")
        }
    }

    private suspend fun recordQuotaHold(account: Long?, now: Long, waitMs: Long, durable: Boolean) {
        val until = now + waitMs.coerceAtLeast(1_000L).coerceAtMost(Long.MAX_VALUE - now)
        if (account == null) providerHoldUntil = max(providerHoldUntil, until)
        else accountHolds[account] = max(accountHolds[account] ?: 0L, until)
        if (durable) {
            val maximum = maxOf(restoredQuotaHold ?: 0L, providerHoldUntil, accountHolds.values.maxOrNull() ?: 0L)
            // No account identifiers on disk; after a restart the maximum is a conservative app-wide hold.
            try {
                withContext(NonCancellable) { saveQuotaHold(maximum) }
            } catch (error: Exception) {
                simklSyncLog.w { "SIMKL quota cooldown could not be persisted" }
            }
        }
    }

    private suspend fun <T> executeRateLimited(
        method: SimklHttpMethod,
        counted: Boolean,
        block: suspend () -> T,
    ): T {
        val wait = pacer.waitMs(method, counted, pacingNowMs())
        if (wait > 0L) sleep(wait)
        return try {
            block()
        } finally {
            pacer.complete(method, counted, pacingNowMs())
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val SYNC_WRITE_LOCK_RETRY_DELAY_MS = 3_000L
        const val RETRY_JITTER_BOUND_MS = 1_000L
    }
}

private fun logSyncReadResponse(
    request: SimklApiRequest,
    response: RawHttpResponse,
    attempt: Int,
) {
    if (request.method != SimklHttpMethod.GET || !request.path.startsWith("/sync/")) return

    simklSyncLog.d { simklSyncResponseLogMessage(request, response, attempt) }
}

internal fun simklSyncResponseLogMessage(
    request: SimklApiRequest,
    response: RawHttpResponse,
    attempt: Int,
): String {
    val queryKeys = request.query.keys.sorted().joinToString(prefix = "[", postfix = "]")
    val contentType = response.headers.headerValue("content-type") ?: "<missing>"
    return "Simkl HTTP response: method=${request.method} path=${request.path} " +
        "queryKeys=$queryKeys status=${response.status} attempt=$attempt " +
        "contentType=$contentType bodyChars=${response.body.length}"
}

internal object SimklApi {
    val client: SimklApiClient by lazy {
        val pacingStart = TimeSource.Monotonic.markNow()
        SimklApiClient(
            engine = SimklHttpEngine { method, url, headers, body ->
                httpRequestRaw(
                    method = method,
                    url = url,
                    headers = headers,
                    body = body,
                    maxResponseBodyBytes = SIMKL_MAX_RESPONSE_BODY_BYTES,
                )
            },
            accessToken = SimklAuthRepository::authorizedAccessToken,
            onUnauthorized = {},
            refreshAfterUnauthorized = SimklAuthRepository::refreshAfterUnauthorized,
            pacingNowMs = { pacingStart.elapsedNow().inWholeMilliseconds },
            requestIdentity = SimklAuthRepository::quotaRequestIdentity,
            quotaAccount = { SimklAuthRepository.uiState.value.accountId },
            loadQuotaHold = { withContext(Dispatchers.Default) { SimklAuthStorage.loadQuotaHoldUntil() } },
            saveQuotaHold = { until -> withContext(Dispatchers.Default) { SimklAuthStorage.saveQuotaHoldUntil(until) } },
        )
    }
}

internal enum class SimklResponseAction {
    SUCCESS,
    SOFT_SUCCESS,
    REAUTHENTICATE,
    RETRY,
    FAIL,
}

internal fun classifySimklResponse(
    status: Int,
    scrobbleStopConflictIsSuccess: Boolean = false,
): SimklResponseAction = when {
    status in 200..299 -> SimklResponseAction.SUCCESS
    status == 409 && scrobbleStopConflictIsSuccess -> SimklResponseAction.SOFT_SUCCESS
    status == 401 -> SimklResponseAction.REAUTHENTICATE
    status == 500 || status == 502 || status == 503 -> SimklResponseAction.RETRY
    else -> SimklResponseAction.FAIL
}

// Only documented edge-cache GET families are exempt; never exempt arbitrary writes.
private fun SimklApiRequest.isQuotaExempt(): Boolean =
    method == SimklHttpMethod.GET &&
        (path.trimEnd('/') == "/redirect" ||
            Regex("^/(movies|tv|anime)/(episodes/)?[0-9]+/?$").matches(path))

private fun retryAfterQuotaMs(header: String?): Long? =
    header?.trim()?.toLongOrNull()?.takeIf { it > 0L }
        ?.coerceAtMost(Long.MAX_VALUE / 1_000L)?.times(1_000L)

internal fun retryDelayMs(
    attempt: Int,
    retryAfterHeader: String?,
    jitterMs: Long,
): Long {
    require(attempt in 0..4) { "Retry attempt must be between 0 and 4" }
    val exponentialDelayMs = 1_000L shl attempt
    val retryAfterMs = retryAfterHeader
        ?.substringBefore(',')
        ?.trim()
        ?.toLongOrNull()
        ?.coerceAtLeast(0L)
        ?.times(1_000L)
        ?: 0L
    return (max(exponentialDelayMs, retryAfterMs) + jitterMs.coerceIn(0L, 1_000L))
        .coerceAtMost(60_000L)
}

private fun RawHttpResponse.toApiResponse(isSoftSuccess: Boolean = false): SimklApiResponse =
    SimklApiResponse(
        status = status,
        body = body,
        headers = headers,
        isSoftSuccess = isSoftSuccess,
    )

private fun RawHttpResponse.toApiException(json: Json): SimklApiException {
    val envelope = errorEnvelope(json)
    return SimklApiException(
        status = status,
        errorCode = envelope?.error,
        message = envelope?.message?.takeIf(String::isNotBlank)
            ?: envelope?.errorDescription?.takeIf(String::isNotBlank)
            ?: envelope?.error?.takeIf(String::isNotBlank)
            ?: "Simkl request failed with HTTP $status",
    )
}

private fun RawHttpResponse.errorCode(json: Json): String? = errorEnvelope(json)?.error

private fun RawHttpResponse.errorEnvelope(json: Json): SimklErrorEnvelope? =
    body.takeIf(String::isNotBlank)?.let { payload ->
        runCatching { json.decodeFromString<SimklErrorEnvelope>(payload) }.getOrNull()
    }

private fun Map<String, String>.headerValue(name: String): String? =
    entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }?.value

@Serializable
private data class SimklErrorEnvelope(
    val error: String? = null,
    val code: Int? = null,
    val message: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)
