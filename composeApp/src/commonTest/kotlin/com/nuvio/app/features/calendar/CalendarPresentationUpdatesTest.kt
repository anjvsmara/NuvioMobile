package com.nuvio.app.features.calendar

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarPresentationUpdatesTest {
    @Test
    fun burstsPublishNewestWithoutRestartingWindow() = runTest {
        val updates = MutableStateFlow(0)
        var shown = 0
        val published = mutableListOf<Int>()
        val job = launch {
            collectCalendarPresentationUpdates(updates, { shown }, { updates.value }) {
                shown = it
                published += it
            }
        }
        runCurrent()
        updates.value = 1
        runCurrent()
        advanceTimeBy(100)
        updates.value = 2
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertEquals(listOf(2), published)
        updates.value = 3
        runCurrent()
        advanceTimeBy(CALENDAR_PRESENTATION_WINDOW_MS)
        runCurrent()
        assertEquals(listOf(2, 3), published)
        job.cancelAndJoin()
    }

    @Test
    fun cancellationDiscardsPendingPresentation() = runTest {
        val updates = MutableStateFlow("old")
        var shown = "old"
        val job = launch {
            collectCalendarPresentationUpdates(updates, { shown }, { updates.value }) { shown = it }
        }
        runCurrent()
        updates.value = "pending"
        runCurrent()
        job.cancelAndJoin()
        advanceTimeBy(CALENDAR_PRESENTATION_WINDOW_MS)
        runCurrent()
        assertEquals("old", shown)
    }
}
