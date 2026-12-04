package com.nuvio.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.library.LibraryReleaseCalendar
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.navigation.CalendarRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.NuvioNavigator

@Composable
internal fun CalendarDestination(route: CalendarRoute, navController: NuvioNavigator) {
    val state by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    LibraryReleaseCalendar(
        items = state.items,
        onDismiss = rememberGuardedPopBackStack(navController, route),
        onPosterClick = { item ->
            navController.navigate(DetailRoute(type = item.type, id = item.id, title = item.name))
        },
    )
}
