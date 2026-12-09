package com.nuvio.app.features.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.time.isoDateFromEpochDay
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.skeleton
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_today
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.accentGlyph

private const val PAST_DAY_ALPHA = 0.55f
private val DayPadding = 10.dp

internal fun LazyListScope.calendarAgendaContent(
    state: CalendarUiState,
    listState: LazyListState,
    reserveAnchorSpace: Boolean,
    motionScope: Any?,
    allowInsertionMotion: Boolean,
    onEntryClick: (CalendarEntry) -> Unit,
) {
    val todayIso = isoDateFromEpochDay(state.today)
    itemsIndexed(state.days, key = { _, day -> agendaKey(day.epochDay) }) { index, day ->
        Row(
            // Only automatic Today positioning may reserve extra tail space.
            // Manual scrolling uses natural row heights and normal end clamping.
            modifier = Modifier
                .then(
                    if (reserveAnchorSpace && index == state.days.lastIndex) Modifier.fillParentMaxHeight()
                    else Modifier,
                )
                .testTag(agendaKey(day.epochDay))
                .fillMaxWidth().padding(vertical = DayPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DateBadge(
                epochDay = day.epochDay,
                today = state.today,
                modifier = Modifier
                    .width(52.dp)
                    .pinnedInDay(listState, agendaKey(day.epochDay))
                    .padding(top = 4.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (day.entries.isEmpty()) {
                    // Only the temporary Today placeholder has no entries.
                    Column(
                        modifier = Modifier.testTag("calendar_agenda_loading").fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        repeat(4) { CalendarAgendaSkeletonRow() }
                    }
                }
                val trackInsertions = motionScope != null && day.epochDay == state.today
                val history = if (trackInsertions) remember(motionScope) { AgendaEntryHistory() } else null
                val entries = day.entries
                val entryKeys = if (history != null) remember(entries) { entries.map { it.key } } else emptyList()
                val inserted = remember(history, entryKeys) {
                    history?.insertions(entryKeys, allowInsertionMotion && !listState.isScrollInProgress).orEmpty()
                }
                if (history != null) SideEffect { history.commit(entryKeys) }
                day.entries.forEach { entry ->
                    key(entry.key) {
                        val entrance = if (trackInsertions) {
                            key(motionScope) {
                                agendaInsertionMotion(entry.key in inserted, allowInsertionMotion)
                            }
                        } else Modifier
                        CalendarEpisodeRow(
                            entry = entry,
                            todayIso = todayIso,
                            blurUnwatched = state.blurUnwatchedEpisodes && entry.key !in state.watchedKeys,
                            useEpisodeThumbnails = state.useEpisodeThumbnails,
                            onClick = { onEntryClick(entry) },
                            thumbnailWidth = 104.dp,
                            modifier = entrance,
                            agendaMotionScope = motionScope,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarAgendaSkeletonRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(104.dp).aspectRatio(16f / 9f)
                .skeleton(RoundedCornerShape(10.dp)),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            SkeletonBlock(modifier = Modifier.fillMaxWidth(0.92f), height = 16.dp)
            SkeletonBlock(modifier = Modifier.fillMaxWidth(0.68f), height = 12.dp)
            SkeletonBlock(width = 70.dp, height = 14.dp)
        }
    }
}

internal fun agendaKey(epochDay: Long): String = "calendar_agenda_$epochDay"

private fun LazyListLayoutInfo.contentTop(): Int =
    visibleItemsInfo.firstOrNull { it.key == CALENDAR_HEADER_KEY }?.let { it.offset + it.size } ?: viewportStartOffset

private fun Modifier.pinnedInDay(listState: LazyListState, key: Any): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val info = listState.layoutInfo
        val day = info.visibleItemsInfo.firstOrNull { it.key == key }
        val offset = if (day == null) {
            0
        } else {
            val room = (day.size - DayPadding.roundToPx() * 2 - placeable.height).coerceAtLeast(0)
            (info.contentTop() - day.offset).coerceIn(0, room)
        }
        placeable.placeRelative(0, offset)
    }
}

@Composable
internal fun DateBadge(epochDay: Long, today: Long, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.nuvio.colors
    val isToday = epochDay == today
    val weekday = if (isToday) stringResource(Res.string.calendar_today) else rememberDateText(epochDay, "EEE")
    val month = rememberDateText(epochDay, "MMM")
    val dayNumber = remember(epochDay) { isoDateFromEpochDay(epochDay).substring(8, 10).trimStart('0') }
    Column(
        modifier = modifier.alpha(if (epochDay < today) PAST_DAY_ALPHA else 1f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = weekday.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.accentGlyph(active = isToday),
            color = if (isToday) colors.accent else colors.textMuted,
            maxLines = 1,
        )
        Text(
            text = dayNumber,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.accentGlyph(active = isToday),
            color = if (isToday) colors.accent else colors.textPrimary,
            maxLines = 1,
        )
        Text(
            text = month.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
            maxLines = 1,
        )
    }
}
