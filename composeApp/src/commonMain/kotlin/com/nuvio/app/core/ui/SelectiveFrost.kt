package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

// Same blur radius, base tint and noise-free Haze treatment as the floating navigation bar.
// Keep each source local to the existing artwork; the bar itself remains unchanged.
private val FrostBase = Color(0xFF1C1C1E)
internal val NavigationGlassBlurRadius = 24.dp

internal fun Modifier.selectiveFrostSource(state: HazeState?): Modifier =
    if (state == null) this else hazeSource(state)

private fun Modifier.navigationGlassBackdrop(
    state: HazeState,
    radius: Dp = NavigationGlassBlurRadius,
): Modifier = hazeEffect(state = state) {
    blurRadius = radius
    backgroundColor = FrostBase
    tints = listOf(HazeTint(Color.Transparent))
    noiseFactor = 0f
}

internal fun artworkGlassTint(tint: Color): Color =
    readableArtworkTint(lerp(FrostBase, tint.copy(alpha = 1f), 0.12f), 0.65f)

// Small white labels need a stronger tint than the bar's 55% fill for bright posters.
// Do not apply blur to the label or use an extra image request.
internal fun Modifier.artworkStatusGlass(state: HazeState?, tint: Color = FrostBase): Modifier =
    if (state?.blurEnabled == true) navigationGlassBackdrop(state).background(artworkGlassTint(tint))
    else background(artworkStatusFrost(tint))

// New Episode only: preserve the accent hue while keeping white text readable
// even over a white poster. A small contrast margin covers channel rounding.
internal fun artworkAccentGlassTint(accent: Color): Color =
    readableArtworkTint(lerp(FrostBase, accent.copy(alpha = 1f), 0.85f), 0.75f)

// Keep a contrast margin against the brightest possible sRGB artwork.
// Darken only when necessary; do not increase the requested opacity.
private fun readableArtworkTint(mixed: Color, opacity: Float): Color {
    fun scaled(scale: Float) = Color(
        red = mixed.red * scale,
        green = mixed.green * scale,
        blue = mixed.blue * scale,
        alpha = opacity,
    )
    fun readable(fill: Color) = fill.compositeOver(Color.White).luminance() <= 0.17f
    if (readable(scaled(1f))) return scaled(1f)
    var lower = 0f
    var upper = 1f
    repeat(12) {
        val middle = (lower + upper) / 2f
        if (readable(scaled(middle))) lower = middle else upper = middle
    }
    return scaled(lower)
}

internal fun artworkAccentGlassFallbackStops(fill: Color): List<Color> =
    listOf(fill, fill.copy(alpha = 0.83f))

internal fun Modifier.artworkAccentStatusGlass(state: HazeState?, fill: Color): Modifier =
    if (state?.blurEnabled == true) navigationGlassBackdrop(state).background(fill)
    else background(Brush.verticalGradient(artworkAccentGlassFallbackStops(fill)))

// Smaller artwork badges reuse their existing local Haze source without a border.
internal val StatusBadgeBlurRadius = 14.dp

internal fun softArtworkBadgeTint(tint: Color, semantic: Boolean = false): Color =
    readableArtworkTint(lerp(FrostBase, tint.copy(alpha = 1f), if (semantic) 0.40f else 0.12f), 0.59f)

internal fun softArtworkBadgeFallbackStops(tint: Color, semantic: Boolean = false): List<Color> =
    softArtworkBadgeTint(tint, semantic).let { listOf(it.copy(alpha = 0.65f), it.copy(alpha = 0.72f)) }

@Composable
internal fun Modifier.softArtworkStatusGlass(
    state: HazeState?,
    tint: Color = FrostBase,
    semantic: Boolean = false,
): Modifier {
    return if (state?.blurEnabled == true) {
        val fill = remember(tint, semantic) { softArtworkBadgeTint(tint, semantic) }
        navigationGlassBackdrop(state, StatusBadgeBlurRadius).background(fill)
    } else {
        val brush = remember(tint, semantic) { Brush.verticalGradient(softArtworkBadgeFallbackStops(tint, semantic)) }
        background(brush)
    }
}

// Home hero metadata only: a thin white frost wash over a neutral contrast scrim.
internal fun heroMetaGlassTint(): Color =
    Color.White.copy(alpha = 0.14f).compositeOver(Color.Black.copy(alpha = 0.65f))

@Composable
internal fun Modifier.heroMetaStatusGlass(state: HazeState?): Modifier {
    val fill = remember { heroMetaGlassTint() }
    return if (state?.blurEnabled == true) {
        navigationGlassBackdrop(state, StatusBadgeBlurRadius).background(fill)
    } else background(fill)
}

// Use the CTA's theme stops, but clamp each translucent stop for small white text.
internal fun artworkGradientGlassStops(colors: List<Color>, fallback: Boolean = false): List<Color> =
    colors.ifEmpty { listOf(FrostBase) }.map { color ->
        readableArtworkTint(color.copy(alpha = 1f), 0.68f).let {
            if (fallback) it.copy(alpha = 0.74f) else it
        }
    }.let { if (it.size == 1) listOf(it.first(), it.first()) else it }

@Composable
internal fun Modifier.artworkGradientStatusGlass(state: HazeState?, stops: List<Color>): Modifier {
    val blurEnabled = state?.blurEnabled == true
    val brush = remember(stops, blurEnabled) {
        Brush.linearGradient(artworkGradientGlassStops(stops, fallback = !blurEnabled))
    }
    return if (state?.blurEnabled == true) {
        navigationGlassBackdrop(state, StatusBadgeBlurRadius).background(brush)
    } else background(brush)
}

internal fun Modifier.aniListSyncGlass(state: HazeState?): Modifier =
    (if (state?.blurEnabled == true) navigationGlassBackdrop(state) else this).background(AniListSyncFrost)

// On the flat library surface there is nothing useful to capture. Match the bar's
// neutral glass base + selected accent wash without allocating a blur layer.
internal fun navigationGlassSelectedFill(parent: Color, accent: Color): Color =
    accent.copy(alpha = NuvioTokens.Opacity.selected)
        .compositeOver(FrostBase.copy(alpha = 0.82f).compositeOver(parent))

internal fun artworkStatusFallbackStops(tint: Color): List<Color> {
    val glass = artworkGlassTint(tint)
    return listOf(glass.copy(alpha = 0.70f), glass.copy(alpha = 0.80f))
}

internal fun artworkStatusFrost(tint: Color = FrostBase): Brush =
    Brush.verticalGradient(artworkStatusFallbackStops(tint))

internal val AniListSyncFrost = Brush.verticalGradient(
    listOf(FrostBase.copy(alpha = 0.28f), Color(0xFF101418).copy(alpha = 0.42f)),
)

internal val UnairedEpisodeFrost = Brush.verticalGradient(
    0f to FrostBase.copy(alpha = 0.78f),
    0.32f to FrostBase.copy(alpha = 0.78f),
    0.74f to FrostBase.copy(alpha = 0.24f),
    1f to FrostBase.copy(alpha = 0.34f),
)
