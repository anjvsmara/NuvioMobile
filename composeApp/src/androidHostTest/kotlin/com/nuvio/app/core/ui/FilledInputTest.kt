package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilledInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun labelRemainsInsideRoundedFieldAfterFocusAndTextEntry() {
        val value = mutableStateOf("")
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                NuvioOutlinedTextField(
                    value = value.value,
                    onValueChange = { value.value = it },
                    modifier = Modifier.width(160.dp).testTag("field"),
                    label = { Text("Connection allowance") },
                    singleLine = true,
                )
            }
        }
        val field = compose.onNodeWithTag("field")
        field.performClick().assertIsFocused().performTextInput("20")
        compose.waitForIdle()
        val bounds = field.getUnclippedBoundsInRoot()
        val labelBounds = compose.onNodeWithText("Connection allowance", useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(labelBounds.top > bounds.top)
        assertTrue(labelBounds.bottom < bounds.bottom)
        assertTrue(labelBounds.left >= bounds.left && labelBounds.right <= bounds.right)
        compose.runOnIdle { assertEquals("20", value.value) }
    }

    @Test
    fun secondaryActionPreservesEnabledStateAndCallback() {
        val enabled = mutableStateOf(true)
        var calls = 0
        compose.setContent {
            NuvioTheme {
                Column {
                    NuvioTonalSecondaryButton(
                        onClick = { calls++ },
                        enabled = enabled.value,
                        parentSurface = MaterialTheme.nuvio.colors.surfaceSheet,
                        modifier = Modifier.testTag("testAction"),
                    ) { Text("Test provider") }
                }
            }
        }
        compose.onNodeWithTag("testAction").performClick()
        compose.runOnIdle { assertEquals(1, calls); enabled.value = false }
        compose.onNodeWithTag("testAction").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, calls) }
    }
}
