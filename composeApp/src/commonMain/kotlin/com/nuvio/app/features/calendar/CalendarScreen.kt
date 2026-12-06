package com.nuvio.app.features.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.format.firstDayOfWeek
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_empty_subtitle
import nuvio.composeapp.generated.resources.calendar_empty_title
import nuvio.composeapp.generated.resources.calendar_profile_unavailable_title
import nuvio.composeapp.generated.resources.calendar_profile_unavailable_message
import nuvio.composeapp.generated.resources.calendar_title
import nuvio.composeapp.generated.resources.calendar_view_agenda
import nuvio.composeapp.generated.resources.calendar_view_month
import org.jetbrains.compose.resources.stringResource

internal const val CALENDAR_HEADER_KEY = "calendar_header"

@Composable
fun CalendarScreen(
    state: CalendarUiState,
    onBack: () -> Unit,
    onOpenSeries: (CalendarEntry) -> Unit,
    initialViewMode: CalendarViewMode? = null,
    profileUnavailable: Boolean = false,
) {
    var viewMode by remember {
        mutableStateOf(initialViewMode ?: resolveCalendarViewMode(CalendarStorage.loadViewMode(), null))
    }
    var monthIndex by rememberSaveable { mutableIntStateOf(CalendarMonth.of(state.today).index) }
    var selectedDay by rememberSaveable { mutableLongStateOf(state.today) }
    val firstDayOfWeek = remember { firstDayOfWeek() }
    val listState = rememberLazyListState()
    val collapse = remember { MonthCollapse() }
    var headerHeight by remember { mutableIntStateOf(0) }
    // Reserve the Month header/grid during initial loading. Date cells already
    // have fixed bounds, so incoming posters do not insert an entire new panel.
    val showMonth = !profileUnavailable && viewMode == CalendarViewMode.MONTH &&
        (state.isLoading || state.daysByDate.isNotEmpty())

    // Follow the initial date as progressive data replaces rows, until a user gesture.
    var agendaUserScrolled by remember(viewMode) { mutableStateOf(false) }
    val agendaGesture = remember(viewMode) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    agendaUserScrolled = true
                }
                return Offset.Zero
            }
        }
    }
    // Episode artwork and titles can change without changing the date anchor.
    val agendaDates = remember(state.days) { state.days.map { it.epochDay } }
    val agendaTarget = calendarAgendaInitialIndex(
        days = state.days,
        today = state.today,
        refreshComplete = state.hasRefreshed && !state.isRefreshing,
    )

    LaunchedEffect(viewMode, profileUnavailable) {
        if (viewMode == CalendarViewMode.MONTH) {
            collapse.reset()
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(viewMode, agendaTarget, agendaDates, state.isLoading, headerHeight, agendaUserScrolled, profileUnavailable) {
        if (profileUnavailable || viewMode != CalendarViewMode.AGENDA || state.isLoading || agendaUserScrolled ||
            agendaTarget == null || headerHeight <= 0
        ) return@LaunchedEffect

        // Header is item zero. Wait until the new Agenda rows have actually
        // reached LazyColumn, not merely until the repository emitted data.
        val expectedCount = agendaDates.size + 1
        val targetKey = agendaKey(agendaDates[agendaTarget])
        // A loading placeholder can have the same item count as the first
        // actual day. Allow the newly composed rows to be measured first.
        withFrameNanos { }
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it == expectedCount }
        // Cached Today can disappear temporarily as raw data arrives. Do not latch
        // an early success. Reconcile after changes to the dates or target, not
        // after every thumbnail/title update within the same day.
        repeat(2) {
            if (agendaUserScrolled) return@LaunchedEffect
            val layout = listState.layoutInfo
            val headerBottom = layout.visibleItemsInfo.firstOrNull { it.key == CALENDAR_HEADER_KEY }
                ?.let { it.offset + it.size } ?: headerHeight
            val target = layout.visibleItemsInfo.firstOrNull { it.key == targetKey }
            if (target != null && kotlin.math.abs(target.offset - headerBottom) <= 2) return@LaunchedEffect
            listState.scrollToItem(agendaTarget + 1, -headerHeight)
            withFrameNanos { }
        }
    }

    LaunchedEffect(showMonth) {
        if (showMonth) {
            snapshotFlow { listState.isScrollInProgress }.collectLatest { scrolling ->
                if (!scrolling) collapse.settle()
            }
        }
    }

    LaunchedEffect(selectedDay) {
        val pinned = listState.layoutInfo.beforeContentPadding
        if (viewMode == CalendarViewMode.MONTH &&
            (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > pinned)
        ) {
            listState.scrollToItem(0, pinned)
        }
    }

    val selectDay: (Long) -> Unit = { day ->
        selectedDay = day
        monthIndex = CalendarMonth.of(day).index
    }

    NuvioScreen(
        listState = listState,
        modifier = Modifier.testTag("calendar_list").then(when {
            showMonth -> Modifier.nestedScroll(collapse.connection)
            viewMode == CalendarViewMode.AGENDA -> Modifier.nestedScroll(agendaGesture)
            else -> Modifier
        }),
    ) {
        stickyHeader(key = CALENDAR_HEADER_KEY) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(MaterialTheme.nuvio.colors.background)
                        .nuvioConsumePointerEvents(),
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    NuvioScreenHeader(
                        title = stringResource(Res.string.calendar_title),
                        modifier = Modifier.testTag(CALENDAR_HEADER_KEY).onSizeChanged { headerHeight = it.height },
                        onBack = onBack,
                        actions = {
                            ViewModeButton(viewMode) { mode ->
                                viewMode = mode
                                CalendarStorage.saveViewMode(mode.name)
                            }
                        },
                    )
                    if (showMonth) {
                        MonthPanel(
                            state = state,
                            month = CalendarMonth.fromIndex(monthIndex),
                            selectedDay = selectedDay,
                            firstDayOfWeek = firstDayOfWeek,
                            collapse = collapse,
                            onMonthChange = { month ->
                                monthIndex = month.index
                                selectedDay = if (month == CalendarMonth.of(state.today)) state.today else month.firstDay
                            },
                            onDaySelected = selectDay,
                        )
                    }
                }
            }
        }
        when {
            profileUnavailable -> item(key = "calendar_profile_unavailable") {
                Box(Modifier.testTag("calendar_profile_unavailable")) {
                    HomeEmptyStateCard(
                        title = stringResource(Res.string.calendar_profile_unavailable_title),
                        message = stringResource(Res.string.calendar_profile_unavailable_message),
                    )
                }
            }
            state.isLoading -> item(key = "calendar_loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    NuvioLoadingIndicator()
                }
            }
            state.daysByDate.isEmpty() -> item(key = "calendar_empty") {
                HomeEmptyStateCard(
                    title = stringResource(Res.string.calendar_empty_title),
                    message = stringResource(Res.string.calendar_empty_subtitle),
                )
            }
            viewMode == CalendarViewMode.MONTH -> calendarMonthContent(
                state = state,
                selectedDay = selectedDay,
                onDaySelected = selectDay,
                onEntryClick = onOpenSeries,
            )
            else -> calendarAgendaContent(state = state, listState = listState, onEntryClick = onOpenSeries)
        }
    }
}

@Composable
private fun ViewModeButton(mode: CalendarViewMode, onChange: (CalendarViewMode) -> Unit) {
    val target = if (mode == CalendarViewMode.MONTH) CalendarViewMode.AGENDA else CalendarViewMode.MONTH
    IconButton(onClick = { onChange(target) }) {
        Icon(
            imageVector = if (target == CalendarViewMode.AGENDA) Icons.Rounded.ViewAgenda else Icons.Rounded.CalendarMonth,
            contentDescription = stringResource(
                if (target == CalendarViewMode.AGENDA) Res.string.calendar_view_agenda else Res.string.calendar_view_month,
            ),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
