package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.components.DetailActionButtons
import com.nuvio.app.features.settings.TrackingBrand
import com.nuvio.app.features.settings.TrackingBrandPrimaryButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExtraVisualControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun actualPrimaryActionRendersGradientThenReturnsToSolidOnOldTheme() {
        val theme = mutableStateOf(AppTheme.AMETHYST)
        var calls = 0
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                NuvioAccentButton(
                    onClick = { calls++ },
                    modifier = Modifier.width(240.dp).height(54.dp).testTag("action"),
                ) { Text("Action") }
            }
        }
        val action = compose.onNodeWithTag("action")
        fun fills() = action.captureToImage().toPixelMap().let { pixels ->
            pixels[pixels.width / 5, pixels.height / 2] to pixels[4 * pixels.width / 5, pixels.height / 2]
        }
        val (left, right) = fills()
        assertNotEquals(left, right)
        action.performClick()
        compose.runOnIdle {
            assertEquals(1, calls)
            theme.value = AppTheme.OCEAN
        }
        val (oldLeft, oldRight) = fills()
        assertEquals(oldLeft, oldRight)
    }

    @Test
    fun switchCheckboxAndFocusKeepTheirOriginalSemantics() {
        val checked = mutableStateOf(false)
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.LAGOON) {
                val focus = LocalFocusManager.current
                Column(Modifier.background(MaterialTheme.nuvio.colors.background)) {
                    NuvioAccentSwitch(checked.value, { checked.value = it }, Modifier.testTag("switch"))
                    NuvioAccentCheckbox(checked.value, { checked.value = it }, Modifier.testTag("check"))
                    NuvioAccentSwitch(checked.value, {}, Modifier.testTag("disabled"), enabled = false)
                    NuvioAccentRadioButton(checked.value, { checked.value = true }, Modifier.testTag("radio"))
                    NuvioOutlinedTextField("", {}, Modifier.testTag("input"))
                    NuvioAccentButton({ focus.clearFocus() }, Modifier.testTag("blur")) { Text("Clear focus") }
                }
            }
        }
        compose.onNodeWithTag("switch").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("check").assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("disabled").assertIsNotEnabled()
        compose.onNodeWithTag("radio").performClick().assertIsSelected()
        val input = compose.onNodeWithTag("input")
        fun edgeLuminance() = input.captureToImage().toPixelMap().let { it[1, it.height / 2].luminance() }
        input.assertIsNotFocused()
        val idle = edgeLuminance()
        input.performClick().assertIsFocused()
        val focused = edgeLuminance()
        kotlin.test.assertTrue(focused > idle + 0.12f, "Input edge luminance: idle=$idle focused=$focused")
        compose.onNodeWithTag("blur").performClick()
        input.assertIsNotFocused()
        assertEquals(idle, edgeLuminance(), absoluteTolerance = 0.02f)
    }

    @Test
    fun themedControlsMatchNativeBoundsAndOffOrDisabledPixels() {
        val checked = mutableStateOf(false)
        val enabled = mutableStateOf(true)
        val toggle: (Boolean) -> Unit = { checked.value = it }
        val select = { checked.value = true }
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.SUNSET, amoled = true) {
                Column(Modifier.background(Color.Black)) {
                    Row {
                        NuvioAccentSwitch(checked.value, toggle, Modifier.testTag("accentSwitch"), enabled = enabled.value)
                        Switch(checked.value, toggle, Modifier.testTag("nativeSwitch"), enabled = enabled.value)
                    }
                    Row {
                        NuvioAccentCheckbox(checked.value, toggle, Modifier.testTag("accentCheck"), enabled = enabled.value)
                        Checkbox(checked.value, toggle, Modifier.testTag("nativeCheck"), enabled = enabled.value)
                    }
                    Row {
                        NuvioAccentRadioButton(checked.value, select, Modifier.testTag("accentRadio"), enabled = enabled.value)
                        RadioButton(checked.value, select, Modifier.testTag("nativeRadio"), enabled = enabled.value)
                    }
                }
            }
        }
        fun assertMatchesNative() {
            for (name in listOf("Switch", "Check", "Radio")) {
                val actual = compose.onNodeWithTag("accent$name").captureToImage().toPixelMap()
                val native = compose.onNodeWithTag("native$name").captureToImage().toPixelMap()
                assertEquals(native.width, actual.width, name)
                assertEquals(native.height, actual.height, name)
                for (x in 0 until actual.width) {
                    for (y in 0 until actual.height) assertEquals(native[x, y], actual[x, y], "$name ($x,$y)")
                }
            }
        }
        assertMatchesNative()
        compose.runOnIdle {
            checked.value = true
            enabled.value = false
        }
        compose.onNodeWithTag("accentSwitch").assertIsNotEnabled()
        compose.onNodeWithTag("accentCheck").assertIsNotEnabled()
        compose.onNodeWithTag("accentRadio").assertIsNotEnabled()
        assertMatchesNative()
    }

    @Test
    fun gradientBorderKeepsUnairedOpacityAndTransparentFallback() {
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.AMETHYST, amoled = true) {
                Row(Modifier.background(Color.Black)) {
                    for ((tag, alpha) in listOf("aired" to 1f, "unaired" to NuvioTokens.Opacity.muted, "hidden" to 0f)) {
                        Box(
                            Modifier.size(60.dp).testTag(tag).border(
                                themedBorderStroke(3.dp, MaterialTheme.nuvio.colors.accent.copy(alpha = alpha)),
                                androidx.compose.ui.graphics.RectangleShape,
                            ),
                        )
                    }
                }
            }
        }
        fun edge(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap().let {
            it[it.width / 2, 1].luminance()
        }
        assertTrue(edge("aired") > edge("unaired"))
        assertTrue(edge("unaired") > edge("hidden"))
        assertEquals(0f, edge("hidden"))
    }

    @Test
    fun singleProgressIndicatorDrawsGradientInBothDirectionsAndKeepsRange() {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.LAGOON) {
                CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                    NuvioAccentLinearProgressIndicator(
                        progress = { 0.5f },
                        modifier = Modifier.width(240.dp).height(12.dp).testTag("progress"),
                        trackColor = Color.DarkGray,
                    )
                }
            }
        }
        val node = compose.onNodeWithTag("progress").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)),
        )
        fun samples() = node.captureToImage().toPixelMap().let {
            listOf(1, 3, 5, 7).map { x -> it[it.width * x / 8, it.height / 2] }
        }
        val ltr = samples()
        assertNotEquals(ltr[0], ltr[1])
        assertEquals(Color.DarkGray, ltr[3])
        compose.runOnIdle { direction.value = LayoutDirection.Rtl }
        val rtl = samples()
        assertEquals(Color.DarkGray, rtl[0])
        assertNotEquals(rtl[2], rtl[3])
    }

    @Test
    fun secondaryTextButtonUsesBrushOnlyWhileEnabledAndThemed() {
        val enabled = mutableStateOf(true)
        var clicks = 0
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER, amoled = true) {
                Column(Modifier.background(Color.Black)) {
                    TextButton(onClick = { clicks++ }, enabled = enabled.value) {
                        NuvioAccentText("MMMMMMMMMMMM", Modifier.testTag("label"))
                    }
                }
            }
        }
        fun brightestInk(quarter: Int): Float = compose.onNodeWithTag("label", useUnmergedTree = true)
            .captureToImage().toPixelMap().let { pixels ->
                val start = pixels.width * quarter / 4
                val end = pixels.width * (quarter + 1) / 4
                (start until end).maxOf { x -> (0 until pixels.height).maxOf { y -> pixels[x, y].luminance() } }
            }
        val left = brightestInk(0)
        val right = brightestInk(3)
        assertTrue(right > left + 0.025f, "Rendered gradient luminance: left=$left right=$right")
        compose.onNodeWithText("MMMMMMMMMMMM").performClick()
        compose.runOnIdle {
            assertEquals(1, clicks)
            enabled.value = false
        }
        compose.onNodeWithText("MMMMMMMMMMMM").assertIsNotEnabled()
        assertEquals(brightestInk(0), brightestInk(3), absoluteTolerance = 0.02f)
    }

    @Test
    fun detailPlayKeepsSeparateTapLongPressAndDisabledActions() {
        val enabled = mutableStateOf(true)
        var clicks = 0
        var holds = 0
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.SUNSET, amoled = true) {
                DetailActionButtons(
                    playLabel = "Play fixture",
                    playEnabled = enabled.value,
                    onPlayClick = { clicks++ },
                    onPlayLongClick = { holds++ },
                )
            }
        }
        val play = compose.onNodeWithText("Play fixture")
        play.performClick()
        play.performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(1, clicks)
            assertEquals(1, holds)
            enabled.value = false
        }
        play.assertIsNotEnabled()
    }

    @Test
    fun providerButtonDispatchesEnabledActionAndRetainsDisabledLoadingState() {
        val loading = mutableStateOf(false)
        var calls = 0
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.BLOSSOM) {
                TrackingBrandPrimaryButton(
                    brand = TrackingBrand.SIMKL,
                    label = "Provider CTA",
                    loading = loading.value,
                    enabled = !loading.value,
                    onClick = { calls++ },
                )
            }
        }
        val button = compose.onNode(androidx.compose.ui.test.hasText("Provider CTA"))
        button.performClick()
        compose.runOnIdle {
            assertEquals(1, calls)
            loading.value = true
        }
        button.assertIsNotEnabled()
    }
}
