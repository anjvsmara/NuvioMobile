package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryReleaseCalendarTest {
    @Test fun acceptsOnlyExactValidDates() {
        assertEquals("2024-02-29", parseLibraryCalendarDate("2024-02-29T12:00:00Z")?.iso)
        assertNull(parseLibraryCalendarDate("2026"))
        assertNull(parseLibraryCalendarDate("2026-02-29"))
        assertNull(parseLibraryCalendarDate("2026-12-32"))
    }
    @Test fun mondayFirstAndMonthNavigation() {
        val month = LibraryCalendarMonth(2026, 12)
        val cells = libraryCalendarCells(month)
        assertEquals(35, cells.size)
        assertEquals(42, libraryCalendarCells(LibraryCalendarMonth(2026, 3)).size)
        assertEquals(28, libraryCalendarCells(LibraryCalendarMonth(2027, 2)).size)
        assertNull(cells[0])
        assertEquals("2026-12-01", cells[1]?.iso)
        assertEquals("2027-01", month.next().key)
        assertEquals("2026-11", month.previous().key)
    }
}
