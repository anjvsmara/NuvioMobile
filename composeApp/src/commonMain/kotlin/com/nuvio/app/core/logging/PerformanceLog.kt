package com.nuvio.app.core.logging

import kotlinx.coroutines.CancellationException
import kotlin.time.TimeSource

/** Use static feature, caller and stage labels only. Never pass request data. */
internal object PerformanceLog {
    fun event(feature: String, caller: String, stage: String, detail: String) {
        InAppLogger.emit(InAppLogLevel.Debug, "$feature/Performance") {
            "caller=$caller stage=$stage $detail dropped_total=${InAppLogger.droppedEntries}"
        }
    }

    inline fun <T> measure(feature: String, caller: String, stage: String, block: () -> T): T {
        if (!InAppLogger.isEnabled) return block()
        val start = TimeSource.Monotonic.markNow()
        var outcome = "complete"
        try {
            return block()
        } catch (error: CancellationException) {
            outcome = "cancelled"
            throw error
        } catch (error: Throwable) {
            outcome = "failed"
            throw error
        } finally {
            event(feature, caller, stage, "count=1 outcome=$outcome elapsed_ms=${start.elapsedNow().inWholeMilliseconds}")
        }
    }
}
