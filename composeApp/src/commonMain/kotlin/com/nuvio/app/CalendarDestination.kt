package com.nuvio.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarRuntimeScreen
import com.nuvio.app.features.calendar.CalendarScreen
import com.nuvio.app.features.calendar.buildCalendarUiState
import com.nuvio.app.features.calendar.calendarToday
import com.nuvio.app.features.calendar.normalizeCalendarBackend
import com.nuvio.app.features.library.LibraryReleaseCalendar
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.navigation.CalendarRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.NuvioNavigator

@Composable
internal fun CalendarDestination(route: CalendarRoute, navController: NuvioNavigator) {
    val selected by CalendarRuntimeRepository.selection.collectAsStateWithLifecycle()
    val auth by AuthRepository.state.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val server by ServerConfigurationRepository.active.collectAsStateWithLifecycle()
    val onBack = rememberGuardedPopBackStack(navController, route)
    val scope = selected?.takeIf {
        profile.activeProfile?.profileIndex == it.profileId &&
            ProfileRepository.activeProfileId == it.profileId &&
            normalizeCalendarBackend(server.backendUrl) == it.backendUrl &&
            profile.activeProfile?.id == it.profileInstanceId &&
            profile.activeProfile?.userId?.let { id -> id.isBlank() || id == it.accountId } == true
    }
    key(scope?.generation, auth is AuthState.Authenticated) {
        when {
            scope != null && CalendarRuntimeRepository.isReady(scope) -> CalendarRuntimeScreen(
                selected = scope,
                onBack = onBack,
                onOpenSeries = { entry ->
                    navController.navigate(DetailRoute(type = entry.contentType, id = entry.contentId, title = entry.name))
                },
            )
            // Preserve cached offline app-gate access, but do not bind a new
            // persistent raw Calendar owner without authenticated account identity.
            scope != null && auth !is AuthState.Authenticated -> {
                val state by remember {
                    LibraryRepository.ensureLoaded()
                    LibraryRepository.uiState
                }.collectAsStateWithLifecycle()
                LibraryReleaseCalendar(
                    items = state.items,
                    onDismiss = onBack,
                    onPosterClick = { item ->
                        if (CalendarRuntimeRepository.selection.value == scope) {
                            navController.navigate(DetailRoute(type = item.type, id = item.id, title = item.name))
                        }
                    },
                )
            }
            else -> CalendarScreen(
                state = buildCalendarUiState(emptyList(), calendarToday(), isRefreshing = false, hasRefreshed = false),
                profileUnavailable = true,
                onBack = onBack,
                onOpenSeries = {},
            )
        }
    }
}
