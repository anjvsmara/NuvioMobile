package com.nuvio.app.features.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Fence obsolete notification work without caching or suppressing valid refreshes. */
internal suspend fun requireNotificationMetadataAdmission(isCurrent: () -> Boolean) {
    currentCoroutineContext().ensureActive()
    if (!isCurrent()) throw CancellationException("Notification refresh superseded")
}

internal suspend fun <T> withNotificationMetadataAdmission(
    isCurrent: () -> Boolean,
    fetch: suspend () -> T,
): T {
    requireNotificationMetadataAdmission(isCurrent)
    val result = fetch()
    requireNotificationMetadataAdmission(isCurrent)
    return result
}
