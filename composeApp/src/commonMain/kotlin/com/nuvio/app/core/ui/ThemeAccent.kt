package com.nuvio.app.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier

fun ThemeColorPalette.accentBrush(): Brush =
    if (accentGradient.size >= 2) Brush.linearGradient(accentGradient)
    else SolidColor(accentGradient.firstOrNull() ?: secondary)

// Some accent gradients span both light and dark stops. Keep their decorative
// brush intact while giving overlaid controls a readable background.
internal fun ThemeColorPalette.accentIconBrush(): Brush =
    accentIconBackground?.let(::SolidColor) ?: accentBrush()

// The layer isolates SrcIn from the window background and neighboring content.
fun Modifier.gradientMask(brush: Brush): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(brush = brush, blendMode = BlendMode.SrcIn)
        }

internal val AppTheme.usesEnhancedAccent: Boolean
    get() = when (this) {
        AppTheme.MESSENGER, AppTheme.AMETHYST, AppTheme.BLOSSOM, AppTheme.LAGOON, AppTheme.SUNSET -> true
        else -> false
    }

/** Roles use separate stops so the original palette and theme swatches stay intact. */
internal enum class AccentRole(val minimumLuminance: Float) {
    Fill(0.19f),
    Foreground(0.54f),
    Indicator(0.37f),
    Wash(0f),
}

internal fun Color.withAccentLuminance(minimum: Float): Color {
    if (luminance() >= minimum) return this
    var lower = 0f
    var upper = 1f
    repeat(10) {
        val middle = (lower + upper) / 2
        if (lerp(this, Color.White, middle).luminance() < minimum) lower = middle else upper = middle
    }
    return lerp(this, Color.White, upper)
}

internal fun ThemeColorPalette.accentStops(role: AccentRole): List<Color> =
    accentGradient.map { it.withAccentLuminance(role.minimumLuminance) }

// New Episode status badge uses the same opaque Fill role as the CTA.
internal fun opaqueEpisodeBadgeStops(palette: ThemeColorPalette, enhanced: Boolean, primary: Color): List<Color> =
    (if (enhanced) palette.accentStops(AccentRole.Fill) else listOf(primary))
        .ifEmpty { listOf(primary) }.map { it.copy(alpha = 1f) }

internal fun opaqueEpisodeBadgeTextColor(primary: Color, enhanced: Boolean): Color =
    if (enhanced || primary.copy(alpha = 1f).luminance() >= 0.179f) Color.Black else Color.White

@Composable
internal fun enhancedAccentBrush(
    role: AccentRole,
    active: Boolean = true,
    alpha: Float = 1f,
): Brush? {
    if (!active || !MaterialTheme.appTheme.usesEnhancedAccent) return null
    val palette = MaterialTheme.themePalette
    val stops = remember(palette, role) { palette.accentStops(role) }
    return remember(stops, alpha) {
        Brush.linearGradient(if (alpha == 1f) stops else stops.map { it.copy(alpha = it.alpha * alpha) })
    }
}

@Composable
internal fun Modifier.accentBackground(
    fallback: Color,
    shape: Shape = RectangleShape,
    active: Boolean = true,
    role: AccentRole = AccentRole.Fill,
): Modifier {
    val brush = enhancedAccentBrush(role, active, fallback.alpha)
    return if (brush == null) background(fallback, shape) else background(brush, shape)
}

@Composable
internal fun Modifier.accentOverlay(active: Boolean = true): Modifier =
    enhancedAccentBrush(AccentRole.Fill, active)?.let { background(it) } ?: this

@Composable
internal fun Modifier.accentGlyph(active: Boolean = true): Modifier =
    enhancedAccentBrush(AccentRole.Foreground, active)?.let { gradientMask(it) } ?: this

/** Use a paragraph brush where the foreground consists only of text. */
@Composable
internal fun NuvioAccentText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    active: Boolean = true,
) {
    val brush = enhancedAccentBrush(
        AccentRole.Foreground,
        active && (color == MaterialTheme.colorScheme.primary || color == MaterialTheme.nuvio.colors.accent),
        alpha = color.alpha,
    )
    if (brush == null) {
        Text(text, modifier, color = color, style = style, fontWeight = fontWeight,
            maxLines = maxLines, overflow = overflow)
    } else {
        BasicText(text, modifier, style.copy(brush = brush, fontWeight = fontWeight ?: style.fontWeight),
            maxLines = maxLines, overflow = overflow)
    }
}

@Composable
internal fun Modifier.textButtonAccentIcon(): Modifier =
    accentGlyph(LocalContentColor.current == MaterialTheme.colorScheme.primary)

@Composable
internal fun Modifier.accentBorder(width: Dp, fallback: Color, shape: Shape): Modifier =
    border(themedBorderStroke(width, fallback), shape)

@Composable
internal fun themedBorderStroke(width: Dp, fallback: Color): BorderStroke =
    BorderStroke(width, enhancedAccentBrush(AccentRole.Indicator, alpha = fallback.alpha) ?: SolidColor(fallback))

// Apply the enhanced gradient only when every stop remains legible on this choice fill.
@Composable
internal fun Modifier.choiceAccentGlyph(fill: Color, active: Boolean): Modifier {
    if (!active || !MaterialTheme.appTheme.usesEnhancedAccent) return this
    val palette = MaterialTheme.themePalette
    val readable = remember(palette, fill) {
        val stops = palette.accentStops(AccentRole.Foreground)
        stops.isNotEmpty() && stops.all { choiceContrast(it.compositeOver(fill), fill) >= 4.5f }
    }
    return accentGlyph(readable)
}
