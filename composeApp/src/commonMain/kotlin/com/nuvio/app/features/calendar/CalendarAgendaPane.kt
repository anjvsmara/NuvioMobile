package com.nuvio.app.features.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_empty_subtitle
import nuvio.composeapp.generated.resources.calendar_empty_title
import nuvio.composeapp.generated.resources.calendar_title
import org.jetbrains.compose.resources.stringResource

private class AgendaAnchorTracker(var applied: AgendaAnchorRequest?)

/**
 * The header never occupies a lazy item. Today is therefore the actual first
 * visible day at offset zero; resizing days above it cannot pull the viewport
 * toward yesterday. requestScrollToItem schedules an anchor for the next
 * measure, rather than correcting an already presented frame.
 */
@Composable
internal fun CalendarAgendaPane(
    state: CalendarUiState,
    onBack: () -> Unit,
    onOpenSeries: (CalendarEntry) -> Unit,
    onShowMonth: () -> Unit,
    motionScope: Any?,
) {
    val complete = state.hasRefreshed && !state.isRefreshing
    val days = remember(state.days, state.today, complete) {
        calendarAgendaPresentationDays(state.days, state.today, complete)
    }
    val request = remember(days, state.today, complete) {
        calendarAgendaAnchorRequest(days, state.today, complete)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = request?.targetIndex ?: 0)
    val tracker = remember(state.today) { AgendaAnchorTracker(null) }
    var userScrolled by remember(state.today) { mutableStateOf(false) }
    val gesture = remember(state.today) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    userScrolled = true
                }
                return Offset.Zero
            }
        }
    }
    SideEffect {
        val previous = tracker.applied
        if (request == null) {
            tracker.applied = null
        } else if (!userScrolled && request != previous) {
            val layout = listState.layoutInfo
            val aligned = previous != null &&
                !listState.isScrollInProgress &&
                layout.totalItemsCount == previous.structure.size &&
                listState.firstVisibleItemIndex == previous.targetIndex &&
                listState.firstVisibleItemScrollOffset == 0 &&
                layout.visibleItemsInfo.any {
                    it.index == previous.targetIndex && it.key == agendaKey(state.today)
                }
            if (calendarAgendaShouldReanchor(previous, request, state.today, userScrolled, aligned)) {
                listState.requestScrollToItem(request.targetIndex, 0)
            }
            tracker.applied = request
        }
    }

    val tokens = MaterialTheme.nuvio
    // Keep a little scrollable context above the focused day, including when
    // Today is initially the first item and earlier rows arrive later.
    val focusTopPadding = tokens.spacing.listGap + NuvioTokens.Space.s32
    val reserveAnchorSpace = !userScrolled && request != null &&
        request.targetIndex > 0 && days[request.targetIndex].epochDay == state.today
    Column(Modifier.fillMaxSize().background(tokens.colors.background)) {
        NuvioScreenHeader(
            title = stringResource(Res.string.calendar_title),
            modifier = Modifier.testTag(CALENDAR_HEADER_KEY).padding(
                PaddingValues(horizontal = tokens.spacing.screenHorizontal).withVerticalBar(),
            ),
            onBack = onBack,
            actions = { ViewModeButton(CalendarViewMode.AGENDA) { onShowMonth() } },
        )
        NuvioScreen(
            topPadding = focusTopPadding,
            listState = listState,
            modifier = Modifier.weight(1f).testTag("calendar_list").nestedScroll(gesture),
        ) {
            if (days.isEmpty()) {
                item(key = "calendar_empty") {
                    HomeEmptyStateCard(
                        title = stringResource(Res.string.calendar_empty_title),
                        message = stringResource(Res.string.calendar_empty_subtitle),
                    )
                }
            } else {
                calendarAgendaContent(
                    state = state.copy(days = days),
                    listState = listState,
                    reserveAnchorSpace = reserveAnchorSpace,
                    motionScope = motionScope,
                    allowInsertionMotion = !userScrolled,
                    onEntryClick = onOpenSeries,
                )
            }
        }
    }
}
