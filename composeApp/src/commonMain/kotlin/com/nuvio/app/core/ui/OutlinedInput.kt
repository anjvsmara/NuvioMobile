package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation

/** Derive the field fill from its local theme surface, not the active accent hue or fixed black. */
internal fun inputTonalFill(parent: Color, accent: Color): Color =
    if (parent == Color.Black) lerp(parent, accent.copy(alpha = 1f), 0.08f)
    else lerp(parent, Color.Black, 0.26f)

/** Five-percent theme accent over the actual fill, not over the page or card. */
internal fun inputTonalOutline(fill: Color, accent: Color): Color =
    accent.copy(alpha = 0.05f).compositeOver(fill)

/** Shared settings/search input boundary. Preserve caller text, cursor, focus, error
 * and disabled colors; the quiet resting outline supplements the tonal fill.
 */
internal fun TextFieldColors.withTonalInputSurface(
    parent: Color,
    accent: Color,
): TextFieldColors {
    val fill = inputTonalFill(parent, accent)
    return copy(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        disabledContainerColor = fill,
        errorContainerColor = fill,
        unfocusedIndicatorColor = inputTonalOutline(fill, accent),
    )
}

/** Keep functional resting and disabled outlines. Labeled fields keep Material's focus notch. */
@Composable
internal fun NuvioOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = androidx.compose.material3.LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = MaterialTheme.nuvio.shapes.button,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors().withTonalInputSurface(
        MaterialTheme.nuvio.colors.surface,
        MaterialTheme.nuvio.colors.accent,
    ),
) {
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val focus = colors.focusedIndicatorColor
    val scheme = MaterialTheme.colorScheme
    val themed = focus.copy(alpha = 1f) == scheme.primary ||
        focus.copy(alpha = 1f) == MaterialTheme.nuvio.colors.borderFocus
    val brush = enhancedAccentBrush(
        AccentRole.Indicator,
        enabled && focused && !isError && themed && label == null && supportingText == null,
    )
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (brush == null) modifier else modifier.border(MaterialTheme.nuvio.borders.medium, brush, shape),
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = interactions,
        shape = shape,
        colors = colors.copy(
            disabledIndicatorColor = if (isError) colors.errorIndicatorColor else colors.disabledIndicatorColor,
            focusedIndicatorColor = if (brush == null) focus else Color.Transparent,
        ),
    )
}
