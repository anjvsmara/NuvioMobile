package com.nuvio.app.features.anilist

import com.nuvio.app.features.calendar.CalendarSelection
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AniListAiringSchedulesTest {
    private fun store() = AniListAuthStore(object : AniListAuthPersistence {
        override fun read(profileId: Int): String? = null
        override fun write(profileId: Int, value: String?) {}
        override fun clear() {}
    }).also { it.authorize("synthetic-token", null, it.scope()) }

    private fun page(number: Int, more: Boolean, rows: String): String =
        """{"data":{"Page":{"pageInfo":{"currentPage":$number,"hasNextPage":$more},"airingSchedules":[$rows]}}}"""

    private fun rows(mediaId: Long, episodes: IntRange) = episodes.joinToString(",") { episode ->
        """{"mediaId":$mediaId,"episode":$episode,"airingAt":${1_796_500_000 + episode}}"""
    }

    @Test
    fun batchesDistinctIdsAndReadsPastSixtyEpisodes() = runTest {
        val authorization = store()
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            val variables = aniListJson.parseToJsonElement((request.body as TextContent).text)
                .jsonObject.getValue("variables").jsonObject
            assertEquals(listOf("169581", "77"), variables.getValue("ids").jsonArray.map { it.jsonPrimitive.content })
            assertEquals((++calls).toString(), variables.getValue("page").jsonPrimitive.content)
            val body = if (calls == 1) page(1, true, rows(169581, 1..50))
                else page(2, false, rows(169581, 51..68))
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val api = AniListApiClient(authorization, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            val schedules = api.airingSchedule(authorization.scope(), listOf(169581, 77, 169581)) { true }
            assertEquals(2, calls)
            assertEquals((1..68).toList(), schedules.getValue(169581).keys.toList())
            assertEquals(emptyMap(), schedules.getValue(77))
        } finally {
            client.close()
        }
    }

    @Test
    fun partialSecondPageDoesNotReturnTheFirstPageAsComplete() = runTest {
        val authorization = store()
        var calls = 0
        val client = HttpClient(MockEngine {
            val body = if (++calls == 1) page(1, true, rows(42, 1..1))
                else """{"data":{"Page":null},"errors":[{"message":"temporary error"}]}"""
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val api = AniListApiClient(authorization, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            assertFailsWith<AniListApiException> {
                api.airingSchedule(authorization.scope(), listOf(42)) { true }
            }
            assertEquals(2, calls)
        } finally {
            client.close()
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun trackingTakesTheNextSlotAndScheduleHonorsSharedRetryAfter() = runTest {
        val authorization = store()
        val calls = mutableListOf<String>()
        val callTimes = mutableListOf<Long>()
        val scheduler = testScheduler
        val mockDispatcher = StandardTestDispatcher(scheduler)
        // Keep the mock transport and the client's virtual clock on the same scheduler.
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = mockDispatcher
                addHandler { request ->
                    val query = aniListJson.parseToJsonElement((request.body as TextContent).text)
                        .jsonObject.getValue("query").jsonPrimitive.content
                    callTimes += scheduler.currentTime
                    if ("airingSchedules" in query) {
                        calls += "schedule"
                        respond("""{"errors":[{"message":"rate limited"}]}""", HttpStatusCode.TooManyRequests,
                            headersOf(HttpHeaders.RetryAfter, "180"))
                    } else {
                        calls += "tracking"
                        respond("""{"data":{"Viewer":{"id":15,"name":"test"}}}""")
                    }
                }
            }
        }
        try {
            val api = AniListApiClient(authorization, client, monotonicNow = { testScheduler.currentTime }) { 100_000L + testScheduler.currentTime }
            api.viewer(authorization.scope())
            val schedule = async {
                assertFailsWith<AniListApiException> {
                    api.airingSchedule(authorization.scope(), listOf(42)) { true }
                }
            }
            runCurrent()
            val tracking = async { api.viewer(authorization.scope()) }
            runCurrent()
            // Both waiters have been scheduled, but no new slot is available yet.
            assertEquals(listOf("tracking"), calls)
            tracking.await()
            val scheduleError = schedule.await()
            val retryAt = scheduleError.retryAtEpochMs ?: 0L
            assertTrue(retryAt >= 280_000L)
            val blocked = assertFailsWith<AniListApiException> { api.viewer(authorization.scope()) }
            assertEquals(listOf("tracking", "tracking", "schedule"), calls)
            assertEquals(3, callTimes.size)
            assertTrue(callTimes.zipWithNext().all { (first, second) -> second - first >= 2_100L })
            assertTrue(retryAt >= 280_000L + callTimes.last())
            assertEquals(scheduleError.retryAtEpochMs, blocked.retryAtEpochMs)
        } finally {
            client.close()
        }
    }

    @Test
    fun cacheBatchesDeduplicatesAndReplacesRemovedSchedulesAfterTtl() = runTest {
        var time = 0L
        val scope = owner(1)
        val calls = mutableListOf<List<Long>>()
        val cache = AniListAiringSchedules(fetch = { _, ids, _ ->
            calls += ids
            ids.associateWith { id ->
                if (time == 0L) mapOf(1 to AniListAiringStamp(id, 1, 1_796_500_000)) else emptyMap()
            }
        }, now = { time })
        val ids = (1L..13L).toList() + 1L
        val expiry = cache.refresh(scope, ids) { true }
        cache.refresh(scope, ids) { true }
        assertEquals(listOf((1L..12L).toList(), listOf(13L)), calls)
        assertEquals(1, cache.state.value.schedules.getValue(1).episodes.size)
        time = expiry
        cache.refresh(scope, listOf(1)) { true }
        assertEquals(3, calls.size)
        assertEquals(emptyMap(), cache.state.value.schedules.getValue(1).episodes)
    }

    @Test
    fun staleResponseCannotPopulateCacheAfterProfileInstanceChanges() = runTest {
        var scope = owner(1)
        val original = scope
        val cache = AniListAiringSchedules(fetch = { _, ids, _ ->
            if (scope == original) scope = owner(2)
            ids.associateWith { emptyMap() }
        })
        assertFailsWith<CancellationException> { cache.refresh(original, listOf(42)) { scope == original } }
        assertTrue(cache.state.value.schedules.isEmpty())
        cache.refresh(scope, listOf(43)) { true }
        assertEquals(scope, cache.state.value.scope)
        assertEquals(setOf(43L), cache.state.value.schedules.keys)
    }

    private fun owner(generation: Long) = AniListAiringScope(
        CalendarSelection(generation, "test-account", 1, "https://test.invalid", "row-$generation"),
        AniListAuthScope(1, generation),
        15,
    )
}
