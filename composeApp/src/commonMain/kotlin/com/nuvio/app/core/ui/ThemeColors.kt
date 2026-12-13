package com.nuvio.app.core.ui

import androidx.compose.ui.graphics.Color

internal object NeutralDarkSurfaces {
    val page = Color(0xFF0C0C0E)
    val panel = Color(0xFF18181B)
    val card = Color(0xFF242427)
    val control = Color(0xFF29292D)
    val raised = Color(0xFF323236)
}

data class ThemeColorPalette(
    val secondary: Color,
    val secondaryVariant: Color,
    val accentGradient: List<Color> = listOf(secondary),
    val nativeAccentHex: String,
    val onSecondary: Color = Color.White,
    val onSecondaryVariant: Color = Color.White,
    val focusRing: Color,
    val focusBackground: Color,
    val background: Color = NeutralDarkSurfaces.page,
    val backgroundElevated: Color = NeutralDarkSurfaces.panel,
    val backgroundCard: Color = NeutralDarkSurfaces.card,
    val accentIconColor: Color? = null,
    val accentIconBackground: Color? = null,
)

object ThemeColors {

    val Gold = ThemeColorPalette(
        secondary = Color(0xFFE8A91C),
        secondaryVariant = Color(0xFF9A6200),
        accentGradient = listOf(
            Color(0xFF8A5700),
            Color(0xFFE8A91C),
            Color(0xFFFFF1A8),
            Color(0xFFFFD45C),
            Color(0xFF9A6200),
        ),
        nativeAccentHex = "#FFD45C",
        onSecondary = Color(0xFF111111),
        onSecondaryVariant = Color.White,
        focusRing = Color(0xFFFFD45C),
        focusBackground = Color(0xFF3D2D1A),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Jade = ThemeColorPalette(
        secondary = Color(0xFF22D37C),
        secondaryVariant = Color(0xFF0BBF9A),
        accentGradient = listOf(Color(0xFF7BF08D), Color(0xFF22D37C), Color(0xFF0BBF9A)),
        nativeAccentHex = "#7BF08D",
        onSecondary = Color(0xFF111111),
        onSecondaryVariant = Color(0xFF111111),
        focusRing = Color(0xFF7BF08D),
        focusBackground = Color(0xFF153A2C),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val RoseGold = ThemeColorPalette(
        secondary = Color(0xFFEC70A9),
        secondaryVariant = Color(0xFFB75AFF),
        accentGradient = listOf(Color(0xFFB75AFF), Color(0xFFEC70A9), Color(0xFFFFB37A)),
        nativeAccentHex = "#FFB37A",
        onSecondary = Color(0xFF111111),
        onSecondaryVariant = Color.White,
        focusRing = Color(0xFFFFB37A),
        focusBackground = Color(0xFF442037),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val ArcticBlue = ThemeColorPalette(
        secondary = Color(0xFF3185F5),
        secondaryVariant = Color(0xFF4D55E8),
        accentGradient = listOf(Color(0xFF4DE3FF), Color(0xFF3185F5), Color(0xFF4D55E8)),
        nativeAccentHex = "#4DE3FF",
        onSecondary = Color.White,
        onSecondaryVariant = Color.White,
        focusRing = Color(0xFF4DE3FF),
        focusBackground = Color(0xFF172844),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Graphite = ThemeColorPalette(
        secondary = Color(0xFFAAB2BE),
        secondaryVariant = Color(0xFF687381),
        accentGradient = listOf(Color(0xFFF3F5F7), Color(0xFFAAB2BE), Color(0xFF687381)),
        nativeAccentHex = "#F3F5F7",
        onSecondary = Color(0xFF111111),
        onSecondaryVariant = Color(0xFFFFFFFF),
        focusRing = Color(0xFFF3F5F7),
        focusBackground = Color(0xFF30343A),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Crimson = ThemeColorPalette(
        secondary = Color(0xFFE53935),
        secondaryVariant = Color(0xFFC62828),
        nativeAccentHex = "#E53935",
        focusRing = Color(0xFFFF5252),
        focusBackground = Color(0xFF3D1A1A),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Ocean = ThemeColorPalette(
        secondary = Color(0xFF1E88E5),
        secondaryVariant = Color(0xFF1565C0),
        nativeAccentHex = "#1E88E5",
        focusRing = Color(0xFF42A5F5),
        focusBackground = Color(0xFF1A2D3D),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Violet = ThemeColorPalette(
        secondary = Color(0xFF8E24AA),
        secondaryVariant = Color(0xFF6A1B9A),
        nativeAccentHex = "#8E24AA",
        focusRing = Color(0xFFAB47BC),
        focusBackground = Color(0xFF2D1A3D),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Emerald = ThemeColorPalette(
        secondary = Color(0xFF43A047),
        secondaryVariant = Color(0xFF2E7D32),
        nativeAccentHex = "#43A047",
        focusRing = Color(0xFF66BB6A),
        focusBackground = Color(0xFF1A3D1E),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Amber = ThemeColorPalette(
        secondary = Color(0xFFFB8C00),
        secondaryVariant = Color(0xFFEF6C00),
        nativeAccentHex = "#FB8C00",
        focusRing = Color(0xFFFFA726),
        focusBackground = Color(0xFF3D2D1A),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Rose = ThemeColorPalette(
        secondary = Color(0xFFD81B60),
        secondaryVariant = Color(0xFFC2185B),
        nativeAccentHex = "#D81B60",
        focusRing = Color(0xFFEC407A),
        focusBackground = Color(0xFF3D1A2D),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val White = ThemeColorPalette(
        secondary = Color(0xFFF5F5F5),
        secondaryVariant = Color(0xFFE0E0E0),
        nativeAccentHex = "#F5F5F5",
        onSecondary = Color(0xFF111111),
        onSecondaryVariant = Color(0xFF111111),
        focusRing = Color(0xFFFFFFFF),
        focusBackground = Color(0xFF303030),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    // Five palettes and gradient stops adapted from AKRusso/NuvioMobile-Enhanced (GPL-3.0).
    // Source: https://github.com/AKRusso/NuvioMobile-Enhanced/blob/ac03c46a159e7e4bbbcd77ad4bdf6ea604b34107/composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/ThemeColors.kt
    // Original palette authors retain copyright. Modified for Nuvio Extra, 2026-12-07:
    // static Beta 5 brushes and explicit contrasting foregrounds.
    val Messenger = ThemeColorPalette(
        secondary = Color(0xFF168AFF),
        secondaryVariant = Color(0xFF0072FF),
        accentGradient = listOf(
            Color(0xFF006DFF),
            Color(0xFF168AFF),
            Color(0xFF00A8FF),
            Color(0xFF38BDF8),
            Color(0xFF5CC8FF),
            Color(0xFF8AD8FF),
        ),
        nativeAccentHex = "#168AFF",
        onSecondary = Color.Black,
        onSecondaryVariant = Color.Black,
        accentIconColor = Color.Black,
        focusRing = Color(0xFF38BDF8),
        focusBackground = Color(0xFF132B45),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Amethyst = ThemeColorPalette(
        secondary = Color(0xFF8B5CF6),
        secondaryVariant = Color(0xFF7C3AED),
        accentGradient = listOf(
            Color(0xFF6D28D9),
            Color(0xFF7C3AED),
            Color(0xFF9333EA),
            Color(0xFFA855F7),
            Color(0xFFC084FC),
            Color(0xFFD8B4FE),
        ),
        nativeAccentHex = "#8B5CF6",
        onSecondary = Color.Black,
        onSecondaryVariant = Color.White,
        accentIconColor = Color.Black,
        accentIconBackground = Color(0xFF8B5CF6),
        focusRing = Color(0xFFA855F7),
        focusBackground = Color(0xFF281A3D),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Blossom = ThemeColorPalette(
        secondary = Color(0xFFEC4899),
        secondaryVariant = Color(0xFFDB2777),
        accentGradient = listOf(
            Color(0xFFDB2777),
            Color(0xFFEC4899),
            Color(0xFFF472B6),
            Color(0xFFFDA4AF),
            Color(0xFFF43F7D),
            Color(0xFFFB7185),
        ),
        nativeAccentHex = "#EC4899",
        onSecondary = Color.Black,
        onSecondaryVariant = Color.Black,
        accentIconColor = Color.Black,
        focusRing = Color(0xFFF472B6),
        focusBackground = Color(0xFF3D1830),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Lagoon = ThemeColorPalette(
        secondary = Color(0xFF14B8A6),
        secondaryVariant = Color(0xFF0891B2),
        accentGradient = listOf(
            Color(0xFF0891B2),
            Color(0xFF06B6D4),
            Color(0xFF22D3EE),
            Color(0xFF14B8A6),
            Color(0xFF2DD4BF),
            Color(0xFF5EEAD4),
        ),
        nativeAccentHex = "#14B8A6",
        onSecondary = Color.Black,
        onSecondaryVariant = Color.Black,
        accentIconColor = Color.Black,
        focusRing = Color(0xFF2DD4BF),
        focusBackground = Color(0xFF123A3A),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    val Sunset = ThemeColorPalette(
        secondary = Color(0xFFF97316),
        secondaryVariant = Color(0xFFF43F5E),
        accentGradient = listOf(
            Color(0xFFF43F5E),
            Color(0xFFFB7185),
            Color(0xFFFDA4AF),
            Color(0xFFF97316),
            Color(0xFFFB923C),
            Color(0xFFFDBA74),
        ),
        nativeAccentHex = "#F97316",
        onSecondary = Color.Black,
        onSecondaryVariant = Color.Black,
        accentIconColor = Color.Black,
        focusRing = Color(0xFFFB7185),
        focusBackground = Color(0xFF402019),
        background = NeutralDarkSurfaces.page,
        backgroundElevated = NeutralDarkSurfaces.panel,
        backgroundCard = NeutralDarkSurfaces.card,
    )

    fun getColorPalette(
        theme: AppTheme,
        customColors: CustomThemeColors = CustomThemeColors.Default,
    ): ThemeColorPalette = when (theme) {
        AppTheme.CUSTOM -> customColors.toColorPalette()
        AppTheme.GOLD -> Gold
        AppTheme.JADE -> Jade
        AppTheme.ROSE_GOLD -> RoseGold
        AppTheme.ARCTIC_BLUE -> ArcticBlue
        AppTheme.GRAPHITE -> Graphite
        AppTheme.CRIMSON -> Crimson
        AppTheme.OCEAN -> Ocean
        AppTheme.VIOLET -> Violet
        AppTheme.EMERALD -> Emerald
        AppTheme.AMBER -> Amber
        AppTheme.ROSE -> Rose
        AppTheme.WHITE -> White
        AppTheme.MESSENGER -> Messenger
        AppTheme.AMETHYST -> Amethyst
        AppTheme.BLOSSOM -> Blossom
        AppTheme.LAGOON -> Lagoon
        AppTheme.SUNSET -> Sunset
    }
}
