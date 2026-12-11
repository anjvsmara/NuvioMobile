package com.nuvio.app.features.usenet

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsenetDateUrlParityTest {
    @Test
    fun supportedRfcDatesMatchExistingAndroidParser() {
        for (value in listOf(
            "Fri, 21 Nov 2025 15:24:08 +0000",
            "21 Nov 2025 16:24:08 +0100",
            "Fri, 21 Nov 2025 15:24 GMT",
            "Tue, 29 Feb 2000 00:00:00 GMT",
            "Thu, 1 Jan 1970 00:00:00 +1800",
            "Wed, 31 Dec 1969 23:59:59 -1800",
        )) {
            assertEquals(
                ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli(),
                NewznabDates.parse(value),
                value,
            )
        }
    }

    @Test
    fun invalidWeekdayCalendarDateAndOffsetAreRejected() {
        for (value in listOf(
            "Thu, 21 Nov 2025 15:24:08 +0000",
            "Xxx, 21 Nov 2025 15:24:08 GMT",
            "Fri, 30 Feb 2025 15:24:08 +0000",
            "21 Nov 2025 15:24:08 +1801",
            "21 Nov 2025 15:24:08 -1859",
            "21 Nov 2025 15:24:08 EST",
            "yesterday",
        )) assertNull(NewznabDates.parse(value), value)
    }

    @Test
    fun isoEpochAndAirDayRemainSupported() {
        assertEquals(1_763_738_648_000L, NewznabDates.parse("2025-11-21T15:24:08Z"))
        assertEquals(1_763_738_648_000L, NewznabDates.parse("1763738648"))
        assertEquals(1_763_738_648_000L, NewznabDates.parse("1763738648000"))
        assertEquals(1_763_683_200_000L, NewznabDates.day("2025-11-21"))
        assertEquals(951_782_400_000L, NewznabDates.day("2000-02-29"))
        assertNull(NewznabDates.day("2025-02-29"))
        assertNull(NewznabDates.day("2025-11-21T00:00:00Z"))
    }

    @Test
    fun relativeLinksPreserveQueryOrderAndEscapes() {
        val base = checkNotNull(httpUrlOrNull("https://indexer.test/api/v1?apikey=fixture&t=search"))
        assertEquals("https://indexer.test/api/getnzb?id=3", base.resolveLink("getnzb?id=3"))
        assertEquals("https://indexer.test/getnzb", base.resolveLink("../getnzb"))
        assertEquals("https://cdn.test/x.nzb", base.resolveLink("//cdn.test/x.nzb"))
        assertEquals("https://indexer.test/api/v1?id=4", base.resolveLink("?id=4"))
        assertEquals("https://indexer.test/x?q=a%2Fb&z=2&a=1", base.resolveLink("/x?q=a%2Fb&z=2&a=1"))
        assertNull(base.resolveLink("ftp://indexer.test/x.nzb"))
        assertNull(base.resolveLink("javascript:alert(1)"))
    }

    @Test
    fun malformedAuthorityIsNotAcceptedAsHttpLink() {
        for (value in listOf(
            "https://bad host/path",
            "https://[::1]suffix/api",
            "https://[::1]:+80/api",
            "https://x.test:99999/",
            "https://a..b/",
            "ftp://x.test/",
        )) {
            assertNull(httpLinkOrNull(value), value)
            assertNull(httpUrlOrNull(value), value)
        }
        assertEquals("https://indexer.test/path", httpLinkOrNull(" HTTPS://INDEXER.TEST:443/path "))
        assertEquals("https://[::1]/api", httpLinkOrNull("https://[::1]/api"))
    }
}
