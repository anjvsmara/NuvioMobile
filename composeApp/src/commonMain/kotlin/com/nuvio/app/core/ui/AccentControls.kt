package com.nuvio.app.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material continues to own click, semantics, ripple, elevation and minimum touch size. */
@Composable
internal fun NuvioAccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fill = colors.containerColor
    val accent = fill == scheme.primary || fill == MaterialTheme.nuvio.colors.accent
    val brush = enhancedAccentBrush(AccentRole.Fill, enabled && accent)
    Button(
        onClick = onClick,
        modifier = if (brush == null) modifier else modifier.background(brush, shape),
        enabled = enabled,
        shape = shape,
        colors = if (brush == null) colors else colors.copy(containerColor = Color.Transparent, contentColor = Color.Black),
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

// Material owns the thumb/check animations. Paint the checked fill behind its
// transparent container, centered inside Material's minimum touch target.
private fun Modifier.controlTrack(
    brush: Brush,
    width: Dp,
    height: Dp,
    radius: Dp,
    opacity: State<Float>? = null,
): Modifier = drawBehind {
    val alpha = opacity?.value ?: 1f
    if (alpha <= 0f) return@drawBehind
    val w = width.roundToPx().toFloat()
    val h = height.roundToPx().toFloat()
    drawRoundRect(
        brush = brush,
        topLeft = Offset((size.width - w) / 2, (size.height - h) / 2),
        size = Size(w, h),
        cornerRadius = CornerRadius(radius.toPx()),
        alpha = alpha,
    )
}

@Composable
internal fun NuvioAccentSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val brush = enhancedAccentBrush(
        AccentRole.Fill, enabled && checked && colors.checkedTrackColor == MaterialTheme.colorScheme.primary,
    )
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = if (brush == null) modifier else modifier.controlTrack(brush, 52.dp, 32.dp, 16.dp),
        thumbContent = thumbContent,
        enabled = enabled,
        colors = if (brush == null) colors else colors.copy(
            checkedTrackColor = Color.Transparent,
            checkedThumbColor = Color.Black,
            checkedIconColor = Color.White,
        ),
        interactionSource = interactionSource,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NuvioAccentCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: CheckboxColors = CheckboxDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val brush = enhancedAccentBrush(
        AccentRole.Fill,
        enabled && colors.checkedBoxColor == MaterialTheme.colorScheme.primary &&
            colors.checkedBorderColor == colors.checkedBoxColor,
    )
    val decoration = if (brush == null) modifier else {
        // Match Material's box-in/out effects while its own Canvas animates the check and border.
        val motion = MaterialTheme.motionScheme
        val opacity = animateFloatAsState(
            targetValue = if (checked) 1f else 0f,
            animationSpec = if (checked) motion.defaultEffectsSpec() else motion.fastEffectsSpec(),
            label = "Checkbox gradient",
        )
        modifier.controlTrack(brush, 20.dp, 20.dp, 2.dp, opacity)
    }
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = decoration,
        enabled = enabled,
        colors = if (brush == null) colors else colors.copy(
            checkedBoxColor = Color.Transparent,
            checkedBorderColor = Color.Transparent,
            checkedCheckmarkColor = Color.Black,
        ),
        interactionSource = interactionSource,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NuvioAccentRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: RadioButtonColors = RadioButtonDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    if (!MaterialTheme.appTheme.usesEnhancedAccent || colors.selectedColor != MaterialTheme.colorScheme.primary) {
        RadioButton(selected, onClick, modifier, enabled, colors, interactionSource)
        return
    }
    // Same Material selectable behavior, but outside the paint mask so press/focus ink is not tinted.
    val interaction = if (onClick == null) Modifier else Modifier
        .minimumInteractiveComponentSize()
        .selectable(
            selected = selected,
            enabled = enabled,
            role = Role.RadioButton,
            interactionSource = interactionSource,
            indication = ripple(bounded = false, radius = 20.dp, focusRingShape = CircleShape),
            onClick = onClick,
        )
    RadioButton(
        selected = selected,
        onClick = null,
        modifier = modifier.then(interaction).accentGlyph(enabled && selected),
        enabled = enabled,
        colors = colors,
    )
}

@Composable
internal fun NuvioAccentFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
) {
    val scheme = MaterialTheme.colorScheme
    val fill = colors.selectedContainerColor
    val opaqueAccent = fill == scheme.primary
    val brush = enhancedAccentBrush(
        role = if (opaqueAccent) AccentRole.Fill else AccentRole.Wash,
        active = enabled && selected && (opaqueAccent || fill == scheme.primaryContainer),
        alpha = if (opaqueAccent) 1f else MaterialTheme.nuvio.opacity.selected,
    )
    val shape = FilterChipDefaults.shape
    val decorated = when {
        brush == null -> modifier
        opaqueAccent -> modifier.background(brush, shape)
        else -> modifier.background(fill, shape).background(brush, shape)
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = decorated,
        enabled = enabled,
        shape = shape,
        border = if (selected) FilterChipDefaults.filterChipBorder(enabled, selected) else null,
        colors = if (brush == null) colors else colors.copy(selectedContainerColor = Color.Transparent),
    )
}

@Composable
internal fun NuvioAccentLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
) {
    val brush = enhancedAccentBrush(AccentRole.Indicator, color == MaterialTheme.colorScheme.primary)
    if (brush == null) {
        LinearProgressIndicator(progress, modifier, color, trackColor)
        return
    }
    val strokeCap = ProgressIndicatorDefaults.LinearStrokeCap
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier,
        color = Color.Transparent,
        trackColor = trackColor,
        strokeCap = strokeCap,
        drawStopIndicator = {
            // Keep the native track, gap, sizing and semantics. Draw the Brush in this same Canvas.
            drawAccentProgressSegment(brush, progress(), strokeCap)
            ProgressIndicatorDefaults.drawStopIndicator(
                this, ProgressIndicatorDefaults.LinearTrackStopIndicatorSize, color, strokeCap,
            )
        },
    )
}

private fun DrawScope.drawAccentProgressSegment(brush: Brush, progress: Float, cap: StrokeCap) {
    val fraction = progress.coerceIn(0f, 1f)
    if (fraction.isNaN() || fraction == 0f || size.isEmpty()) return
    val rtl = layoutDirection == LayoutDirection.Rtl
    val start = if (rtl) size.width * (1f - fraction) else 0f
    val end = if (rtl) size.width else size.width * fraction
    val center = size.height / 2f
    val fitsCaps = cap != StrokeCap.Butt && size.height <= size.width
    val inset = if (fitsCaps) center else 0f
    drawLine(
        brush = brush,
        start = Offset(start.coerceIn(inset, size.width - inset), center),
        end = Offset(end.coerceIn(inset, size.width - inset), center),
        strokeWidth = size.height,
        cap = if (fitsCaps) cap else StrokeCap.Butt,
    )
}
