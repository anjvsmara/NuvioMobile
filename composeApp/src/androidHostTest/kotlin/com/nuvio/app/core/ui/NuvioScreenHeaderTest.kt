package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import kotlin.test.assertEquals
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NuvioScreenHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun arabicTitleUsesAvailableWidth() = assertTitleWidth(LayoutDirection.Rtl, "بحث")

    @Test fun englishTitleUsesAvailableWidth() = assertTitleWidth(LayoutDirection.Ltr, "Search")

    @Test fun titleLeavesRoomForBackButtonAndAction() {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                NuvioTheme {
                    NuvioScreenHeader(
                        title = "التنزيلات",
                        modifier = Modifier.size(320.dp, 100.dp).testTag("header"),
                        includeStatusBarPadding = false,
                        onBack = {},
                        actions = { Box(Modifier.size(40.dp).testTag("headerAction")) },
                    )
                }
            }
        }
        val titleBounds = compose.onNodeWithText("التنزيلات").fetchSemanticsNode().boundsInRoot
        val actionBounds = compose.onNodeWithTag("headerAction").fetchSemanticsNode().boundsInRoot
        val backBounds = compose.onNode(hasClickAction()).fetchSemanticsNode().boundsInRoot

        assertTrue(
            abs(titleBounds.left - actionBounds.right) <= 1f,
            "RTL title should fill the slot up to the action",
        )
        assertTrue(
            titleBounds.right <= backBounds.left + 1f,
            "RTL title should leave the back button's space clear",
        )
    }

    @Test fun headerActionsInheritReadableForegroundAndRetainClickAndDisabledState() {
        var actual = Color.Unspecified
        var expected = Color.Unspecified
        var clicks = 0
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val tokens = MaterialTheme.nuvio.colors
                SideEffect { expected = tonalChoiceForeground(tokens.background, tokens.textPrimary) }
                CompositionLocalProvider(LocalContentColor provides Color.Black) {
                    NuvioScreenHeader(
                        title = "Downloads",
                        includeStatusBarPadding = false,
                        actions = {
                            IconButton(onClick = { clicks++ }, modifier = Modifier.testTag("folderAction")) {
                                val inherited = LocalContentColor.current
                                SideEffect { actual = inherited }
                                Text("Folder")
                            }
                            IconButton(onClick = {}, enabled = false, modifier = Modifier.testTag("disabledAction")) {
                                Text("Disabled")
                            }
                        },
                    )
                }
            }
        }
        compose.runOnIdle { assertEquals(expected, actual) }
        compose.onNodeWithTag("folderAction").performClick()
        compose.onNodeWithTag("disabledAction").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    private fun assertTitleWidth(direction: LayoutDirection, title: String) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                NuvioTheme {
                    NuvioScreenHeader(
                        title = title,
                        modifier = Modifier.size(320.dp, 100.dp).testTag("header"),
                        includeStatusBarPadding = false,
                    )
                }
            }
        }
        val titleWidth = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.width
        val headerWidth = compose.onNodeWithTag("header").fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            abs(titleWidth - headerWidth) <= 1f,
            "Title should use the available header width in $direction layout",
        )
    }
}
