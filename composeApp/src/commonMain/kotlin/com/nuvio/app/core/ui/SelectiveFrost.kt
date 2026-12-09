package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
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

private fun Modifier.navigationGlassBackdrop(state: HazeState): Modifier = hazeEffect(state = state) {
    blurRadius = NavigationGlassBlurRadius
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
