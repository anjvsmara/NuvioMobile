package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

// Only input controls opt into this context; explicit caller surfaces remain supported.
internal val LocalInputSurface = compositionLocalOf<Color?> { null }

@Composable
internal fun inputParentSurface(): Color =
    LocalInputSurface.current ?: MaterialTheme.nuvio.colors.background

// Quiet visual separation, not a claim of WCAG non-text conformance.
internal const val InputFillContrast = 1.25f

/** Retain a recessed neutral fill where possible, including light/custom palettes.
 * Near black, where a darker fill cannot separate, use the shared neutral tonal resolver.
 */
internal fun inputTonalFill(parent: Color, accent: Color): Color {
    val base = parent.copy(alpha = 1f)
    val seed = lerp(base, Color.Black, 0.26f)
    if (choiceContrast(seed, base) >= InputFillContrast) return seed
    if (choiceContrast(Color.Black, base) < InputFillContrast) {
        return tonalChoiceFill(base, accent, selected = false)
    }
    var low = 0f
    var high = 1f
    repeat(12) {
        val mid = (low + high) / 2f
        if (choiceContrast(lerp(seed, Color.Black, mid), base) >= InputFillContrast) high = mid else low = mid
    }
    return lerp(seed, Color.Black, high)
}

/** No resting stroke when the fill is distinct. Retain a readable fallback for an
 * explicitly supplied low-contrast fill; focused/error/disabled indicators are separate.
 */
internal fun inputTonalOutline(fill: Color, parent: Color, accent: Color): Color =
    if (choiceContrast(fill, parent) >= InputFillContrast - 0.01f) Color.Transparent
    else tonalChoiceForeground(fill, accent)

/** Shared opt-in input palette. Keep focus, error and disabled indicators, cursor,
 * selection and caller geometry; correct enabled foregrounds only if unreadable.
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
        unfocusedIndicatorColor = inputTonalOutline(fill, parent, accent),
        focusedLabelColor = tonalChoiceForeground(fill, focusedLabelColor),
        unfocusedLabelColor = tonalChoiceForeground(fill, unfocusedLabelColor),
        focusedTextColor = tonalChoiceForeground(fill, focusedTextColor),
        unfocusedTextColor = tonalChoiceForeground(fill, unfocusedTextColor),
        errorTextColor = tonalChoiceForeground(fill, errorTextColor),
        focusedPlaceholderColor = tonalChoiceForeground(fill, focusedPlaceholderColor),
        unfocusedPlaceholderColor = tonalChoiceForeground(fill, unfocusedPlaceholderColor),
        focusedLeadingIconColor = tonalChoiceForeground(fill, focusedLeadingIconColor),
        unfocusedLeadingIconColor = tonalChoiceForeground(fill, unfocusedLeadingIconColor),
        focusedTrailingIconColor = tonalChoiceForeground(fill, focusedTrailingIconColor),
        unfocusedTrailingIconColor = tonalChoiceForeground(fill, unfocusedTrailingIconColor),
    )
}

/** Standard opaque labeled inputs use an internal Material label. Special fields retain their existing geometry. */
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
        inputParentSurface(),
        MaterialTheme.nuvio.colors.accent,
    ),
) {
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val focus = colors.focusedIndicatorColor
    val scheme = MaterialTheme.colorScheme
    val themed = focus.copy(alpha = 1f) == scheme.primary ||
        focus.copy(alpha = 1f) == MaterialTheme.nuvio.colors.borderFocus
    val useFilledLabel = label != null && supportingText == null &&
        colors.focusedContainerColor.alpha == 1f && colors.unfocusedContainerColor.alpha == 1f &&
        colors.errorContainerColor.alpha == 1f && colors.disabledContainerColor.alpha == 1f
    if (useFilledLabel) {
        val indicator = when {
            isError -> colors.errorIndicatorColor
            !enabled -> colors.disabledIndicatorColor
            focused -> focus
            else -> colors.unfocusedIndicatorColor
        }
        val focusBrush = enhancedAccentBrush(AccentRole.Indicator, enabled && focused && !isError && themed)
        val borderWidth = if (focused && enabled || isError) MaterialTheme.nuvio.borders.medium else 1.dp
        val fieldModifier = when {
            focusBrush != null -> modifier.border(borderWidth, focusBrush, shape)
            indicator != Color.Transparent -> modifier.border(borderWidth, indicator, shape)
            else -> modifier
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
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
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
        return
    }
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
