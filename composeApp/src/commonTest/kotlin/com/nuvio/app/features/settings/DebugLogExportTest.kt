package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry
import com.nuvio.app.core.logging.InAppLogLevel
import com.nuvio.app.core.logging.InAppLogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DebugLogExportTest {
    @Test
    fun copyJoinsFilteredSnapshotOnlyOnClickWithoutViewerLimits() {
        val longLine = "x".repeat(1_500)
        val redacted = InAppLogger.sanitize("authorization=fixture-secret")
        val targetEntries = List(501) { index ->
            entry(InAppLogLevel.Info, "Metadata", "$index $longLine $redacted")
        }
        val filtered = filterDebugLogs(
            listOf(entry(InAppLogLevel.Warn, "Metadata", "wrong level")) +
                targetEntries + entry(InAppLogLevel.Info, "Network", "wrong category"),
            category = "Metadata",
            level = "Info",
        )
        var reads = 0
        val observed = object : AbstractList<InAppLogEntry>() {
            override val size: Int get() = filtered.size
            override fun get(index: Int): InAppLogEntry {
                reads++
                return filtered[index]
            }
        }
        var clipboard: String? = null
        val click = copyDebugLogsAction(observed) { clipboard = it }

        assertEquals(0, reads)
        assertEquals(null, clipboard)

        click()
        val text = assertNotNull(clipboard)
        assertEquals(501, reads)
        assertEquals(targetEntries.joinToString("\n") { it.line }, text)
        assertTrue(text.contains("[redacted]"))
        assertTrue("fixture-secret" !in text)
    }

    @Test
    fun allFiltersKeepOrderAndEmptyCopyHasNoSeparator() {
        val entries = listOf(
            entry(InAppLogLevel.Warn, "Network", "first"),
            entry(InAppLogLevel.Debug, "Metadata", "second"),
        )
        assertEquals(entries, filterDebugLogs(entries, ALL_FILTER_VALUE, ALL_FILTER_VALUE))
        var copied = "old"
        copyDebugLogsAction(emptyList()) { copied = it }()
        assertEquals("", copied)
    }

    private fun entry(level: InAppLogLevel, category: String, line: String) =
        InAppLogEntry("00:00", level, category, category, line, line)
}
