package com.nuvio.app.features.simkl

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SimklApiClientTest {
    @Test
    fun `response classification retries only documented transient statuses`() {
        assertEquals(SimklResponseAction.SUCCESS, classifySimklResponse(200))
        assertEquals(SimklResponseAction.REAUTHENTICATE, classifySimklResponse(401))
        assertEquals(SimklResponseAction.FAIL, classifySimklResponse(429))
        assertEquals(SimklResponseAction.RETRY, classifySimklResponse(500))
        assertEquals(SimklResponseAction.RETRY, classifySimklResponse(502))
        assertEquals(SimklResponseAction.RETRY, classifySimklResponse(503))
        assertEquals(SimklResponseAction.FAIL, classifySimklResponse(400))
        assertEquals(SimklResponseAction.FAIL, classifySimklResponse(409))
        assertEquals(SimklResponseAction.SOFT_SUCCESS, classifySimklResponse(409, true))
        assertEquals(SimklResponseAction.FAIL, classifySimklResponse(412))
    }

    @Test
    fun `retry schedule uses exponential backoff and respects retry after`() {
        assertEquals(1_000L, retryDelayMs(0, null, 0L))
        assertEquals(2_000L, retryDelayMs(1, null, 0L))
        assertEquals(4_000L, retryDelayMs(2, null, 0L))
        assertEquals(8_000L, retryDelayMs(3, null, 0L))
        assertEquals(16_000L, retryDelayMs(4, null, 0L))
        assertEquals(30_250L, retryDelayMs(0, "30", 250L))
        assertEquals(60_000L, retryDelayMs(0, "120", 1_000L))
    }

    @Test
    fun `callers cannot override mandatory application metadata`() {
        val url = buildSimklApiUrl(
            path = "/sync/activities",
            query = mapOf(
                "client_id" to "spoofed",
                "app-name" to "spoofed",
                "app-version" to "spoofed",
            ),
        )

        assertFalse("spoofed" in url)
    }

    @Test
    fun `every request carries metadata query and required headers`() = runBlocking {
        val engine = RecordingEngine(response(200))
        val harness = TestHarness(engine)

        harness.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.GET,
                path = "/sync/activities",
            ),
        )

        val request = engine.requests.single()
        assertTrue("client_id=" in request.url)
        assertTrue("app-name=" in request.url)
        assertTrue("app-version=" in request.url)
        assertEquals("Bearer token", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Accept"])
        assertTrue(request.headers.getValue("User-Agent").contains('/'))
    }

    @Test
    fun `bodyless post sends json content type without inventing a payload`() = runBlocking {
        val engine = RecordingEngine(response(200))
        val harness = TestHarness(engine)

        harness.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.POST,
                path = "/users/settings",
            ),
        )

        val request = engine.requests.single()
        assertEquals("", request.body)
        assertEquals("application/json", request.headers["Content-Type"])
    }

    @Test
    fun `sync response diagnostics exclude response bodies and query values`() {
        val body = """{"movies":[{"movie":{"title":"Private title"}}]}"""
        val request = SimklApiRequest(
            method = SimklHttpMethod.GET,
            path = "/sync/all-items/",
            query = mapOf("date_from" to "2026-07-22T08:48:07Z"),
        )

        val message = simklSyncResponseLogMessage(
            request = request,
            response = response(
                status = 200,
                body = body,
                headers = mapOf("Content-Type" to "application/json"),
            ),
            attempt = 1,
        )

        assertTrue("queryKeys=[date_from]" in message)
        assertTrue("bodyChars=${body.length}" in message)
        assertFalse("Private title" in message)
        assertFalse("2026-07-22T08:48:07Z" in message)
    }

    @Test
    fun `single use unauthenticated posts keep metadata and never retry`() = runBlocking {
        val engine = RecordingEngine(response(503), response(200))
        val harness = TestHarness(engine)

        assertFailsWith<SimklApiException> {
            harness.client.execute(
                SimklApiRequest(
                    method = SimklHttpMethod.POST,
                    path = "/oauth/token",
                    body = "{}",
                    requiresAuthentication = false,
                    retryPolicy = SimklRetryPolicy.NEVER,
                ),
            )
        }

        val request = engine.requests.single()
        assertTrue("client_id=" in request.url)
        assertTrue("app-name=" in request.url)
        assertTrue("app-version=" in request.url)
        assertTrue(request.headers.getValue("User-Agent").contains('/'))
        assertFalse("Authorization" in request.headers)
        assertTrue(harness.sleeps.isEmpty())
        assertFalse(harness.wasUnauthorized)
    }

    @Test
    fun `unauthenticated 401 does not invalidate an existing session`() = runBlocking {
        val engine = RecordingEngine(response(401))
        val harness = TestHarness(engine)

        assertFailsWith<SimklApiException> {
            harness.client.execute(
                SimklApiRequest(
                    method = SimklHttpMethod.POST,
                    path = "/oauth/token",
                    body = "{}",
                    requiresAuthentication = false,
                    retryPolicy = SimklRetryPolicy.NEVER,
                ),
            )
        }

        assertFalse(harness.wasUnauthorized)
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun `counted requests share pacing across methods`() = runBlocking {
        val engine = RecordingEngine(response(200), response(200), response(200), response(200))
        val harness = TestHarness(engine)

        harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/one"))
        harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/two"))
        harness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/three", body = "{}"))
        harness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/four", body = "{}"))

        assertEquals(listOf(550L, 550L, 1_100L), harness.sleeps)
        assertEquals(listOf(0L, 550L, 1_100L, 2_200L), engine.requests.map { it.atEpochMs })
    }

    @Test
    fun `post cooldown starts after the previous response completes`() = runBlocking {
        val engine = RecordingEngine(response(200), response(200))
        val harness = TestHarness(engine, responseDurationMs = 400L)

        harness.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.POST,
                path = "/oauth/token",
                body = "{}",
                requiresAuthentication = false,
                retryPolicy = SimklRetryPolicy.NEVER,
            ),
        )
        harness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/users/settings"))

        assertEquals(listOf(1_100L), harness.sleeps)
        assertEquals(listOf(0L, 1_500L), engine.requests.map { it.atEpochMs })
    }

    @Test
    fun `transient responses retry sequentially and deterministic errors do not`() = runBlocking {
        val transientEngine = RecordingEngine(response(503), response(502), response(200))
        val transientHarness = TestHarness(transientEngine)

        transientHarness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/retry"))

        assertEquals(listOf(1_000L, 2_000L), transientHarness.sleeps)
        assertEquals(3, transientEngine.requests.size)

        val deterministicEngine = RecordingEngine(response(400, """{"error":"wrong_parameter","code":400}"""))
        val deterministicHarness = TestHarness(deterministicEngine)
        val error = assertFailsWith<SimklApiException> {
            deterministicHarness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/bad", body = "{}"))
        }
        assertEquals("wrong_parameter", error.errorCode)
        assertEquals(1, deterministicEngine.requests.size)
    }

    @Test
    fun `transient failures stop after five total attempts`() = runBlocking {
        val engine = RecordingEngine(
            response(503),
            response(503),
            response(503),
            response(503),
            response(503),
            response(200),
        )
        val harness = TestHarness(engine)

        assertFailsWith<SimklApiException> {
            harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/unavailable"))
        }

        assertEquals(5, engine.requests.size)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), harness.sleeps)
    }

    @Test
    fun `sync write lock is retried once and other bad requests are not`() = runBlocking {
        val lockedEngine = RecordingEngine(
            response(400, """{"error":"rate_limit","error_description":"Another sync is in progress"}"""),
            response(200),
        )
        val lockedHarness = TestHarness(lockedEngine)

        lockedHarness.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.POST,
                path = "/sync/history",
                body = "{}",
                retryPolicy = SimklRetryPolicy.SYNC_WRITE,
            ),
        )

        assertEquals(2, lockedEngine.requests.size)
        assertEquals(listOf(3_000L), lockedHarness.sleeps)

        val invalidEngine = RecordingEngine(
            response(400, """{"error":"wrong_parameter"}"""),
            response(200),
        )
        val invalidHarness = TestHarness(invalidEngine)

        assertFailsWith<SimklApiException> {
            invalidHarness.client.execute(
                SimklApiRequest(
                    method = SimklHttpMethod.POST,
                    path = "/sync/history",
                    body = "{}",
                    retryPolicy = SimklRetryPolicy.SYNC_WRITE,
                ),
            )
        }

        assertEquals(1, invalidEngine.requests.size)
    }

    @Test
    fun `retry after and unauthorized handling are applied once`() = runBlocking {
        val retryEngine = RecordingEngine(
            response(429, """{"error":"rate_limit"}""", headers = mapOf("Retry-After" to "3000")),
            response(200),
        )
        val retryHarness = TestHarness(retryEngine)
        retryHarness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/limited"))
        assertEquals(listOf(1_000L), retryHarness.sleeps)

        val unauthorizedEngine = RecordingEngine(response(401))
        val unauthorizedHarness = TestHarness(unauthorizedEngine)
        assertFailsWith<SimklApiException> {
            unauthorizedHarness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/private"))
        }
        assertTrue(unauthorizedHarness.wasUnauthorized)
        assertEquals(1, unauthorizedEngine.requests.size)
    }

    @Test
    fun `duplicate scrobble stop is a soft success`() = runBlocking {
        val engine = RecordingEngine(response(409))
        val harness = TestHarness(engine)

        val result = harness.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.POST,
                path = "/scrobble/stop",
                body = "{}",
                scrobbleStopConflictIsSuccess = true,
            ),
        )

        assertEquals(409, result.status)
        assertTrue(result.isSoftSuccess)
        assertFalse(harness.wasUnauthorized)
    }

    @Test
    fun `expired access is refreshed and retried once even for never retry requests`() = runBlocking {
        val engine = RecordingEngine(response(401), response(200))
        var refreshes = 0
        val client = SimklApiClient(engine, { "old" }, {}, nowEpochMs = { 0L }, sleep = {},
            refreshAfterUnauthorized = { rejected ->
                assertEquals("old", rejected)
                refreshes++
                "new"
            })
        client.execute(SimklApiRequest(SimklHttpMethod.GET, "/private", retryPolicy = SimklRetryPolicy.NEVER))
        assertEquals(1, refreshes)
        assertEquals(listOf("Bearer old", "Bearer new"), engine.requests.map { it.headers["Authorization"] })
    }

    @Test
    fun `second unauthorized does not loop refresh`() = runBlocking {
        val engine = RecordingEngine(response(401), response(401))
        var refreshes = 0
        val client = SimklApiClient(engine, { "old" }, {}, nowEpochMs = { 0L }, sleep = {},
            refreshAfterUnauthorized = { refreshes++; "new" })
        assertFailsWith<SimklApiException> { client.execute(SimklApiRequest(SimklHttpMethod.GET, "/private")) }
        assertEquals(1, refreshes)
        assertEquals(2, engine.requests.size)
    }

    @Test
    fun `missing bearer error is not an expiry signal`() = runBlocking {
        val engine = RecordingEngine(response(401, """{"error":"user_token_required"}"""))
        var refreshes = 0
        val client = SimklApiClient(engine, { "old" }, {}, refreshAfterUnauthorized = { refreshes++; "new" })
        assertFailsWith<SimklApiException> { client.execute(SimklApiRequest(SimklHttpMethod.GET, "/private")) }
        assertEquals(0, refreshes)
    }

    @Test
    fun dailyQuotaDefersWithoutSleepingOrRetrying() = runBlocking {
        val engine = RecordingEngine(response(429, """{"error":"user_limit_exceeded"}""",
            mapOf("Retry-After" to "3600")), response(200))
        val harness = TestHarness(engine)
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        assertFailsWith<SimklApiException> { harness.client.execute(request) }
        assertFailsWith<SimklApiException> { harness.client.execute(request) }
        assertEquals(1, engine.requests.size)
        assertTrue(harness.sleeps.isEmpty())
        harness.now = 3_599_999L
        assertFailsWith<SimklApiException> { harness.client.execute(request) }
        harness.now = 3_600_000L
        assertEquals(200, harness.client.execute(request).status)
        assertEquals(2, engine.requests.size)
    }

    @Test
    fun successfulLastRequestRetainedAndCooldownSurvivesNewClient() = runBlocking {
        var now = 0L
        var persisted = 0L
        val first = RecordingEngine(response(200, headers = mapOf("X-RateLimit-Remaining" to "0")))
        val client = SimklApiClient(first, { "token" }, {}, nowEpochMs = { now },
            dailyResetDelayMs = { 5_000L }, loadQuotaHold = { persisted }, saveQuotaHold = { persisted = it })
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        assertEquals(200, client.execute(request).status)
        assertEquals(5_000L, persisted)
        val second = RecordingEngine(response(200), response(200))
        val restarted = SimklApiClient(second, { "token" }, {}, nowEpochMs = { now },
            loadQuotaHold = { persisted }, saveQuotaHold = { persisted = it })
        assertFailsWith<SimklApiException> { restarted.execute(request) }
        assertTrue(second.requests.isEmpty())
        assertEquals(200, restarted.execute(SimklApiRequest(SimklHttpMethod.GET, "/movies/123")).status)
        now = 5_000L
        assertEquals(200, restarted.execute(request).status)
    }

    @Test
    fun unknown429NeverRetriesAndBlocksFollowingScrobble() = runBlocking {
        val engine = RecordingEngine(response(429), response(200))
        val harness = TestHarness(engine)
        assertFailsWith<SimklApiException> {
            harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/sync/activities"))
        }
        assertFailsWith<SimklApiException> {
            harness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/scrobble/stop",
                retryPolicy = SimklRetryPolicy.NEVER))
        }
        assertEquals(1, engine.requests.size)
        assertTrue(harness.sleeps.isEmpty())
    }

    @Test
    fun knownUserQuotaDoesNotBlockAnotherKnownUserInSameProcess() = runBlocking {
        var account = 1L
        val engine = RecordingEngine(response(429, """{"error":"user_limit_exceeded"}""",
            mapOf("Retry-After" to "3600")), response(200))
        val client = SimklApiClient(engine, { "token" }, {}, nowEpochMs = { 0L },
            sleep = {}, quotaAccount = { account })
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        assertFailsWith<SimklApiException> { client.execute(request) }
        account = 2L
        assertEquals(200, client.execute(request).status)
        account = 1L
        assertFailsWith<SimklApiException> { client.execute(request) }
        assertEquals(2, engine.requests.size)
    }

    @Test
    fun missingQuotaHeaderDoesNotBlockFollowingRequest() = runBlocking {
        val harness = TestHarness(RecordingEngine(response(200), response(200)))
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        assertEquals(200, harness.client.execute(request).status)
        assertEquals(200, harness.client.execute(request).status)
    }

    @Test
    fun rateLimit412StopsFollowingRequestsAndPreservesSession() = runBlocking {
        val engine = RecordingEngine(response(412, """{"error":"client_id_failed"}"""), response(200))
        val harness = TestHarness(engine)
        val request = SimklApiRequest(SimklHttpMethod.POST, "/scrobble/start", retryPolicy = SimklRetryPolicy.NEVER)
        assertFailsWith<SimklApiException> { harness.client.execute(request) }
        assertFailsWith<SimklApiException> { harness.client.execute(request) }
        assertEquals(1, engine.requests.size)
        assertFalse(harness.wasUnauthorized)
        assertTrue(harness.sleeps.isEmpty())
    }

    @Test
    fun profileChangeDuringPacingDoesNotDispatchWithStaleSession() = runBlocking {
        var generation = 1L
        var now = 0L
        val engine = RecordingEngine(response(200), response(200))
        val client = SimklApiClient(engine, { "token" }, {}, nowEpochMs = { now },
            sleep = { now += it; generation++ }, requestIdentity = { 1 to generation })
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        assertEquals(200, client.execute(request).status)
        assertEquals("session_changed", assertFailsWith<SimklApiException> { client.execute(request) }.errorCode)
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun originatingSessionMismatchRejectsBeforeTokenOrNetwork() = runBlocking {
        var tokenReads = 0
        val engine = RecordingEngine(response(200))
        val client = SimklApiClient(engine, { tokenReads++; "token" }, {},
            requestIdentity = { 2 to 2L })
        val request = SimklApiRequest(SimklHttpMethod.POST, "/scrobble/stop",
            retryPolicy = SimklRetryPolicy.NEVER, expectedIdentity = 1 to 1L)
        assertEquals("session_changed",
            assertFailsWith<SimklApiException> { client.execute(request) }.errorCode)
        assertEquals(0, tokenReads)
        assertTrue(engine.requests.isEmpty())
    }

    @Test
    fun originatingGenerationRejectsABAAndAllowsCurrentSession() = runBlocking {
        val engine = RecordingEngine(response(200))
        val client = SimklApiClient(engine, { "token" }, {},
            requestIdentity = { 1 to 3L })
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities",
            expectedIdentity = 1 to 1L)
        assertEquals("session_changed",
            assertFailsWith<SimklApiException> { client.execute(request) }.errorCode)
        assertTrue(engine.requests.isEmpty())
        assertEquals(200, client.execute(request.copy(expectedIdentity = 1 to 3L)).status)
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun burst429RetriesAtMostOneReadAndNeverReplaysScrobble() = runBlocking {
        val burst = response(429, """{"error":"rate_limit"}""", mapOf("Retry-After" to "40000"))
        val readEngine = RecordingEngine(burst, burst, response(200))
        val read = TestHarness(readEngine)
        assertFailsWith<SimklApiException> { read.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")) }
        assertEquals(2, readEngine.requests.size)
        assertEquals(listOf(1_000L), read.sleeps)
        val writeEngine = RecordingEngine(burst, response(200))
        val write = TestHarness(writeEngine)
        assertFailsWith<SimklApiException> {
            write.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/scrobble/pause",
                retryPolicy = SimklRetryPolicy.NEVER))
        }
        assertEquals(1, writeEngine.requests.size)
        assertTrue(write.sleeps.isEmpty())
    }

    @Test
    fun mixedCountedRequestsNeverStartThreeWithinRollingSecond() = runBlocking {
        val engine = RecordingEngine(*Array(36) { response(200) })
        val harness = TestHarness(engine, responseDurationMs = 10L)
        repeat(36) { index ->
            val method = when (index % 4) {
                0, 1 -> SimklHttpMethod.GET
                2 -> SimklHttpMethod.POST
                else -> SimklHttpMethod.DELETE
            }
            harness.client.execute(SimklApiRequest(method, "/fixture"))
        }
        val times = engine.requests.map { it.atEpochMs }
        assertEquals(36, times.size)
        assertTrue(times.zipWithNext().all { (a, b) -> b - a >= 550L })
        assertTrue(times.indices.drop(2).all { times[it] - times[it - 2] >= 1_000L })
        val writes = engine.requests.filter { it.method != "GET" }.map { it.atEpochMs }
        assertTrue(writes.zipWithNext().all { (a, b) -> b - a >= 1_100L })
    }

    @Test
    fun countedPacingUsesMonotonicClockInsteadOfWallClock() = runBlocking {
        var elapsed = 0L
        var wall = 100_000L
        val engine = RecordingEngine(response(200), response(200), response(200))
        engine.now = { elapsed }
        val client = SimklApiClient(engine, { "token" }, {}, nowEpochMs = { wall },
            pacingNowMs = { elapsed }, sleep = { elapsed += it })
        val request = SimklApiRequest(SimklHttpMethod.GET, "/sync/activities")
        client.execute(request)
        wall += 500_000L
        client.execute(request)
        wall -= 600_000L
        client.execute(request)
        assertEquals(listOf(0L, 550L, 1_100L), engine.requests.map { it.atEpochMs })
    }

    @Test
    fun exemptGetDoesNotResetCountedPacing() = runBlocking {
        val engine = RecordingEngine(response(200), response(200), response(200))
        val harness = TestHarness(engine)
        harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/sync/activities"))
        harness.client.execute(SimklApiRequest(SimklHttpMethod.GET, "/movies/123"))
        harness.client.execute(SimklApiRequest(SimklHttpMethod.POST, "/users/settings"))
        assertEquals(listOf(0L, 100L, 550L), engine.requests.map { it.atEpochMs })
    }

    private class TestHarness(
        engine: RecordingEngine,
        responseDurationMs: Long = 0L,
    ) {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        var wasUnauthorized = false
        val client = SimklApiClient(
            engine = engine.also { recording ->
                recording.now = { now }
                recording.onResponse = { now += responseDurationMs }
            },
            accessToken = { "token" },
            onUnauthorized = { wasUnauthorized = true },
            nowEpochMs = { now },
            sleep = { delayMs ->
                sleeps += delayMs
                now += delayMs
            },
            retryJitterMs = { 0L },
        )
    }

    private class RecordingEngine(vararg responses: RawHttpResponse) : SimklHttpEngine {
        private val queuedResponses = responses.toMutableList()
        val requests = mutableListOf<RecordedRequest>()
        var now: () -> Long = { 0L }
        var onResponse: () -> Unit = {}

        override suspend fun execute(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String,
        ): RawHttpResponse {
            requests += RecordedRequest(method, url, headers, body, now())
            return queuedResponses.removeAt(0).also { onResponse() }
        }
    }

    private data class RecordedRequest(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String,
        val atEpochMs: Long,
    )

    private companion object {
        fun response(
            status: Int,
            body: String = "{}",
            headers: Map<String, String> = emptyMap(),
        ) = RawHttpResponse(
            status = status,
            statusText = "",
            url = "https://api.simkl.com/test",
            body = body,
            headers = headers,
        )
    }
}
