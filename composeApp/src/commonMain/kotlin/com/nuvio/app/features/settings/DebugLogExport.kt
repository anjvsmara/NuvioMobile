package com.nuvio.app.features.settings

import com.nuvio.app.core.logging.InAppLogEntry

internal const val ALL_FILTER_VALUE = "__all__"

internal fun filterDebugLogs(
    entries: List<InAppLogEntry>,
    category: String,
    level: String,
): List<InAppLogEntry> = entries.filter { entry ->
    (category == ALL_FILTER_VALUE || entry.category == category) &&
        (level == ALL_FILTER_VALUE || entry.level.label == level)
}

internal fun copyDebugLogsAction(entries: List<InAppLogEntry>, copy: (String) -> Unit): () -> Unit =
    { copy(entries.joinToString(separator = "\n") { it.line }) }
