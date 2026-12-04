package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExtraCalendarCacheTest {
    @Test fun cacheExpiryIsThreeHours() {
        assertTrue(calendarCacheIsFresh(1000L, 1000L + CALENDAR_CACHE_TTL_MS - 1L))
        assertFalse(calendarCacheIsFresh(1000L, 1000L + CALENDAR_CACHE_TTL_MS))
        assertFalse(calendarCacheIsFresh(1000L, 999L))
    }

    @Test fun selectedWeekdayUsesActualDate() {
        assertEquals(4, calendarSelectedWeekday("2026-12-04"))
        assertEquals(4, calendarSelectedWeekday("2026-12-11"))
        assertEquals(5, calendarSelectedWeekday("2026-12-12"))
        assertEquals(6, calendarSelectedWeekday("2026-12-13"))
    }
}
