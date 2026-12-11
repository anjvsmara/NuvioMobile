package com.nuvio.app.features.usenet

import java.security.MessageDigest
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsenetTextAndIdParityTest {
    @Test
    fun normalizesUnicodeAndIdentifiesLatinLetters() {
        assertEquals("e\u0301", UsenetText.decomposed("é"))
        assertEquals("é", UsenetText.composed("e\u0301"))
        assertTrue(UsenetText.isLatinLetter('é'))
        assertTrue(UsenetText.isLatinLetter('I'))
        assertFalse(UsenetText.isLatinLetter('1'))
        assertFalse(UsenetText.isLatinLetter('日'))
        assertFalse(UsenetText.isLatinLetter('\u0301'))
    }

    @Test
    fun hashesMatchExistingJvmDigestAndTimeZoneOffset() {
        for (value in listOf("", "abc", "é日本", "release\n123MB")) {
            val expected = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            assertEquals(expected, UsenetText.sha256Hex(value))
        }
        val epoch = 1_763_738_648_000L
        assertEquals(TimeZone.getDefault().getOffset(epoch).toLong(), UsenetText.localOffsetMs(epoch))
    }

    @Test
    fun decimalAndTemplateFixtures() {
        assertEquals("1.50", formatDecimal(1.5, 2))
        assertEquals("1.24", formatDecimal(1.236, 2))
        assertEquals("-1.25", formatDecimal(-1.25, 2))
        assertEquals("3", formatDecimal(2.6, 0))
        assertEquals("B / A / %", fillTemplate("%2\$s / %1\$s / %%", "A", "B"))
        assertEquals("A B", fillTemplate("%s %s", "A", "B"))
    }

    @Test
    fun lruReadsAndUpdatesRefreshEvictionOrder() {
        val cache = LruMap<String, Int>(2)
        cache["a"] = 1
        cache["b"] = 2
        assertEquals(1, cache["a"])
        cache["c"] = 3
        assertNull(cache["b"])
        cache["a"] = 4
        cache["d"] = 5
        assertNull(cache["c"])
        assertEquals(4, cache.remove("a"))
        assertEquals(1, cache.size)
        cache.clear()
        assertEquals(0, cache.size)
    }

    @Test
    fun episodeIdAndEligibilityRemainUnchanged() {
        assertEquals(1 to 2, episodeNumbers("tt123:1:2"))
        assertEquals(0 to 3, episodeNumbers("tmdb:10:0:3"))
        assertEquals(null to null, episodeNumbers("tmdb:10"))
        assertEquals(5, absoluteAnimeEpisodeNumber(" ANILIST:12:5 "))
        assertEquals("ANILIST:12", animeMetaId(" ANILIST:12:5 ", true))
        assertEquals("MAL:12", animeMetaId("MAL:12", false))
        assertNull(absoluteAnimeEpisodeNumber("anilist:bad:5"))
        assertTrue(builtInUsenetCanSearch("series", "tt123:0:1"))
        assertFalse(builtInUsenetCanSearch("series", "tt123:0:0"))
        assertFalse(builtInUsenetCanSearch("series", "tt123"))
        assertFalse(builtInUsenetCanSearch("other", "tt123"))
    }
}
