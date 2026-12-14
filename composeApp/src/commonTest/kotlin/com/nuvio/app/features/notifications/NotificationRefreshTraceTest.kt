package com.nuvio.app.features.notifications

import com.nuvio.app.core.logging.InAppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class NotificationRefreshTraceTest {
    @Test
    fun debugOffRunsRefreshWithoutMarkersOrRunId() {
        val wasEnabled = InAppLogger.isEnabled
        try {
            InAppLogger.setEnabled(false)
            InAppLogger.clear()
            val before = InAppLogger.nextExecutionId()
            var runs = 0
            withNotificationRefreshDiagnostics(NotificationRefreshReason.AppRuntime) { mark ->
                assertNull(mark)
                runs++
            }
            assertEquals(1, runs)
            assertEquals(emptyList(), InAppLogger.entries.value)
            assertEquals(before + 1, InAppLogger.nextExecutionId())
        } finally {
            InAppLogger.setEnabled(wasEnabled)
            InAppLogger.clear()
        }
    }

    @Test
    fun debugOnEmitsOnlyStaticMarkersAndCountsForOneRun() {
        val wasEnabled = InAppLogger.isEnabled
        try {
            InAppLogger.setEnabled(true)
            InAppLogger.clear()
            val expectedRun = InAppLogger.nextExecutionId() + 1
            withNotificationRefreshDiagnostics(NotificationRefreshReason.LibraryUnchanged) { marker ->
                val mark = assertNotNull(marker)
                mark(NotificationRefreshStage.Started, 1)
                mark(NotificationRefreshStage.Fanout, 3)
                mark(NotificationRefreshStage.MetadataResolved, 2)
                mark(NotificationRefreshStage.MetadataMissing, 1)
                mark(NotificationRefreshStage.ScheduleReturned, 4)
            }

            val entries = InAppLogger.entries.value
            val stages = listOf("Queued" to 1, "Started" to 1, "Fanout" to 3,
                "MetadataResolved" to 2, "MetadataMissing" to 1, "ScheduleReturned" to 4, "Returned" to 1)
            assertEquals(List(stages.size) { "Notifications/Performance" }, entries.map { it.tag })
            assertEquals(
                stages.map { (stage, count) ->
                    "caller=LibraryUnchanged stage=$stage run=$expectedRun count=$count"
                },
                entries.map { it.message.substringBefore(" dropped_total=") },
            )
        } finally {
            InAppLogger.setEnabled(wasEnabled)
            InAppLogger.clear()
        }
    }

    @Test
    fun queuedCancellationIsRecordedWithoutEnteringTheLock() = runTest {
        val stages = mutableListOf<NotificationRefreshStage>()
        val heldLock = Mutex(locked = true)
        val queued = CompletableDeferred<Unit>()
        val job = launch {
            traceNotificationRefresh(
                emit = {
                    stages += it
                    if (it == NotificationRefreshStage.Queued) queued.complete(Unit)
                },
            ) {
                heldLock.withLock { error("Cancelled refresh must not acquire the lock") }
            }
        }

        queued.await()
        job.cancelAndJoin()
        heldLock.unlock()
        assertEquals(listOf(NotificationRefreshStage.Queued, NotificationRefreshStage.Cancelled), stages)
    }

    @Test
    fun tracingAllowsBothRunsAndPreservesReturnValues() {
        val stages = mutableListOf<NotificationRefreshStage>()
        repeat(2) { value ->
            assertEquals(value, traceNotificationRefresh(stages::add) { value })
        }
        assertEquals(
            List(2) { listOf(NotificationRefreshStage.Queued, NotificationRefreshStage.Returned) }.flatten(),
            stages,
        )
    }

    @Test
    fun failedRunRethrowsOriginalException() {
        val stages = mutableListOf<NotificationRefreshStage>()
        val failure = IllegalStateException("fixture failure")
        assertSame(failure, assertFailsWith<IllegalStateException> {
            traceNotificationRefresh(stages::add) { throw failure }
        })
        assertEquals(listOf(NotificationRefreshStage.Queued, NotificationRefreshStage.Failed), stages)
    }
}
