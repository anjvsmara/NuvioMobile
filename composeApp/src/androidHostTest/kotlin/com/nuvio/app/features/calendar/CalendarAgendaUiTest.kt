package com.nuvio.app.features.calendar

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class CalendarAgendaUiTest {
    @get:Rule val compose = createComposeRule()
    private val today = isoEpochDay("2026-12-06")

    private fun state(days: List<Long>, complete: Boolean): CalendarUiState {
        val series = CalendarSeries(
            contentId = "tt1", contentType = "series", name = "Calendar test",
            episodes = days.flatMap { day ->
                List(5) { i ->
                    val number = ((day - today + 8) * 10 + i + 1).toInt()
                    CalendarEpisode("test:$number", 1, number, released = isoDateFromEpochDay(day))
                }
            },
            fetchedAt = 0L, nextRefreshAt = 0L,
        )
        return buildCalendarUiState(listOf(series), today, !complete, complete)
    }

    @Test
    fun progressivePastOnlyThenTodayMovesToTodayBelowStickyHeader() {
        val past = (today - 7 until today).toList()
        val state = mutableStateOf(state(past, false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(state.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { state.value = state(past + listOf(today, today + 1, today + 2), true) }
        compose.waitForIdle()
        val target = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithTag(CALENDAR_HEADER_KEY).fetchSemanticsNode().boundsInRoot
        assertTrue(target.top >= header.bottom - 2f, "Today should not be hidden under the header")
    }

    @Test
    fun cachedTodayReplacedByProgressivePastRowsReturnsToToday() {
        val past = (today - 7 until today).toList()
        val state = mutableStateOf(state(listOf(today, today + 1, today + 2), false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(state.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed()
        compose.runOnIdle { state.value = state(past, false) }
        compose.waitForIdle()
        compose.runOnIdle { state.value = state(past + listOf(today, today + 1, today + 2), true) }
        compose.waitForIdle()
        val target = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithTag(CALENDAR_HEADER_KEY).fetchSemanticsNode().boundsInRoot
        assertTrue(target.top >= header.bottom - 2f)
    }

    @Test
    fun unavailableProfileNeverShowsStaleCalendarRows() {
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    state(listOf(today), true),
                    onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA,
                    profileUnavailable = true,
                )
            }
        }
        compose.onNodeWithTag("calendar_profile_unavailable").assertIsDisplayed()
        compose.onNodeWithTag(agendaKey(today)).assertDoesNotExist()
    }

    @Test
    fun monthGridIsPresentDuringLoadingAndAfterDataArrives() {
        val state = mutableStateOf(state(emptyList(), false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(state.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.MONTH)
            }
        }
        compose.onNodeWithTag("calendar_month_panel").assertIsDisplayed()
        compose.runOnIdle { state.value = state(listOf(today, today + 1), true) }
        compose.onNodeWithTag("calendar_month_panel").assertIsDisplayed()
    }

    @Test
    fun warmAgendaWithoutTodayShowsNextScheduledDay() {
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    state((today - 7 until today).toList() + listOf(today + 2, today + 4), true),
                    onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA,
                )
            }
        }
        compose.onNodeWithTag(agendaKey(today + 2)).assertIsDisplayed()
    }

    @Test
    fun pastOnlyShortAgendaShowsLastDay() {
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    state(listOf(today - 1), true),
                    onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA,
                )
            }
        }
        compose.onNodeWithTag(agendaKey(today - 1)).assertIsDisplayed()
    }

    @Test
    fun manualScrollBeforeTodayArrivesIsNotOverriddenByAutomaticFocus() {
        val past = (today - 7 until today).toList()
        val state = mutableStateOf(state(past, false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(state.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        compose.onNodeWithTag("calendar_list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.runOnIdle { state.value = state(past + listOf(today, today + 1, today + 2), true) }
        compose.waitForIdle()
        // The target is far from the user's initial past-day gesture. An
        // automatic jump would expose it immediately.
        compose.onNodeWithTag(agendaKey(today)).assertDoesNotExist()
    }
}
