package com.nuvio.app.features.collection

import android.app.Application
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.settingsTonalFill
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
}
