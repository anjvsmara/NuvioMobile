package com.nuvio.app.features.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.app.core.ui.NuvioTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

internal const val CALENDAR_PRESENTATION_WINDOW_MS = 200L

/**
 * Fixed, bounded window rather than debounce: new emissions never restart
 * the timer. Only presentation is sampled; repository checkpoints are intact.
 */
internal suspend fun <T> collectCalendarPresentationUpdates(
    updates: Flow<T>,
    current: () -> T,
    latest: () -> T,
    publish: (T) -> Unit,
) {
    updates.collect { candidate ->
        if (candidate != current()) {
            delay(CALENDAR_PRESENTATION_WINDOW_MS)
            val value = latest()
            if (value != current()) publish(value)
        }
    }
}

/**
 * Show a valid warm snapshot immediately. A changed scope (including lease
 * or source readiness) discards the previous presentation synchronously.
 * Completion flushes the latest rows without a timer. Watch state and
 * preferences are applied separately by the caller to the displayed rows.
 */
@Composable
internal fun <T> rememberCalendarPresentation(
    latest: T,
    scope: Any,
    active: Boolean,
    completed: Boolean,
): T {
    val newest = rememberUpdatedState(latest)
    var shown by remember(scope, active, completed) { mutableStateOf(latest) }
    LaunchedEffect(scope, active, completed) {
        if (active && !completed) {
            collectCalendarPresentationUpdates(
                updates = snapshotFlow { newest.value },
                current = { shown },
                latest = { newest.value },
                publish = { shown = it },
            )
        }
    }
    return if (active && !completed) shown else latest
}

/** Keep the same URL/cache contract and fade only the loaded image. */
@Composable
internal fun rememberCalendarArtworkRequest(url: String): ImageRequest {
    val context = LocalPlatformContext.current
    return remember(context, url) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(NuvioTokens.Motion.fastMillis)
            .build()
    }
}
