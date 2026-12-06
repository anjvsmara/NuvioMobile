package com.nuvio.app.features.calendar

import com.nuvio.app.core.network.BackendRateLimitCoordinator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarRpcTransportTest {
    private val owner = CalendarCacheOwner("synthetic-account", 2, false, "https://calendar.example")
    private val session = CalendarRpcSession(owner, "synthetic-bearer", "synthetic-api-key")
    private val params = buildJsonObject { put("p_profile_id", 2) }
    private val function = "sync_pull_calendar_series"

    @Test
    fun requestContainsPinnedHeadersAndOnlyExpectedOrigin() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            calls++
            assertEquals("https://calendar.example/rest/v1/rpc/$function", request.url.toString())
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(listOf("Bearer synthetic-bearer"), request.headers.getAll(HttpHeaders.Authorization))
            assertEquals("synthetic-api-key", request.headers["apikey"])
            assertEquals("public", request.headers["Content-Profile"])
            assertEquals(params.toString(), (request.body as TextContent).text)
            respond("[]", HttpStatusCode.OK)
        }) { followRedirects = false; expectSuccess = false }
        try {
            assertEquals("[]", CalendarRpcTransport(client, BackendRateLimitCoordinator())
                .call(owner, session, function, "public", params) { true })
            assertEquals(1, calls)
        } finally { client.close() }
    }

    @Test
    fun redirectAndUnauthorizedAreNotFollowedOrReplayed() = runTest {
        for (status in listOf(HttpStatusCode.TemporaryRedirect, HttpStatusCode.Unauthorized, HttpStatusCode.ServiceUnavailable)) {
            var calls = 0
            val client = HttpClient(MockEngine {
                calls++
                respond("private-server-error", status, headersOf(HttpHeaders.Location, "https://other.example/"))
            }) { followRedirects = false; expectSuccess = false }
            try {
                val error = assertFailsWith<CalendarRpcFailure> {
                    CalendarRpcTransport(client, BackendRateLimitCoordinator())
                        .call(owner, session, function, "public", params) { true }
                }
                assertEquals(status.value, error.status)
                assertEquals(1, calls)
                assertFalse(error.toString().contains("private-server-error"))
                assertFalse(error.toString().contains("synthetic-bearer"))
            } finally { client.close() }
        }
    }

    @Test
    fun wrongOwnerOrInvalidScopeNeverDispatches() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine { calls++; respond("[]") }) { followRedirects = false; expectSuccess = false }
        try {
            val transport = CalendarRpcTransport(client, BackendRateLimitCoordinator())
            assertFailsWith<CancellationException> {
                transport.call(owner, CalendarRpcSession(owner.copy(accountId = "other"), "test", "test"),
                    function, "public", params) { true }
            }
            assertFailsWith<CancellationException> {
                transport.call(owner, session, function, "public", params) { false }
            }
            assertFailsWith<IllegalArgumentException> {
                transport.call(owner, session, function, "public", buildJsonObject { put("p_profile_id", 3) }) { true }
            }
            assertEquals(0, calls)
        } finally { client.close() }
    }

    @Test
    fun scopeChangedDuringResponseCannotPublishBody() = runTest {
        var current = true
        var calls = 0
        val client = HttpClient(MockEngine {
            calls++
            current = false
            respond("[]")
        }) { followRedirects = false; expectSuccess = false }
        try {
            assertFailsWith<CancellationException> {
                CalendarRpcTransport(client, BackendRateLimitCoordinator())
                    .call(owner, session, function, "public", params) { current }
            }
            assertEquals(1, calls)
            assertFalse(current)
        } finally { client.close() }
    }

    @Test
    fun scopeChangedDuringCooldownCannotDispatch() = runTest {
        var now = 0L
        var current = true
        var calls = 0
        val limiter = BackendRateLimitCoordinator({ now }, { delayMs -> now += delayMs; current = false })
        limiter.record("1")
        val client = HttpClient(MockEngine { calls++; respond("[]") }) { followRedirects = false; expectSuccess = false }
        try {
            assertFailsWith<CancellationException> {
                CalendarRpcTransport(client, limiter).call(owner, session, function, "public", params) { current }
            }
            assertEquals(0, calls)
            assertTrue(now >= 1000L)
        } finally { client.close() }
    }
}
