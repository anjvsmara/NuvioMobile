package com.nuvio.app.features.settings

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio

internal fun settingsTonalFill(parent: Color, accent: Color, selected: Boolean): Color =
    if (selected) lerp(parent, accent, 0.24f) else lerp(parent, Color.Black, 0.26f)

// Only the four approved integration/poster inputs opt in. Native text-field
// shape, notch, focus/error states, keyboard and accessibility remain intact.
@Composable
internal fun tonalSettingsInputColors(): TextFieldColors {
    val tokens = MaterialTheme.nuvio
    val fill = settingsTonalFill(tokens.colors.surface, tokens.colors.accent, selected = false)
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        disabledContainerColor = fill,
        errorContainerColor = fill,
        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
    )
}

@Composable
internal fun TonalDetailOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(NuvioTokens.Radius.md),
        color = settingsTonalFill(tokens.colors.surface, tokens.colors.accent, selected),
        contentColor = if (selected) tokens.colors.textPrimary else tokens.colors.textMuted,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(
                horizontal = NuvioTokens.Space.s12,
                vertical = tokens.components.chipVerticalPadding,
            ),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TonalPosterOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        // Let Material paint its actual chip surface inside the minimum interactive bounds.
        colors = FilterChipDefaults.filterChipColors(
            containerColor = settingsTonalFill(tokens.colors.surface, tokens.colors.accent, selected = false),
            selectedContainerColor = settingsTonalFill(tokens.colors.surface, tokens.colors.accent, selected = true),
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
    )
}
