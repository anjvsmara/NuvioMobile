package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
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
