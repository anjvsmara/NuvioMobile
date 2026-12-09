package com.nuvio.app.features.calendar

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.nuvio.app.core.poster.LocalExtraPosterPreference
import com.nuvio.app.core.poster.rememberExtraPosterPreference
import nuvio.composeapp.generated.resources.Res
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
    agendaMotionScope: Any? = null,
) {
    val preference = rememberExtraPosterPreference()
    CompositionLocalProvider(LocalExtraPosterPreference provides preference) {
        CalendarPhoneLayout(state, onBack, onOpenSeries, initialViewMode, profileUnavailable, agendaMotionScope)
    }
}

@Composable
internal fun ViewModeButton(mode: CalendarViewMode, onChange: (CalendarViewMode) -> Unit) {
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
