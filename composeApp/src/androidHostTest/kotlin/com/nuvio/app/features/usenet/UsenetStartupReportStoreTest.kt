package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class UsenetStartupReportStoreTest {
    private class MemoryPreferences(initial: String? = null) : UsenetPreferences {
        val values = mutableMapOf<String, String>()
        var reads = 0
        var writes = 0
        var removals = 0

        init {
            if (initial != null) values["lastReport"] = initial
        }

        override fun getString(key: String): String? {
            reads++
            return values[key]
        }

        override fun putString(key: String, value: String) {
            writes++
            values[key] = value
        }

        override fun remove(key: String) {
            removals++
            values.remove(key)
        }
    }

    @Test
    fun existingReportIsRestoredUsingLegacyKey() {
        val preferences = MemoryPreferences("startup 25ms")
        val store = UsenetStartupReportStore()
        val flow = store.latest
        assertEquals("", flow.value)
        store.initialize { preferences }
        assertSame(flow, store.latest)
        assertEquals("startup 25ms", flow.value)
        assertEquals(1, preferences.reads)
        assertEquals(0, preferences.writes)
        assertEquals("usenet_startup_diagnostics", UsenetStartupReports.PREFERENCES)
    }

    @Test
    fun repeatedInitializationDoesNotOpenOrReplaceStorage() {
        val first = MemoryPreferences("first")
        val second = MemoryPreferences("second")
        val store = UsenetStartupReportStore()
        var opens = 0
        store.initialize { opens++; first }
        store.initialize { opens++; second }
        store.save("updated")
        assertEquals(1, opens)
        assertEquals("updated", first.values["lastReport"])
        assertEquals("second", second.values["lastReport"])
        assertEquals(0, second.reads)
    }

    @Test
    fun saveAndClearPreserveOtherPreferenceKeys() {
        val preferences = MemoryPreferences()
        preferences.values["unrelated"] = "keep"
        val store = UsenetStartupReportStore()
        store.initialize { preferences }
        store.save("first")
        store.save("second")
        assertEquals("second", store.latest.value)
        assertEquals("second", preferences.values["lastReport"])
        assertEquals(2, preferences.writes)
        store.clear()
        assertEquals("", store.latest.value)
        assertNull(preferences.values["lastReport"])
        assertEquals("keep", preferences.values["unrelated"])
        assertEquals(1, preferences.removals)
    }

    @Test
    fun preInitializationOperationsDoNotWriteToFutureStorage() {
        val store = UsenetStartupReportStore()
        store.save("memory only")
        assertEquals("memory only", store.latest.value)
        store.clear()
        assertEquals("", store.latest.value)
        store.save("transient")
        val preferences = MemoryPreferences("persisted")
        store.initialize { preferences }
        assertEquals("persisted", store.latest.value)
        assertEquals(0, preferences.writes)
        assertEquals(0, preferences.removals)
    }

    @Test
    fun reconstructedStoreReadsLatestPersistedValueAndClear() {
        val preferences = MemoryPreferences()
        val original = UsenetStartupReportStore()
        original.initialize { preferences }
        original.save("new report")
        val reopened = UsenetStartupReportStore()
        reopened.initialize { preferences }
        assertEquals("new report", reopened.latest.value)
        reopened.clear()
        val afterClear = UsenetStartupReportStore()
        afterClear.initialize { preferences }
        assertEquals("", afterClear.latest.value)
    }
}
