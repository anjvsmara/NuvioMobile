package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w640dp-h360dp-land")
class LockedRebufferLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun startupIndicatorStaysCenteredAcrossControlAndLockTransitions() {
        val controls = mutableStateOf(true)
        val locked = mutableStateOf(false)
        val loading = mutableStateOf(true)
        val artwork = mutableStateOf(false)
        var toggles = 0
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(480.dp, 270.dp).testTag("startup-pane")) {
                    val snapshot = PlayerPlaybackSnapshot(isLoading = loading.value, isOpening = true)
                    val shared = shouldUseSharedRebufferIndicator(
                        snapshot, true, false, false, false, false, showLoadingOverlay = artwork.value,
                    )
                    val ownsControl = playerControlsOwnLoadingIndicator(
                        controls.value, locked.value, false, false, false, false,
                    )
                    if (shared) PassiveRebufferIndicator(
                        onTogglePlayback = if (ownsControl) { { toggles += 1 } } else null,
                    )
                }
            }
        }
        val indicator = compose.onNodeWithTag("passive-rebuffer")
        val initial = indicator.assertIsDisplayed().getUnclippedBoundsInRoot()
        indicator.performClick()
        for ((visible, isLocked) in listOf(false to false, true to true, false to true, true to false)) {
            compose.runOnIdle { controls.value = visible; locked.value = isLocked }
            compose.onAllNodesWithTag("passive-rebuffer").assertCountEquals(1)
            assertEquals(initial, indicator.assertIsDisplayed().getUnclippedBoundsInRoot())
        }
        indicator.performClick()
        compose.runOnIdle { assertEquals(2, toggles); artwork.value = true }
        indicator.assertDoesNotExist()
        compose.runOnIdle { artwork.value = false }
        indicator.assertIsDisplayed()
        compose.runOnIdle { loading.value = false }
        indicator.assertDoesNotExist()
    }

    @Test
    fun lockedUnlockStaysAtSideAndClickableDuringRebufferInBothLayouts() {
        val loading = mutableStateOf(false)
        val legacy = mutableStateOf(false)
        var unlocks = 0
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(480.dp, 270.dp).testTag("video-pane")) {
                    LockedPlayerOverlay(
                        playbackSnapshot = PlayerPlaybackSnapshot(
                            isLoading = loading.value,
                            isOpening = false,
                            durationMs = 600_000L,
                            positionMs = 60_000L,
                        ),
                        displayedPositionMs = 60_000L,
                        metrics = PlayerLayoutMetrics.fromWidth(480.dp),
                        horizontalSafePadding = 16.dp,
                        onUnlock = { unlocks += 1 },
                        useLegacyLayout = legacy.value,
                    )
                    if (loading.value) PassiveRebufferIndicator()
                }
            }
        }
        val unlock = compose.onNodeWithTag("locked-player-unlock")
        val indicator = compose.onNodeWithTag("passive-rebuffer")
        for (legacyMode in listOf(false, true)) {
            compose.runOnIdle { legacy.value = legacyMode; loading.value = false }
            val before = unlock.assertIsDisplayed().getUnclippedBoundsInRoot()
            indicator.assertDoesNotExist()
            compose.runOnIdle { loading.value = true }
            val centered = indicator.assertIsDisplayed().getUnclippedBoundsInRoot()
            val pane = compose.onNodeWithTag("video-pane").getUnclippedBoundsInRoot()
            assertEquals((pane.left.value + pane.right.value) / 2, (centered.left.value + centered.right.value) / 2, absoluteTolerance = 1f)
            assertEquals((pane.top.value + pane.bottom.value) / 2, (centered.top.value + centered.bottom.value) / 2, absoluteTolerance = 1f)
            val during = unlock.assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals(before, during)
            assertTrue(centered.right < during.left)
            unlock.performClick()
            compose.runOnIdle { loading.value = false }
            indicator.assertDoesNotExist()
        }
        compose.runOnIdle { assertEquals(2, unlocks) }
    }
}
