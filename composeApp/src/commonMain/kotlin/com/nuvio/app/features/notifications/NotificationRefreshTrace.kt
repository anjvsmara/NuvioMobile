package com.nuvio.app.features.notifications

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.PerformanceLog
import kotlinx.coroutines.CancellationException

internal enum class NotificationRefreshReason {
    LibraryNotLoaded, LibraryChanged, LibraryUnchanged,
    InitialAuthorization, ProfileAuthorization, SettingsSync, ManualEnable, AppRuntime,
}

internal enum class NotificationRefreshStage {
    Queued, Started, Fanout, MetadataResolved, MetadataMissing, ScheduleReturned, ScheduleFailed,
    Returned, Cancelled, Failed,
}

internal inline fun <T> traceNotificationRefresh(
    emit: (NotificationRefreshStage) -> Unit,
    block: () -> T,
): T {
    emit(NotificationRefreshStage.Queued)
    val result = try {
        block()
    } catch (error: CancellationException) {
        emit(NotificationRefreshStage.Cancelled)
        throw error
    } catch (error: Throwable) {
        emit(NotificationRefreshStage.Failed)
        throw error
    }
    emit(NotificationRefreshStage.Returned)
    return result
}

internal inline fun withNotificationRefreshDiagnostics(
    reason: NotificationRefreshReason,
    refresh: (((NotificationRefreshStage, Int) -> Unit)?) -> Unit,
) {
    if (!InAppLogger.isEnabled) {
        refresh(null)
        return
    }

    val run = InAppLogger.nextExecutionId()
    val mark: (NotificationRefreshStage, Int) -> Unit = { stage, count ->
        PerformanceLog.event("Notifications", reason.name, stage.name, "run=$run count=$count")
    }
    traceNotificationRefresh(emit = { mark(it, 1) }) { refresh(mark) }
}
