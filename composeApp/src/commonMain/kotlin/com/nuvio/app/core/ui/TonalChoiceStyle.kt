package com.nuvio.app.core.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

// Only opt-in choice controls consume this context. Other UI is unaffected.
internal val LocalTonalChoiceParent = compositionLocalOf<Color?> { null }

// Quiet fill separation targets, not a claim of accessibility conformance.
internal const val InactiveChoiceContrast = 1.25f
internal const val ActiveChoiceContrast = 1.65f

internal fun choiceContrast(first: Color, second: Color): Float {
    val a = first.luminance()
    val b = second.luminance()
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

// Parent is the known opaque surface behind the control. No screenshot sampling.
internal fun tonalChoiceFill(parent: Color, accent: Color, selected: Boolean): Color {
    val base = parent.copy(alpha = 1f)
    val endpoint = if (choiceContrast(Color.White, base) >= choiceContrast(Color.Black, base)) {
        Color.White
    } else {
        Color.Black
    }
    val seed = if (selected) lerp(base, accent.compositeOver(base), 0.24f) else base
    val target = if (selected) ActiveChoiceContrast else InactiveChoiceContrast
    if (choiceContrast(seed, base) >= target) return seed
    var low = 0f
    var high = 1f
    repeat(12) {
        val mid = (low + high) / 2f
        if (choiceContrast(lerp(seed, endpoint, mid), base) >= target) high = mid else low = mid
    }
    return lerp(seed, endpoint, high)
}

internal fun tonalChoiceForeground(fill: Color, preferred: Color): Color {
    if (choiceContrast(preferred.compositeOver(fill), fill) >= 4.5f) return preferred
    return if (choiceContrast(Color.White, fill) >= choiceContrast(Color.Black, fill)) {
        Color.White
    } else {
        Color.Black
    }
}

// Shared selected foreground: retain hue where possible, without sacrificing contrast.
internal fun tonalChoiceAccent(fill: Color, accent: Color): Color {
    val seed = accent.compositeOver(fill)
    if (choiceContrast(seed, fill) >= 4.5f) return seed
    val endpoint = tonalChoiceForeground(fill, seed)
    var low = 0f
    var high = 1f
    repeat(12) {
        val mid = (low + high) / 2f
        if (choiceContrast(lerp(seed, endpoint, mid), fill) >= 4.5f) high = mid else low = mid
    }
    return lerp(seed, endpoint, high)
}

// Ordinary choices follow the dark Extra surface hierarchy. Artwork and existing
// contrast-tonal controls retain their own policies.
internal enum class QuietChoiceFamily(val wash: Float, val neutralMix: Float) {
    Card(0.10f, 0.45f),
    Chip(0.14f, 0.75f),
    Dialog(0.12f, 0.75f),
    Sheet(0.10f, 0f),
}

internal fun quietChoiceFill(parent: Color, accent: Color, selected: Boolean, family: QuietChoiceFamily): Color {
    val base = parent.copy(alpha = 1f)
    if (!selected) return if (family.neutralMix == 0f) base else lerp(base, NeutralDarkSurfaces.card, family.neutralMix)
    val tint = accent.compositeOver(base).withAccentLuminance(0.19f)
    // Bright/white accents need less wash. Never lift the surface to a contrast target.
    val strength = if (tint.luminance() > 0.8f) family.wash * 0.65f else family.wash
    return tint.copy(alpha = strength).compositeOver(base)
}

internal fun quietChoiceLabel(fill: Color): Color =
    tonalChoiceForeground(fill, Color.White)
