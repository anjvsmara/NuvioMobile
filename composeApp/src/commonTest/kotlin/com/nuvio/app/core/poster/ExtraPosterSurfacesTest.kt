package com.nuvio.app.core.poster

import com.nuvio.app.features.calendar.CalendarCacheOwner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ExtraPosterSurfacesTest {
    @Test
    fun recordRoundTripsAllIndependentOptInsAndRejectsMalformedValues() {
        val pattern = "https://example.com/{id}?type={type}&shape={shape}"
        for (surfaces in listOf(emptySet(), setOf(ExtraPosterSurface.CALENDAR), setOf(ExtraPosterSurface.JUMP), ExtraPosterSurface.entries.toSet())) {
            val record = ExtraPosterSurfaceRecord(pattern, surfaces)
            assertEquals(record, ExtraPosterSurfaceRecord.decode(record.encode()))
        }
        assertNull(ExtraPosterSurfaceRecord.decode(null))
        assertNull(ExtraPosterSurfaceRecord.decode(setOf("calendar")))
        assertNull(ExtraPosterSurfaceRecord.decode(setOf("pattern:a", "pattern:b", "calendar")))
        assertEquals(emptySet(), ExtraPosterSurfaceRecord.decode(setOf("pattern:$pattern", "unknown"))?.surfaces)
    }

    @Test
    fun ownerKeySeparatesAccountBackendProfileAndReusedIndex() {
        val a = CalendarCacheOwner("test-account", 1, false, "https://server.example", "first")
        for (other in listOf(a.copy(accountId = "other"), a.copy(profileId = 2), a.copy(backendUrl = "https://other.example"), a.copy(profileInstanceId = "second"), a.copy(isAnonymous = true))) {
            assertNotEquals(extraPosterOwnerKey(a), extraPosterOwnerKey(other))
        }
    }

    @Test
    fun resolveKnownIdsPreservesFallbackAndRejectsMissingRequiredIds() {
        val pattern = "https://example.com/{id}?shape={shape}"
        val url = resolveExtraPosterUrl(pattern, "kitsu:42", "series", "poster")
        assertEquals("https://example.com/kitsu:42?shape=poster", url)
        assertEquals(ExtraPosterArtwork(url!!, "raw"), extraPosterArtwork(url, "raw"))
        assertNull(extraPosterArtwork(url, url))
        assertNull(resolveExtraPosterUrl("https://example.com/{imdb_id}", "kitsu:42", "series", "poster"))
        assertNull(resolveExtraPosterUrl("https://example.com/{id}", "kitsu:42", "series", "landscape"))
        assertEquals("https://example.com/kitsu:42?shape=landscape", resolveExtraPosterUrl(pattern, "kitsu:42", "series", "landscape"))
        assertNull(resolveExtraPosterUrl("file:///tmp/{id}", "kitsu:42", "series", "poster"))
    }
}
