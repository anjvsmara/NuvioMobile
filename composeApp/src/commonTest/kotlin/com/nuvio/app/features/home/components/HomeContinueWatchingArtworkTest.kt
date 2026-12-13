package com.nuvio.app.features.home.components

import androidx.compose.ui.graphics.Color
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.ThemeColors
import com.nuvio.app.core.ui.choiceContrast
import com.nuvio.app.core.ui.opaqueEpisodeBadgeStops
import com.nuvio.app.core.ui.opaqueEpisodeBadgeTextColor
import com.nuvio.app.core.ui.usesEnhancedAccent
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeContinueWatchingArtworkTest {
    @Test
    fun inProgressEpisodeThumbnailRemainsBlurredUntilWatched() {
        val item = item(progressFraction = 0.5f)

        assertTrue(
            item.shouldBlurContinueWatchingArtwork(
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                artworkUrl = "thumb.jpg",
            ),
        )
    }

    @Test
    fun completedEpisodeThumbnailIsNotBlurred() {
        val item = item(progressFraction = 0.9f)

        assertFalse(
            item.shouldBlurContinueWatchingArtwork(
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                artworkUrl = "thumb.jpg",
            ),
        )
    }

    @Test
    fun fallbackArtworkIsNotBlurred() {
        val item = item(progressFraction = 0.5f)

        assertFalse(
            item.shouldBlurContinueWatchingArtwork(
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                artworkUrl = "backdrop.jpg",
            ),
        )
    }

    @Test
    fun seriesArtworkGivenAsEpisodeThumbnailIsNotBlurred() {
        val sameAsBackdrop = item(progressFraction = 0.5f, thumbnail = "backdrop.jpg")
        val sameAsPoster = item(progressFraction = 0.5f, thumbnail = "poster.jpg")

        assertFalse(
            sameAsBackdrop.shouldBlurContinueWatchingArtwork(
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                artworkUrl = "backdrop.jpg",
            ),
        )
        assertFalse(
            sameAsPoster.shouldBlurContinueWatchingArtwork(
                blurUnwatchedEpisodes = true,
                useEpisodeThumbnails = true,
                artworkUrl = "poster.jpg",
            ),
        )
    }

    @Test
    fun newEpisodeAccentOnlyAppliesToTheUnstartedReleaseAlert() {
        val release = item(progressFraction = 0f).copy(isReleaseAlert = true)
        assertTrue(release.usesNewEpisodeAccentGlass())
        assertFalse(release.copy(isPremiere = true).usesNewEpisodeAccentGlass())
        assertFalse(release.copy(isNewSeasonRelease = true).usesNewEpisodeAccentGlass())
        assertFalse(release.copy(isReleaseAlert = false, isNextUp = true).usesNewEpisodeAccentGlass())
        assertFalse(release.copy(progressFraction = 0.5f).usesNewEpisodeAccentGlass())
    }

    @Test
    fun whitePresetUsesBlueNewEpisodeBadgeWithoutChangingOtherThemes() {
        for (theme in AppTheme.entries) {
            val palette = ThemeColors.getColorPalette(theme)
            val enhanced = theme.usesEnhancedAccent
            val primary = newEpisodeBadgePrimary(theme, palette.secondary)
            val stops = opaqueEpisodeBadgeStops(palette, enhanced, primary)
            val foreground = opaqueEpisodeBadgeTextColor(primary, enhanced)
            if (theme == AppTheme.WHITE) {
                assertEquals(listOf(Color(0xFF1D4ED8)), stops)
                assertEquals(Color.White, foreground)
                assertTrue(choiceContrast(foreground, stops.single()) >= 4.5f)
            } else {
                assertEquals(opaqueEpisodeBadgeStops(palette, enhanced, palette.secondary), stops)
                assertEquals(opaqueEpisodeBadgeTextColor(palette.secondary, enhanced), foreground)
            }
        }
        assertEquals(Color.White, newEpisodeBadgePrimary(AppTheme.CUSTOM, Color.White))
    }

    private fun item(progressFraction: Float, thumbnail: String = "thumb.jpg") = ContinueWatchingItem(
        parentMetaId = "show",
        parentMetaType = "series",
        videoId = "show:1:1",
        title = "Show",
        subtitle = "S1 E1",
        imageUrl = thumbnail,
        poster = "poster.jpg",
        background = "backdrop.jpg",
        seasonNumber = 1,
        episodeNumber = 1,
        episodeThumbnail = thumbnail,
        resumePositionMs = 300_000L,
        durationMs = 600_000L,
        progressFraction = progressFraction,
    )
}
