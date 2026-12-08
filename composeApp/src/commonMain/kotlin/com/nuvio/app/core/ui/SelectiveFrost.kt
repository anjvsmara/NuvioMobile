package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// Small, local overlays echo the navigation fallback without a backdrop capture.
private val FrostBase = Color(0xFF1C1C1E)

internal fun artworkStatusFrost(tint: Color = FrostBase): Brush {
    val glass = lerp(FrostBase, tint.copy(alpha = 1f), 0.12f)
    return Brush.verticalGradient(listOf(glass.copy(alpha = 0.78f), glass.copy(alpha = 0.88f)))
}

internal val AniListSyncFrost = Brush.verticalGradient(
    listOf(FrostBase.copy(alpha = 0.28f), Color(0xFF101418).copy(alpha = 0.42f)),
)

internal val UnairedEpisodeFrost = Brush.verticalGradient(
    0f to FrostBase.copy(alpha = 0.78f),
    0.32f to FrostBase.copy(alpha = 0.78f),
    0.74f to FrostBase.copy(alpha = 0.24f),
    1f to FrostBase.copy(alpha = 0.34f),
)
