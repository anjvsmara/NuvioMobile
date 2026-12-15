package com.nuvio.app.features.player.skip

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.encodedPath
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SimklResolverPolicyTest {
    @Test fun typedQueryUsesOnlySupportedIdentifiers() {
        assertEquals(mapOf("to" to "simkl", "imdb" to "tt123"), simklRedirectQuery("imdb", "tt123", null))
        assertEquals("anime", simklRedirectQuery("mal", "42", null)?.get("type"))
        assertEquals("anime", simklRedirectQuery("kitsu", "42", null)?.get("type"))
        assertEquals("show", simklRedirectQuery("imdb", "tt123", "series")?.get("type"))
        assertNull(simklRedirectQuery("imdb", "tt1&to=watched", null))
        assertNull(simklRedirectQuery("mal", "0", null))
        assertNull(simklRedirectQuery("other", "1", null))
    }

    @Test fun onlyCanonicalTypedLocationsAccepted() {
        assertEquals(SimklRedirectTarget("movies", 42L), parseSimklRedirect("https://simkl.com/movies/42/test", "movie"))
        assertEquals(SimklRedirectTarget("tv", 42L), parseSimklRedirect("https://simkl.com/tv/42/test", "show"))
        assertEquals(SimklRedirectTarget("anime", 42L), parseSimklRedirect("https://simkl.com/anime/42/test", "show"))
        assertNull(parseSimklRedirect("https://simkl.com/anime/42/test", "movie"))
        listOf(null, "https://simkl.com.evil.test/tv/42", "https://simkl.com@evil.test/tv/42", "http://simkl.com/tv/42",
            "https://simkl.com:444/tv/42", "https://simkl.com/search/42", "https://simkl.com/tv/0",
            "https://simkl.com/tv/999999999999999999999999", "https://simkl.com/tv/42/test/episode-1").forEach {
            assertNull(parseSimklRedirect(it, null))
        }
    }

    @Test fun refusalAndRetryAfterAreHonoredWithoutAutomaticRetry() {
        var now = 0L
        val gate = SimklResolverAdmission { now }
        gate.completeRedirect()
        assertEquals(550L, gate.redirectWaitMs())
        now = 550L
        assertEquals(0L, gate.redirectWaitMs())
        gate.recordFailure(429, "7200")
        assertFalse(gate.mayRequest())
        now += 7_199_999
        assertFalse(gate.mayRequest())
        now++
        assertTrue(gate.mayRequest())
        gate.recordFailure(503)
        assertFalse(gate.mayRequest())
        now += 60_000
        assertTrue(gate.mayRequest())
        for (status in listOf(401, 403, 412)) {
            val refused = SimklResolverAdmission { now }
            refused.recordFailure(status)
            now += 86_400_000
            assertFalse(refused.mayRequest())
        }
    }
}

class SimklResolverTransportTest {
    @Test fun redirectStopsAt301WithoutBearer() = runTest {
        var requests = 0
        val target = "https://simkl.com/anime/42/example"
        val client = HttpClient(MockEngine { request ->
            requests++
            assertEquals("api.simkl.com", request.url.host)
            assertEquals("/redirect", request.url.encodedPath)
            assertEquals("simkl", request.url.parameters["to"])
            assertEquals("42", request.url.parameters["mal"])
            assertTrue(request.url.parameters.contains("client_id"))
            assertTrue(request.url.parameters.contains("app-name"))
            assertTrue(request.url.parameters.contains("app-version"))
            assertFalse(request.headers[HttpHeaders.UserAgent].isNullOrBlank())
            assertNull(request.headers[HttpHeaders.Authorization])
            respond("", HttpStatusCode.MovedPermanently, headersOf(HttpHeaders.Location, target))
        }) {
            followRedirects = false
            expectSuccess = false
        }
        try {
            val result = fetchSimklResolverReply(client, "/redirect", mapOf("to" to "simkl", "mal" to "42")) { _, _ ->
                error("301 must not be treated as a rejection")
            }
            assertEquals(target, result.location)
            assertNull(result.body)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }

    @Test fun rejectedRequestReportsRetryAfterAndDoesNotRetry() = runTest {
        var requests = 0
        val failures = mutableListOf<Pair<Int, String?>>()
        val client = HttpClient(MockEngine {
            requests++
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "7200"))
        }) {
            followRedirects = false
            expectSuccess = false
        }
        try {
            val result = fetchSimklResolverReply(client, "/redirect", mapOf("to" to "simkl", "imdb" to "tt123")) { status, retry ->
                failures.add(status to retry)
            }
            assertNull(result.location)
            assertNull(result.body)
            assertEquals(listOf<Pair<Int, String?>>(429 to "7200"), failures)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }
}
