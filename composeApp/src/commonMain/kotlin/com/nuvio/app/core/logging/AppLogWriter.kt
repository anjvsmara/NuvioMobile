// Logging coverage inspired by luqmanfadlli/NuvioMobile-Enhanced (GPL-3.0); upstream behavior retained.
package com.nuvio.app.core.logging

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import kotlinx.coroutines.flow.MutableStateFlow

/** Forward existing repository diagnostics without changing their execution paths. */
internal object AppLogWriter : LogWriter() {
    private val installed = MutableStateFlow(false)
    fun install() {
        if (installed.compareAndSet(false, true)) Logger.addLogWriter(this)
    }

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        if (!InAppLogger.isEnabled) return
        // Plugin console/fetch already has correlated diagnostics; avoid duplicates.
        val category = when {
            tag.contains("Plugin", ignoreCase = true) -> return
            tag.contains("Addon", ignoreCase = true) -> "Addon"
            tag.contains("Meta", ignoreCase = true) || tag.contains("Tmdb", ignoreCase = true) || tag.contains("MdbList", ignoreCase = true) -> "Metadata"
            tag.contains("Stream", ignoreCase = true) || tag.contains("Debrid", ignoreCase = true) -> "Streams"
            tag.contains("Player", ignoreCase = true) || tag.contains("MPV", ignoreCase = true) -> "Player"
            tag.contains("Network", ignoreCase = true) || tag.contains("Http", ignoreCase = true) -> "Network"
            else -> return // Unknown account/auth/raw-data logs must not be exposed.
        }
        // Existing diagnostic messages sometimes include JSON responses or credentials.
        if (message.contains("raw payload", true) || message.contains("response body", true) ||
            message.contains("payload=", true) || message.contains("first 500 chars", true) ||
            message.contains("Bearer ", true) || message.contains("cookie", true) ||
            message.contains("token", true) || message.contains("password", true) ||
            message.contains("apiKey", true) || message.contains("api_key", true)) return
        val level = when (severity) {
            Severity.Verbose, Severity.Debug -> InAppLogLevel.Debug
            Severity.Info -> InAppLogLevel.Info
            Severity.Warn -> InAppLogLevel.Warn
            else -> InAppLogLevel.Error
        }
        InAppLogger.emit(level, "$category/$tag") {
            message + (throwable?.let { " errorType=" + (it::class.simpleName ?: "Throwable") } ?: "")
        }
    }
}
