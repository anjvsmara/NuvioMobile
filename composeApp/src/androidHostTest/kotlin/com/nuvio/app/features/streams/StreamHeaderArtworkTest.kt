package com.nuvio.app.features.streams

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import kotlin.test.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StreamHeaderArtworkTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun cinematicHeaderStillComposesArtworkWhenRenderBlurIsSupported() {
        val cinematic = mutableStateOf(false)
        val blurred = mutableStateOf(false)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(240.dp, 140.dp)) {
                    EpisodeHeaderArtwork(
                        imageUrl = "android.resource://android/${android.R.drawable.ic_menu_gallery}",
                        cinematic = cinematic.value,
                        blurred = blurred.value,
                        usePreparedArtwork = false,
                        preparedImage = null,
                        onArtworkError = {},
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
        for (mode in listOf(false, true)) {
            for (blur in listOf(false, true)) {
                compose.runOnIdle { cinematic.value = mode; blurred.value = blur }
                compose.onNodeWithTag("stream-episode-async-artwork").assertIsDisplayed()
                compose.onNodeWithTag("stream-episode-prepared-artwork").assertDoesNotExist()
            }
        }
    }

    @Test
    fun preparedSpoilerArtworkIsVisibleInBothModesWithoutRawLoadingFrame() {
        val cinematic = mutableStateOf(false)
        val prepared = mutableStateOf<ImageBitmap?>(null)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(240.dp, 140.dp)) {
                    EpisodeHeaderArtwork(
                        imageUrl = "https://example.invalid/episode.jpg",
                        cinematic = cinematic.value,
                        blurred = true,
                        usePreparedArtwork = true,
                        preparedImage = prepared.value,
                        onArtworkError = {},
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
        for (mode in listOf(false, true)) {
            compose.runOnIdle { cinematic.value = mode; prepared.value = null }
            compose.onNodeWithTag("stream-episode-async-artwork").assertDoesNotExist()
            compose.onNodeWithTag("stream-episode-prepared-artwork").assertDoesNotExist()
            compose.runOnIdle { prepared.value = ImageBitmap(16, 16) }
            compose.onNodeWithTag("stream-episode-prepared-artwork").assertIsDisplayed()
            compose.onNodeWithTag("stream-episode-async-artwork").assertDoesNotExist()
        }
    }
}
