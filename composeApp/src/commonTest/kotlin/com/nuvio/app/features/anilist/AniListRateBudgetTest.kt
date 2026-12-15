package com.nuvio.app.features.anilist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class AniListRateBudgetTest {
    @Test fun defaultAndAdvertisedLimitsAreConservative() {
        var mono = 0L
        val gate = AniListRateBudget { mono }
        gate.complete()
        assertEquals(4_000L, gate.waitMs())
        gate.observe(200, "90", "40", null, null, 100_000L)
        gate.complete()
        assertEquals(2_100L, gate.waitMs())
        gate.observe(200, null, null, null, null, 100_000L)
        gate.complete()
        assertEquals(4_000L, gate.waitMs())
        gate.observe(200, "10", "8", null, null, 100_000L)
        gate.complete()
        assertEquals(12_000L, gate.waitMs())
        gate.observe(200, "invalid", "8", null, null, 100_000L)
        gate.complete()
        assertEquals(12_000L, gate.waitMs())
    }

    @Test fun remainingZeroAndLongerServerDeadlineCannotBeShortened() {
        var mono = 0L
        val gate = AniListRateBudget { mono }
        gate.observe(200, "30", "0", null, null, 100_000L)
        assertEquals(60_000L, gate.blockedForMs())
        gate.observe(429, "30", "0", "120", "280", 100_000L)
        assertEquals(180_000L, gate.blockedForMs())
        gate.observe(429, "30", "0", "1", "101", 100_000L)
        assertEquals(180_000L, gate.blockedForMs())
        mono = 179_999L
        assertEquals(1L, gate.blockedForMs())
        mono++
        assertEquals(0L, gate.blockedForMs())
    }

    @Test fun resetUsesEpochOnlyAtObservation() {
        var mono = 0L
        val gate = AniListRateBudget { mono }
        gate.observe(429, null, null, "30", "200", 100_000L)
        mono = 10_000L
        assertEquals(90_000L, gate.blockedForMs())
        assertEquals(140_000L, gate.retryAtEpochMs(50_000L))
    }

    private fun store() = AniListAuthStore(object : AniListAuthPersistence {
        override fun read(profileId: Int): String? = null
        override fun write(profileId: Int, value: String?) {}
        override fun clear() {}
    }).also { it.authorize("synthetic-token", null, it.scope()) }

    @Test fun publicMediaOmitsBearerAndPrivateEntryField() = runTest {
        val store = store()
        val client = HttpClient(MockEngine { request ->
            assertNull(request.headers[HttpHeaders.Authorization])
            val query = (request.body as TextContent).text
            assertTrue("mediaListEntry" !in query)
            respond("""{"data":{"Media":{"id":42,"idMal":7}}}""")
        }) { expectSuccess = false }
        try {
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            val result = api.mediaByMalId(null, 7)
            assertEquals(42L, result?.first?.id)
            assertNull(result?.second)
        } finally { client.close() }
    }

    @Test fun rateLimitIsNotAutomaticallyRetried() = runTest {
        val store = store()
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            respond("""{"data":null,"errors":[{"status":429,"message":"rate limited"}]}""",
                HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "180"))
        }) { expectSuccess = false }
        try {
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            val error = assertFailsWith<AniListApiException> { api.viewer(store.scope()) }
            assertEquals(280_000L, error.retryAtEpochMs)
            assertFailsWith<AniListApiException> { api.viewer(store.scope()) }
            assertEquals(1, calls)
        } finally { client.close() }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun queuedScopeCannotSendOldOrNewProfileToken() = runTest {
        val store = store()
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            respond("""{"data":{"Viewer":{"id":15,"name":"test"}}}""")
        }) { expectSuccess = false }
        try {
            val api = AniListApiClient(store, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            val scope = store.scope()
            api.viewer(scope)
            val queued = async { assertFailsWith<CancellationException> { api.viewer(scope) } }
            runCurrent()
            store.selectProfile(2)
            store.authorize("other-synthetic-token", null, store.scope())
            queued.await()
            assertEquals(1, calls)
        } finally { client.close() }
    }
}
