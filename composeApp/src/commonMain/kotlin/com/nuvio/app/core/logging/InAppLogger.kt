// Adapted from luqmanfadlli/NuvioMobile-Enhanced, GPL-3.0, commit ce591d05ae3486dd5fef1cd750d29ebadb7dc690.
package com.nuvio.app.core.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import com.nuvio.app.features.settings.SentrySettingsStorage

private const val DEFAULT_MAX_LOG_LINES = 3_000
private const val MAX_LOG_MESSAGE_CHARS = 2_000

internal expect fun currentInAppLogTimestamp(): String

enum class InAppLogLevel(val label: String) {
    Debug("Debug"),
    Info("Info"),
    Warn("Warn"),
    Error("Error"),
}

data class InAppLogEntry(
    val timestamp: String,
    val level: InAppLogLevel,
    val tag: String,
    val category: String,
    val message: String,
    val line: String,
)

/**
 * In-memory app log buffer shown from Settings -> Advanced -> Debugging.
 *
 * This is intentionally process-local and non-persistent so playback URLs,
 * headers, or account state are not written to disk.
 */
object InAppLogger {
    val maxRetainedEntries: Int = DEFAULT_MAX_LOG_LINES
    private val enabledState by lazy { MutableStateFlow(SentrySettingsStorage.loadDebugEnabled()) }
    val enabled: StateFlow<Boolean> get() = enabledState.asStateFlow()
    val isEnabled: Boolean get() = enabledState.value
    fun setEnabled(value: Boolean) {
        SentrySettingsStorage.saveDebugEnabled(value)
        enabledState.value = value
        if (value) info("App/Logging", "Debug logging enabled")
    }
    private val sequence = MutableStateFlow(0L)
    fun nextExecutionId(): Long = sequence.updateAndGet { it + 1L }
    private val urlPattern = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val secretPattern = Regex("""(?i)(["']?(?:[\w-]*(?:token|secret|password|api[_-]?key|authorization|cookie|credential|signature|session|clear[_-]?keys|email)[\w-]*)["']?\s*[:=]\s*)(?:"[^"]*"|'[^']*'|[^\s,;}&]+)""")
    private val bearerPattern = Regex("""(?i)\b(?:Bearer|Basic)\s+[^\s,;"']+""")
    private val emailPattern = Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b""")
    private val uuidPattern = Regex("""(?i)\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\b""")
    private val opaqueSegment = Regex("""(?i)(?:[0-9a-f]{16,}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|[a-z0-9_~-]{24,}|[a-z0-9_-]+\.[a-z0-9_-]+\.[a-z0-9_-]+)""")
    private val credentialSegment = Regex("""(?i)(?:token|secret|password|apikey|api_key|auth|authorization|cookie|credential|session|signature|access_token|key|users)""")
    private val sensitiveSegment = Regex("""(?i)(?:token|secret|password|apikey|api_key|authorization|credential|session|signature)""")
    private val safeQueryNames = setOf("s", "q", "query", "search", "page", "language", "lang", "season", "episode", "type", "external_source", "limit", "offset", "sort", "year")
    fun sanitize(message: String): String {
        val noUrls = urlPattern.replace(message) { redactUrl(it.value) }
        val noAuth = bearerPattern.replace(noUrls, "[redacted]")
        val noSecrets = secretPattern.replace(noAuth) { it.groupValues[1] + "[redacted]" }
        return emailPattern.replace(uuidPattern.replace(noSecrets, "[redacted]"), "[redacted-email]")
    }
    fun emit(level: InAppLogLevel, tag: String, message: () -> String) {
        if (isEnabled) log(level, tag, message())
    }

    private val droppedCount = MutableStateFlow(0L)
    internal val droppedEntries: Long get() = droppedCount.value

    private val maxLines = DEFAULT_MAX_LOG_LINES
    private val _entries = MutableStateFlow<List<InAppLogEntry>>(emptyList())
    private val _lines = MutableStateFlow<List<String>>(emptyList())

    val entries: StateFlow<List<InAppLogEntry>> = _entries.asStateFlow()

    /**
     * Backward-compatible text-only view for existing callers.
     */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun debug(tag: String, message: String) = log(InAppLogLevel.Debug, tag, message)
    fun info(tag: String, message: String) = log(InAppLogLevel.Info, tag, message)
    fun warn(tag: String, message: String) = log(InAppLogLevel.Warn, tag, message)
    fun error(tag: String, message: String) = log(InAppLogLevel.Error, tag, message)

    fun log(level: InAppLogLevel, tag: String, message: String) {
        if (!isEnabled) return
        val fullMessage = sanitize(message).trim()
        if (fullMessage.isEmpty()) return
        val trimmedMessage = if (fullMessage.length <= MAX_LOG_MESSAGE_CHARS) {
            fullMessage
        } else {
            fullMessage.take(MAX_LOG_MESSAGE_CHARS) + "… (+${fullMessage.length - MAX_LOG_MESSAGE_CHARS} chars)"
        }

        val timestamp = currentInAppLogTimestamp()
        val safeTag = sanitize(tag).trim().ifEmpty { "App" }
        val line = buildString {
            append(timestamp)
            append(" [")
            append(level.label)
            append("] [")
            append(safeTag)
            append("] ")
            append(trimmedMessage)
        }
        appendEntry(
            InAppLogEntry(
                timestamp = timestamp,
                level = level,
                tag = safeTag,
                category = deriveCategory(safeTag),
                message = trimmedMessage,
                line = line,
            ),
        )
    }

    fun logMpv(platform: String, prefix: String, level: String, message: String) {
        val normalizedLevel = when (level.trim().lowercase()) {
            "fatal", "error" -> InAppLogLevel.Error
            "warn", "warning" -> InAppLogLevel.Warn
            "info", "status" -> InAppLogLevel.Info
            else -> InAppLogLevel.Debug
        }
        val tag = buildString {
            append("MPV")
            val safePlatform = platform.trim()
            if (safePlatform.isNotEmpty()) {
                append('/')
                append(safePlatform)
            }
            val safePrefix = prefix.trim()
            if (safePrefix.isNotEmpty()) {
                append('/')
                append(safePrefix)
            }
        }
        log(normalizedLevel, tag, message)
    }

    fun redactUrl(url: String?, maxLength: Int = 600): String {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return "<empty>"
        val fragmentFree = raw.substringBefore('#')
        val withoutQuery = fragmentFree.substringBefore('?')
        val schemeSeparator = withoutQuery.indexOf("://")
        if (schemeSeparator < 0) return "[url-redacted]"
        val prefix = withoutQuery.take(schemeSeparator + 3)
        if (!prefix.equals("https://", true) && !prefix.equals("http://", true)) return "[url-redacted]"
        val rest = withoutQuery.drop(schemeSeparator + 3)
        val authority = rest.substringBefore('/').substringAfterLast('@')
        val path = rest.substringAfter('/', "")
        // Keep readable diagnostic slugs and resource paths; redact opaque IDs,
        // encoded segments and credentials instead of guessing their meaning.
        var hideNext = false
        val safePath = path.split('/').joinToString("/") { segment ->
            val marker = credentialSegment.matches(segment)
            val hide = hideNext || uuidPattern.containsMatchIn(segment) || (opaqueSegment.matches(segment) && !segment.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+){2,}"))) ||
                sensitiveSegment.containsMatchIn(segment) || segment.contains('%') ||
                segment.contains('@') || segment.contains('=') || segment.length > 100
            hideNext = marker
            if (hide) "[redacted]" else segment
        }
        val query = fragmentFree.substringAfter('?', "")
        val safeQuery = if (query.isEmpty()) "" else query.split('&').joinToString("&", prefix = "?") { entry ->
            val key = entry.substringBefore('=')
            val value = entry.substringAfter('=', "")
            val safeKey = key.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,60}")) } ?: "[redacted-key]"
            val safeValue = key.lowercase() in safeQueryNames && value.length <= 150 &&
                !value.contains('@') && !uuidPattern.containsMatchIn(value) && !opaqueSegment.matches(value) && !sensitiveSegment.containsMatchIn(value)
            safeKey + "=" + if (safeValue) value else "[redacted]"
        }
        val result = prefix + authority + if (rest.contains('/')) "/$safePath$safeQuery" else safeQuery
        return if (result.length <= maxLength) result else result.take(maxLength) + "…"
    }

    fun headerKeys(headers: Map<String, String>?): String {
        val keys = headers.orEmpty().keys
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedBy { it.lowercase() }
        return keys.joinToString(separator = ",").ifBlank { "none" }
    }

    fun throwableSummary(error: Throwable): String {
        val type = error::class.simpleName ?: "Throwable"
        val message = error.message?.trim().orEmpty()
        return if (message.isBlank()) type else "$type: $message"
    }

    fun dump(): String = entries.value.joinToString(separator = "\n") { it.line }

    fun clear() {
        _entries.value = emptyList()
        syncLines(emptyList())
    }

    private fun appendEntry(entry: InAppLogEntry) {
        val previous = _entries.getAndUpdate { current ->
            if (current.size < maxLines) current + entry else current.drop(1) + entry
        }
        if (previous.size == maxLines) droppedCount.update { it + 1 }
        syncLines(_entries.value)
    }

    private fun syncLines(entries: List<InAppLogEntry>) {
        _lines.value = entries.map { it.line }
    }

    private fun deriveCategory(tag: String): String {
        val root = tag.substringBefore('/').substringBefore(':').trim()
        val normalized = root.lowercase()
        return when (normalized) {
            "mpv", "exoplayer", "player", "p2p", "pip" -> "Player"
            "streams", "stream", "debrid" -> "Streams"
            "addons", "addon" -> "Addon"
            "plugins", "plugin", "pluginruntime" -> "Plugin"
            "metadata", "tmdb", "mdblist", "trakt" -> "Metadata"
            "network", "http", "datasource", "supabase" -> "Network"
            "app", "application", "deeplink", "sync", "auth", "profile" -> "App"
            else -> root.toTitleCaseOrDefault("Other")
        }
    }

    private fun String.toTitleCaseOrDefault(default: String): String {
        val value = trim()
        if (value.isEmpty()) return default
        return value.take(1).uppercase() + value.drop(1).lowercase()
    }
}

/**
 * Small Swift/Java friendly facade. Swift calls this as InAppLogBridge.shared.*
 * from MPVPlayerBridge.swift.
 */
object InAppLogBridge {
    fun debug(tag: String, message: String) = InAppLogger.debug(tag, message)
    fun info(tag: String, message: String) = InAppLogger.info(tag, message)
    fun warn(tag: String, message: String) = InAppLogger.warn(tag, message)
    fun error(tag: String, message: String) = InAppLogger.error(tag, message)

    fun mpv(platform: String, prefix: String, level: String, message: String) {
        InAppLogger.logMpv(platform = platform, prefix = prefix, level = level, message = message)
    }
}
