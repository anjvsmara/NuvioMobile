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
        it.matchesActiveProfile(
            ProfileRepository.activeProfileId,
            profile.activeProfile?.profileIndex,
            profile.activeProfile?.id,
            profile.activeProfile?.userId,
            server.backendUrl,
        )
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
                // Do not feed the legacy screen a stale library while a profile
                // is switching or its effective library source is still loading.
                val input = state
                fun offlineSourceCurrent(): Boolean {
                    val active = ProfileRepository.state.value.activeProfile
                    return AuthRepository.state.value !is AuthState.Authenticated &&
                        CalendarRuntimeRepository.selection.value == scope &&
                        scope.matchesActiveProfile(
                            ProfileRepository.activeProfileId,
                            active?.profileIndex,
                            active?.id,
                            active?.userId,
                            ServerConfigurationRepository.active.value.backendUrl,
                        ) &&
                        LibraryRepository.calendarLibraryReady(scope.profileId, input)
                }
                if (offlineSourceCurrent()) {
                    LibraryReleaseCalendar(
                        items = input.items,
                        onDismiss = onBack,
                        onPosterClick = { item ->
                            if (offlineSourceCurrent()) {
                                navController.navigate(DetailRoute(type = item.type, id = item.id, title = item.name))
                            }
                        },
                    )
                } else {
                    CalendarScreen(
                        state = buildCalendarUiState(
                            emptyList(), calendarToday(), isRefreshing = input.isLoading || !input.isLoaded,
                            hasRefreshed = false,
                        ),
                        profileUnavailable = input.isLoaded && !input.isLoading,
                        onBack = onBack,
                        onOpenSeries = {},
                    )
                }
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
