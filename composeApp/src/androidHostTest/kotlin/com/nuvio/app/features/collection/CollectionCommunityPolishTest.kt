package com.nuvio.app.features.collection

import android.app.Application
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.CustomThemeColors
import com.nuvio.app.core.ui.ThemeColors
import com.nuvio.app.core.ui.defaultNuvioThemeTokens
import com.nuvio.app.core.ui.tonalChoiceFill
import com.nuvio.app.core.ui.tonalChoiceForeground
import com.nuvio.app.core.ui.choiceContrast
import com.nuvio.app.core.ui.InactiveChoiceContrast
import com.nuvio.app.core.ui.ActiveChoiceContrast
import com.nuvio.app.core.ui.NuvioSurfaceCard
import androidx.compose.ui.graphics.compositeOver
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.NuvioTonalFilterChip
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.settingsTonalFill
import com.nuvio.app.features.settings.SupporterMembershipCard
import com.nuvio.app.features.membership.MembershipOverview
import com.nuvio.app.features.membership.MembershipOverviewState
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionCommunityPolishTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun membershipPrimaryActionFollowsThemeAndPreservesGuards() {
        val theme = mutableStateOf(AppTheme.WHITE)
        val enabled = mutableStateOf(true)
        val visible = mutableStateOf(true)
        val overview = mutableStateOf(MembershipOverviewState(overview = MembershipOverview(), isLoading = false))
        var clicks = 0
        var refreshes = 0
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                SupporterMembershipCard(
                    state = overview.value,
                    isTablet = false,
                    showAction = visible.value,
                    actionEnabled = enabled.value,
                    onAction = { clicks++ },
                    onRefresh = { refreshes++ },
                )
            }
        }
        val label = "View Supporter Membership"
        fun fill(): Color {
            val pixels = compose.onNodeWithText(label).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 5]
        }
        compose.onNodeWithText(label).assertIsEnabled()
        val white = fill()
        compose.runOnIdle { theme.value = AppTheme.MESSENGER }
        val messenger = fill()
        assertTrue(kotlin.math.abs(white.red - messenger.red) > 0.15f ||
            kotlin.math.abs(white.green - messenger.green) > 0.15f ||
            kotlin.math.abs(white.blue - messenger.blue) > 0.15f)
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            kotlin.test.assertEquals(1, clicks)
            enabled.value = false
        }
        compose.onNodeWithText(label).assertIsNotEnabled()
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.runOnIdle {
            visible.value = true
            enabled.value = true
            overview.value = MembershipOverviewState(
                overview = MembershipOverview(providerConnected = true), isLoading = false,
            )
        }
        compose.onNodeWithText(label).assertIsEnabled().performClick()
        compose.runOnIdle {
            kotlin.test.assertEquals(2, clicks)
            overview.value = MembershipOverviewState(overview = null, isLoading = false)
        }
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.runOnIdle { kotlin.test.assertEquals(0, refreshes) }
    }

    @Test
    fun collectionChipsPreserveSelectionAcrossThemes() {
        val selected = mutableStateOf(true)
        val theme = mutableStateOf(AppTheme.MESSENGER)
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                Row {
                    CollectionViewModeChip("Tabs", selected.value) { selected.value = true }
                    CollectionViewModeChip("Rows", !selected.value) { selected.value = false }
                }
            }
        }
        compose.onNodeWithText("Tabs").assertIsSelected()
        compose.onNodeWithText("Rows").assertIsNotSelected().performClick().assertIsSelected()
        compose.runOnIdle { theme.value = AppTheme.OCEAN }
        compose.onNodeWithText("Rows").assertIsSelected()
        compose.onNodeWithText("Tabs").performClick().assertIsSelected()
    }

    @Test
    fun collectionChipUsesTonalSurface() {
        var active = Color.Unspecified
        var inactive = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val colors = MaterialTheme.nuvio.colors
                SideEffect {
                    active = settingsTonalFill(colors.surface, colors.accent, true)
                    inactive = settingsTonalFill(colors.surface, colors.accent, false)
                }
                Row(Modifier.background(Color.Black)) {
                    Box(Modifier.testTag("active")) { CollectionViewModeChip("Tabs", true) {} }
                    Box(Modifier.testTag("inactive")) { CollectionViewModeChip("Rows", false) {} }
                }
            }
        }
        fun containsFill(tag: String, expected: Color): Boolean {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return (0 until pixels.height).any { y ->
                (0 until pixels.width).any { x ->
                    val actual = pixels[x, y]
                    kotlin.math.abs(actual.red - expected.red) < 0.02f &&
                        kotlin.math.abs(actual.green - expected.green) < 0.02f &&
                        kotlin.math.abs(actual.blue - expected.blue) < 0.02f
                }
            }
        }
        assertTrue(containsFill("active", active))
        assertTrue(containsFill("inactive", inactive))
    }

    @Test
    fun sharedChipPreservesIconsDisabledAndTheme() {
        val selected = mutableStateOf(false)
        val theme = mutableStateOf(AppTheme.MESSENGER)
        var disabledClicks = 0
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                androidx.compose.foundation.layout.Column {
                    NuvioTonalFilterChip(
                        selected = selected.value,
                        onClick = { selected.value = !selected.value },
                        label = { Text("Cover") },
                        leadingIcon = { Text("L", Modifier.testTag("leading")) },
                        trailingIcon = { Text("T", Modifier.testTag("trailing")) },
                    )
                    NuvioTonalFilterChip(
                        selected = true,
                        onClick = { disabledClicks++ },
                        label = { Text("Disabled") },
                        enabled = false,
                    )
                }
            }
        }
        compose.onNodeWithTag("leading", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("trailing", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Cover").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithText("Disabled").assertIsNotEnabled().assertIsSelected()
        compose.runOnIdle {
            theme.value = AppTheme.OCEAN
            kotlin.test.assertEquals(0, disabledClicks)
        }
        compose.onNodeWithText("Cover").assertIsSelected().performClick().assertIsNotSelected()
    }

    @Test
    fun sharedChipPreservesExplicitColorsAndDefaultTonalFill() {
        val explicit = Color(0xFF347D55)
        var expected = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val colors = MaterialTheme.nuvio.colors
                SideEffect { expected = tonalChoiceFill(colors.background, colors.accent, true) }
                Row(Modifier.background(Color.Black)) {
                    Box(Modifier.testTag("defaultChip")) {
                        NuvioTonalFilterChip(true, {}, { Text("Default") })
                    }
                    Box(Modifier.testTag("explicitChip")) {
                        NuvioTonalFilterChip(
                            true, {}, { Text("Explicit") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = explicit),
                            border = null,
                        )
                    }
                }
            }
        }
        fun containsFill(tag: String, color: Color): Boolean {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return (0 until pixels.height).any { y ->
                (0 until pixels.width).any { x ->
                    val actual = pixels[x, y]
                    kotlin.math.abs(actual.red - color.red) < 0.02f &&
                        kotlin.math.abs(actual.green - color.green) < 0.02f &&
                        kotlin.math.abs(actual.blue - color.blue) < 0.02f
                }
            }
        }
        assertTrue(containsFill("defaultChip", expected))
        assertTrue(containsFill("explicitChip", explicit))
    }

    @Test
    fun tonalChoiceContrastAcrossThemesAndSurfaces() {
        val customPalettes = listOf(
            CustomThemeColors.Default,
            CustomThemeColors.solid(0x000000),
            CustomThemeColors.solid(0xFFFFFF),
            CustomThemeColors.solid(0x151515),
        )
        for (theme in AppTheme.entries) {
            for (custom in if (theme == AppTheme.CUSTOM) customPalettes else listOf(CustomThemeColors.Default)) {
                for (amoled in listOf(false, true)) {
                    val colors = defaultNuvioThemeTokens(
                        ThemeColors.getColorPalette(theme, custom), amoled, null,
                    ).colors
                    for (parent in listOf(colors.background, colors.surface, colors.surfaceSheet, colors.surfaceCard, Color.White)) {
                        val inactive = tonalChoiceFill(parent, colors.accent, false)
                        val active = tonalChoiceFill(parent, colors.accent, true)
                        assertTrue(choiceContrast(inactive, parent) >= InactiveChoiceContrast - 0.01f, "$theme inactive")
                        assertTrue(choiceContrast(active, parent) >= ActiveChoiceContrast - 0.01f, "$theme active")
                        assertTrue(choiceContrast(tonalChoiceForeground(inactive, colors.textMuted).compositeOver(inactive), inactive) >= 4.49f)
                        assertTrue(choiceContrast(tonalChoiceForeground(active, colors.textPrimary).compositeOver(active), active) >= 4.49f)
                    }
                }
            }
        }
    }

    @Test
    fun unselectedChipRendersDistinctFillOnPageAndCard() {
        var page = Color.Unspecified
        var card = Color.Unspecified
        var pageFill = Color.Unspecified
        var cardFill = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val colors = MaterialTheme.nuvio.colors
                SideEffect {
                    page = colors.background
                    card = colors.surface
                    pageFill = tonalChoiceFill(page, colors.accent, false)
                    cardFill = tonalChoiceFill(card, colors.accent, false)
                }
                Column(Modifier.background(colors.background)) {
                    Box(Modifier.testTag("pageChoice").padding(4.dp)) {
                        NuvioTonalFilterChip(false, {}, { Text("Public List") })
                    }
                    NuvioSurfaceCard {
                        Box(Modifier.testTag("cardChoice").padding(4.dp)) {
                            NuvioTonalFilterChip(false, {}, { Text("Cover") })
                        }
                    }
                }
            }
        }
        fun verify(tag: String, parent: Color, fill: Color) {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            fun near(a: Color, b: Color) =
                kotlin.math.abs(a.red - b.red) < 0.015f &&
                    kotlin.math.abs(a.green - b.green) < 0.015f &&
                    kotlin.math.abs(a.blue - b.blue) < 0.015f
            assertTrue(near(pixels[0, 0], parent), "$tag parent")
            assertTrue((0 until pixels.height).any { y ->
                (0 until pixels.width).any { x ->
                    val actual = pixels[x, y]
                    near(actual, fill) && choiceContrast(actual, pixels[0, 0]) >= 1.20f
                }
            }, "$tag fill must be distinct from rendered background")
        }
        verify("pageChoice", page, pageFill)
        verify("cardChoice", card, cardFill)
    }
}
