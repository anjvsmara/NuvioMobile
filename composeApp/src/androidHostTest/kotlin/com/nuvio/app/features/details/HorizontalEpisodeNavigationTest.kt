package com.nuvio.app.features.details

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.components.DetailSeriesContent
import com.nuvio.app.features.details.components.HorizontalEpisodeJump
import com.nuvio.app.features.details.components.HorizontalEpisodeNavigation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HorizontalEpisodeNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun jumpsToAnotherSeasonAndRepeatsTheSameEpisodeAfterManualScroll() {
        val initial = MetaVideo("tt1234567:1:1", "Season One Opening", season = 1, episode = 1)
        val secondSeason = (1..53).map { number ->
            val title = when (number) {
                1 -> "Season Two Opening"
                53 -> "Final Destination"
                else -> "Other story $number"
            }
            MetaVideo("tt1234567:2:$number", title, season = 2, episode = number, available = number != 53)
        }
        val meta = MetaDetails("tt1234567", "series", "Series", videos = listOf(initial) + secondSeason)
        val season = mutableStateOf(1)
        val width = mutableStateOf(300.dp)
        val jump = mutableStateOf<HorizontalEpisodeJump?>(null)
        compose.setContent {
            NuvioTheme {
                DetailSeriesContent(
                    meta = meta,
                    modifier = Modifier.width(width.value),
                    horizontalNavigation = HorizontalEpisodeNavigation(
                        selectedSeason = season.value,
                        onSeasonSelect = { season.value = it },
                        jump = jump.value,
                        onJumpHandled = { if (jump.value == it) jump.value = null },
                        toolbar = {},
                    ),
                )
            }
        }
        compose.onNodeWithText("Season One Opening").assertIsDisplayed()

        compose.runOnIdle {
            season.value = 2
            jump.value = HorizontalEpisodeJump(1, 2, secondSeason.last())
        }
        compose.onNodeWithText("Final Destination").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Final Destination")))
            .performScrollToIndex(0)
        compose.onNodeWithText("Season Two Opening").assertIsDisplayed()

        compose.runOnIdle {
            width.value = 255.dp
            jump.value = HorizontalEpisodeJump(2, 2, secondSeason.last())
        }
        compose.onNodeWithText("Final Destination").assertIsDisplayed()
    }
}
