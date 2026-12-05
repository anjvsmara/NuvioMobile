package com.nuvio.app.features.plugins.runtime

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.InAppLogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlin.time.TimeSource

internal class PluginDebugTrace(scraperId: String) {
    private val id = InAppLogger.nextExecutionId()
    private val name = scraperId.substringAfterLast(':').take(80)
    private val start = TimeSource.Monotonic.markNow()
    private val requests = MutableStateFlow(0)
    private val success = MutableStateFlow(0)
    private val failure = MutableStateFlow(0)
    private val executionFailure = MutableStateFlow(false)
    fun markFailed() { executionFailure.value = true }
    val failed: Boolean get() = executionFailure.value
    private val repositoryId = scraperId.substringBeforeLast(':', "").hashCode().toUInt().toString(16)
    fun beginRequest(): Int = requests.updateAndGet { it + 1 }
    fun finishRequest(ok: Boolean) {
        if (ok) success.update { it + 1 } else failure.update { it + 1 }
    }
    fun write(level: InAppLogLevel, section: String, message: () -> String) {
        InAppLogger.emit(level, "Plugin/" + section) { "[$name#$id repo=$repositoryId] " + message() }
    }
    fun summary(): String = "elapsed=${start.elapsedNow().inWholeMilliseconds}ms requests=${requests.value} httpSuccess=${success.value} httpFailed=${failure.value}"
}
