package com.nuvio.app.core.logging

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PerformanceLogTest {
    @Test
    fun debugGateAndCancellationPreserveTheOperation() {
        val prior = InAppLogger.isEnabled
        InAppLogger.clear()
        try {
            InAppLogger.setEnabled(false)
            assertEquals(42, PerformanceLog.measure("Metadata", "Details", "parse") { 42 })
            assertTrue(InAppLogger.entries.value.isEmpty())

            InAppLogger.setEnabled(true)
            val cancelled = CancellationException("fixture-private-message")
            assertSame(cancelled, assertFailsWith<CancellationException> {
                PerformanceLog.measure("Metadata", "Details", "parse") { throw cancelled }
            })
            val event = InAppLogger.entries.value.last().message
            assertTrue("caller=Details stage=parse count=1 outcome=cancelled" in event)
            assertTrue("dropped_total=" in event)
            assertTrue("fixture-private-message" !in event)
        } finally {
            InAppLogger.setEnabled(prior)
            InAppLogger.clear()
        }
    }

    @Test
    fun countsEvictionsButNotExplicitClear() {
        val prior = InAppLogger.isEnabled
        InAppLogger.clear()
        try {
            InAppLogger.setEnabled(true)
            InAppLogger.clear()
            val before = InAppLogger.droppedEntries
            repeat(InAppLogger.maxRetainedEntries + 2) {
                InAppLogger.debug("Test/Buffer", "fixture entry")
            }
            assertEquals(InAppLogger.maxRetainedEntries, InAppLogger.entries.value.size)
            assertEquals(before + 2, InAppLogger.droppedEntries)
            InAppLogger.clear()
            assertEquals(before + 2, InAppLogger.droppedEntries)
        } finally {
            InAppLogger.setEnabled(prior)
            InAppLogger.clear()
        }
    }
}
