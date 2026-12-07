package com.nuvio.app.features.calendar

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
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

    private fun state(
        days: List<Long>,
        complete: Boolean,
        counts: Map<Long, Int> = emptyMap(),
    ): CalendarUiState {
        val series = CalendarSeries(
            contentId = "tt1", contentType = "series", name = "Calendar test",
            episodes = days.flatMap { day ->
                List(counts[day] ?: 5) { i ->
                    val number = ((day - today + 8) * 100 + i + 1).toInt()
                    CalendarEpisode("test:$number", 1, number, released = isoDateFromEpochDay(day))
                }
            },
            fetchedAt = 0L, nextRefreshAt = 0L,
        )
        return buildCalendarUiState(listOf(series), today, !complete, complete)
    }

    @Test
    fun progressivePastOnlyThenTodayMovesToTodayBelowHeader() {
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
    fun todaySkeletonReusesAnchorWhenRealEpisodesArrive() {
        val ui = mutableStateOf(state(emptyList(), false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(ui.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        compose.onNodeWithTag("calendar_agenda_loading").assertIsDisplayed()
        val initialTop = compose.onNodeWithTag(agendaKey(today)).fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { ui.value = state(listOf(today - 1, today), false) }
        compose.onNodeWithTag("calendar_agenda_loading").assertDoesNotExist()
        val actualTop = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(actualTop - initialTop) <= 2f, "Today stays in place when its skeleton is replaced")
    }

    @Test
    fun growthInEarlierDayDoesNotMoveTodayEvenWithShortTail() {
        val dates = listOf(today - 1, today)
        val ui = mutableStateOf(state(dates, false, mapOf(today - 1 to 1, today to 1)))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(ui.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        val initialTop = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { ui.value = state(dates, true, mapOf(today - 1 to 9, today to 2)) }
        val updatedTop = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(updatedTop - initialTop) <= 2f, "Earlier rows cannot displace Today")
    }

    @Test
    fun progressiveTodayPrependKeepsAnchorWithMotionEnabled() {
        val dates = listOf(today - 1, today, today + 1)
        val initial = state(dates, false)
        val day = initial.days.first { it.epochDay == today }
        val added = day.entries.first().let { it.copy(key = "new-episode") }
        val updated = day.copy(entries = listOf(added) + day.entries)
        val ui = mutableStateOf(initial)
        val scope = Any()
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    ui.value, onBack = {}, onOpenSeries = {},
                    initialViewMode = CalendarViewMode.AGENDA, agendaMotionScope = scope,
                )
            }
        }
        val target = compose.onNodeWithTag(agendaKey(today))
        val before = target.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle {
            ui.value = initial.copy(
                days = initial.days.map { if (it.epochDay == today) updated else it },
                daysByDate = initial.daysByDate + (today to updated),
            )
        }
        val after = target.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(after - before) <= 2f, "A prepended episode must not displace Today")
    }

    @Test
    fun todayHasScrollableContextBelowHeader() {
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    state(listOf(today - 1, today, today + 1, today + 2), true),
                    onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA,
                )
            }
        }
        val target = compose.onNodeWithTag(agendaKey(today)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithTag(CALENDAR_HEADER_KEY).fetchSemanticsNode().boundsInRoot
        val context = with(compose.density) { 32.dp.toPx() }
        assertTrue(target.top >= header.bottom + context - 2f, "Today should have context below the fixed header")
    }

    @Test
    fun manualScrollToLastShortDayUsesNaturalHeight() {
        val dates = (today - 2..today + 7).toList()
        compose.setContent {
            NuvioTheme {
                CalendarScreen(
                    state(dates, true, dates.associateWith { if (it == dates.last()) 1 else 2 }),
                    onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA,
                )
            }
        }
        val list = compose.onNodeWithTag("calendar_list")
        repeat(10) {
            list.performTouchInput { swipeUp(durationMillis = 600) }
            compose.waitForIdle()
        }
        val last = compose.onNodeWithTag(agendaKey(dates.last())).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val previous = compose.onNodeWithTag(agendaKey(dates[dates.lastIndex - 1])).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val viewport = list.fetchSemanticsNode().boundsInRoot
        assertTrue(last.top > (viewport.top + viewport.bottom) / 2f, "A short last day must not fill the viewport")
        assertTrue(previous.top < last.top, "Earlier content should remain visible at the natural end")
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
        // Today skeleton is the initial anchor, so scroll toward earlier days.
        compose.onNodeWithTag("calendar_list").performTouchInput { swipeDown(durationMillis = 1000) }
        compose.waitForIdle()
        val previousTag = agendaKey(today - 1)
        val before = compose.onNodeWithTag(previousTag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { state.value = state(past + listOf(today, today + 1, today + 2), true) }
        compose.waitForIdle()
        // Earlier days must remain the scroll anchor instead of jumping back.
        val after = compose.onNodeWithTag(previousTag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(kotlin.math.abs(after.top - before.top) <= 2f, "Manual scroll position must survive arrival of Today")
    }

    @Test
    fun futureOnlyUpdatesKeepTodayAtItsMeasuredPosition() {
        val dates = listOf(today - 1, today, today + 1, today + 2)
        val ui = mutableStateOf(state(dates, false))
        compose.setContent {
            NuvioTheme {
                CalendarScreen(ui.value, onBack = {}, onOpenSeries = {}, initialViewMode = CalendarViewMode.AGENDA)
            }
        }
        compose.waitForIdle()
        val tag = agendaKey(today)
        val initialTop = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle { ui.value = state(dates, false, mapOf(today + 1 to 6)) }
        compose.waitForIdle()
        val afterEpisodes = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(afterEpisodes - initialTop) <= 2f, "Future episodes must not displace Today")
        compose.runOnIdle { ui.value = state(dates + (today + 3), true, mapOf(today + 1 to 6)) }
        compose.waitForIdle()
        val afterDay = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(afterDay - initialTop) <= 2f, "A new future day must not displace Today")
    }
}
