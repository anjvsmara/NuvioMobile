package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w844dp-h390dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LegacyPlayerActionPillTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun legacyPillKeepsTranslucentFillWithoutOutlineAndActionsStillWork() {
        val calls = mutableListOf<String>()
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    ProgressControls(
                        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, durationMs = 60_000L),
                        displayedPositionMs = 10_000L,
                        metrics = PlayerLayoutMetrics.fromWidth(844.dp),
                        resizeMode = PlayerResizeMode.Fit,
                        onScrubChange = {},
                        onScrubFinished = {},
                        onResizeModeClick = { calls += "fit" },
                        onSpeedClick = { calls += "speed" },
                        onSubtitleClick = { calls += "subs" },
                        onSubtitleLongClick = {},
                        onAudioClick = { calls += "audio" },
                        onSourcesClick = { calls += "sources" },
                        onEpisodesClick = { calls += "episodes" },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        val pixels = compose.onNodeWithTag("legacy_player_action_pill").captureToImage().toPixelMap()
        // The flat top edge must be the same 50% black over white as the
        // empty interior padding, not the old 20% white outline over it.
        val top = pixels[pixels.width / 2, 0]
        val inside = pixels[pixels.width / 2, 2]
        assertTrue(inside.red in 0.46f..0.54f, "Translucent fill: $inside")
        assertTrue(top.red in 0.46f..0.54f, "Unexpected outline: $top")
        for (label in listOf("Fit", "1x", "Subs", "Audio", "Sources", "Episodes")) {
            compose.onNodeWithText(label).assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf("fit", "speed", "subs", "audio", "sources", "episodes"), calls)
        }
    }
}
