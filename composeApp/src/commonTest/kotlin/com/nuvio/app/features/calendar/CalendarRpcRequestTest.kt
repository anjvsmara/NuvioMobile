package com.nuvio.app.features.calendar

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CalendarRpcRequestTest {
    @Test
    fun replacesAnyPreviousAuthorizationWithExactlyOnePinnedBearer() {
        val builder = HttpRequestBuilder()
        builder.headers.append(HttpHeaders.Authorization, "Bearer old-test-value")
        builder.headers.append(HttpHeaders.Authorization, "Bearer other-test-value")
        builder.configureCalendarRpcRequest("pinned-test-value", "public", buildJsonObject { put("p_profile_id", 2) })
        assertEquals(listOf("Bearer pinned-test-value"), builder.headers.getAll(HttpHeaders.Authorization))
        assertEquals(HttpMethod.Post, builder.method)
        assertEquals("public", builder.headers["Content-Profile"])
    }

    @Test
    fun blankTokenIsRejectedBeforeBuildingRequest() {
        assertFailsWith<IllegalArgumentException> {
            HttpRequestBuilder().configureCalendarRpcRequest(" ", "public", buildJsonObject {})
        }
    }
}
