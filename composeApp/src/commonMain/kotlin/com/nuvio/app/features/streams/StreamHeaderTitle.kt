package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySourceMode

/** An ephemeral display context, separate from the playback launch itself. */
internal data class StreamHeaderTitleScope(
    val selection: CalendarSelection,
    val sourceMode: LibrarySourceMode,
)

internal fun captureStreamHeaderScope(profileId: Int): StreamHeaderTitleScope? {
    val selection = CalendarRuntimeRepository.selection.value ?: return null
    val library = LibraryRepository.uiState.value
    if (selection.profileId != profileId ||
        !CalendarRuntimeRepository.isReady(selection) ||
        !LibraryRepository.calendarLibraryReady(profileId, library)
    ) return null
    return StreamHeaderTitleScope(selection, library.sourceMode)
}

internal fun resolveStreamHeaderTitle(
    raw: String,
    parentType: String?,
    parentId: String?,
    library: List<LibraryItem>,
    scopeCurrent: Boolean,
): String {
    if (!scopeCurrent || parentType.isNullOrBlank() || parentId.isNullOrBlank()) return raw
    return library.asSequence()
        .filter { it.type == parentType && it.id == parentId }
        .map { it.name }
        .filter { it.isNotBlank() }
        .distinct()
        .singleOrNull() ?: raw
}

/** No refresh, no mutation and no change to launch.title or stream IDs. */
@Composable
internal fun rememberStreamHeaderTitle(launch: StreamLaunch, launchId: Long): String {
    if (launch.seasonNumber == null || launch.episodeNumber == null) return launch.title
    val scope = StreamLaunchStore.headerScope(launchId) ?: return launch.title
    val selection by CalendarRuntimeRepository.selection.collectAsStateWithLifecycle()
    val library by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val current = selection == scope.selection &&
        scope.selection.profileId == launch.profileId &&
        scope.sourceMode == library.sourceMode &&
        CalendarRuntimeRepository.isReady(scope.selection) &&
        LibraryRepository.calendarLibraryReady(launch.profileId, library)
    return resolveStreamHeaderTitle(
        launch.title, launch.parentMetaType ?: launch.type, launch.parentMetaId, library.items, current,
    )
}
