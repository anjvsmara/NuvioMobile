package com.nuvio.app.features.details

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.components.EpisodeNavigationJumpSheet
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h852dp-port")
class EpisodeJumpSheetPlacementTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun gridIsRaisedWithoutChangingEpisodeSelection() {
        val episode = MetaVideo(id = "show:1:1", title = "Opening", season = 1, episode = 1)
        var selected: MetaVideo? = null
        compose.setContent {
            NuvioTheme {
                EpisodeNavigationJumpSheet(
                    episodesBySeason = mapOf(1 to listOf(episode)),
                    seasonPosters = emptyMap(),
                    seriesPoster = null,
                    seasons = listOf(1),
                    initialSeason = 1,
                    lastJumpBySeason = emptyMap(),
                    upNextSeason = null,
                    upNextEpisode = null,
                    watched = { false },
                    onSelect = { _, video -> selected = video },
                    onDismiss = {},
                )
            }
        }
        val header = compose.onNodeWithTag("extra-episode-jump-header", useUnmergedTree = true)
        val grid = compose.onNodeWithTag("extra-episode-jump-grid", useUnmergedTree = true)
        grid.assertIsDisplayed()
        val gap = (grid.getUnclippedBoundsInRoot().top - header.getUnclippedBoundsInRoot().bottom).value
        // Original measured gap is 12 dp; grid placement alone subtracts 4 dp.
        assertTrue(gap in 7f..9f, "Expected an 8 dp visual gap, got $gap dp")
        compose.onNodeWithText("1").performClick()
        compose.runOnIdle { assertEquals(episode, selected) }
    }
}
