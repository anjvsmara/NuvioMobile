package com.nuvio.app.features.details

import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class MetaDetailsRepositoryTest {
    private val preferred = MetaDetails("id", "series", "Localized", poster = "poster", description = "Localized description")
    private val episode = MetaVideo("episode", "Pilot", season = 1, episode = 1)
    private val source = preferred.copy(
        name = "Original",
        poster = "other",
        description = "Original description",
        background = "background",
        seasonPosters = mapOf(1 to "season poster"),
        videos = listOf(episode),
    )

    @Test
    fun fillsMissingEpisodesAndPreservesPreferredMetadata() = runTest {
        for (videos in listOf(emptyList(), listOf(MetaVideo("extra", "Extra")))) {
            val first = preferred.copy(videos = videos)
            val result = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(null, first, source)) { it }
            assertEquals(mapOf(1 to listOf(episode)), result?.groupedEpisodesForDisplay())
            assertEquals(preferred.copy(videos = source.videos, seasonPosters = source.seasonPosters, background = source.background), result)
        }
    }

    @Test
    fun stopsAtFirstUsableResponse() = runTest {
        for (first in listOf(source, preferred.copy(type = "movie"))) {
            val result = MetaDetailsRepository.resolveMetaFromManifests(first.type, listOf(1, 2)) {
                assertEquals(1, it)
                first
            }
            assertSame(first, result)
        }
    }

    @Test
    fun returnsFirstAvailableResponseWhenNoEpisodesExist() = runTest {
        val result = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(preferred, preferred.copy(name = "Other"))) { it }
        assertSame(preferred, result)
        assertNull(MetaDetailsRepository.resolveMetaFromManifests("series", listOf(1, 2)) { null })
    }

    @Test
    fun refusesMismatchedTitleAndKeepsLooking() = runTest {
        val other = source.copy(id = "different")
        val conflicting = source.copy(imdbId = "tt222")
        val first = preferred.copy(imdbId = "tt111")
        val result = MetaDetailsRepository.resolveMetaFromManifests(
            "series", listOf(first, other, conflicting, source),
        ) { it }
        assertEquals(listOf(episode), result?.videos)
        assertEquals("id", result?.id)
        assertEquals("tt111", result?.imdbId)
        assertEquals(first, MetaDetailsRepository.resolveMetaFromManifests("series", listOf(first, other, conflicting)) { it })
    }

    @Test
    fun carriesOnlyTheEpisodeProvidersEmbeddedOrigin() = runTest {
        fun origin(name: String) = EmbeddedMetadataOrigin(
            CalendarSelection(1, "fixture", 1, "https://example.invalid", "instance"),
            AddonManifest(name, name, "", "1", resources = emptyList(), types = listOf("series"),
                transportUrl = "https://example.invalid/$name/manifest.json"),
            "series", "id",
        )
        val firstOrigin = origin("first")
        val secondOrigin = origin("second")
        val stream = StreamItem(url = "https://example.invalid/video", addonName = "second", addonId = "embedded")
        val embeddedEpisode = episode.copy(streams = listOf(stream), available = false)
        val first = preferred.copy(embeddedMetadataOrigin = firstOrigin)
        val second = source.copy(videos = listOf(embeddedEpisode), embeddedMetadataOrigin = secondOrigin)
        val merged = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(first, second)) { it }
        assertSame(secondOrigin, merged?.embeddedMetadataOrigin)
        assertEquals(listOf(embeddedEpisode), merged?.videos)
        val ordinary = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(first, source)) { it }
        assertNull(ordinary?.embeddedMetadataOrigin)
        val unadmitted = second.copy(embeddedMetadataOrigin = null)
        assertSame(first, MetaDetailsRepository.resolveMetaFromManifests("series", listOf(first, unadmitted)) { it })
        assertSame(first, MetaDetailsRepository.resolveMetaFromManifests(
            "series", listOf(first, second), isOriginCurrent = { false },
        ) { it })
        assertSame(first, MetaDetailsRepository.resolveMetaFromManifests(
            "series", listOf(first, second.copy(type = "tv")),
        ) { it })
        val embeddedFirst = preferred.copy(videos = listOf(embeddedEpisode.copy(season = null, episode = null)))
        assertSame(embeddedFirst, MetaDetailsRepository.resolveMetaFromManifests("series", listOf(embeddedFirst, source)) { it })
    }

    @Test
    fun doesNotExpandLookupWithoutReadyScope() = runTest {
        val result = MetaDetailsRepository.resolveMetaFromManifests(
            "series", listOf(preferred, source), allowSeriesFallback = false,
        ) {
            assertSame(preferred, it)
            it
        }
        assertSame(preferred, result)
    }

    @Test
    fun rejectsLateResponseAfterSelectionChanges() = runTest {
        var current = true
        assertFailsWith<CancellationException> {
            MetaDetailsRepository.resolveMetaFromManifests(
                "series", listOf(preferred, source), isCurrent = { current },
            ) {
                if (it === source) current = false
                it
            }
        }
    }

    @Test
    fun keepsPreferredRuntimeRatingAndValidGenericEpisodes() = runTest {
        val first = preferred.copy(runtime = "51m", imdbRating = "8.1")
        val later = source.copy(runtime = "42m", imdbRating = "6.3")
        val merged = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(first, later)) { it }
        assertEquals("51m", merged?.runtime)
        assertEquals("8.1", merged?.imdbRating)
        val generic = first.copy(videos = listOf(episode.copy(title = "Episode 1")))
        assertSame(generic, MetaDetailsRepository.resolveMetaFromManifests("series", listOf(generic, later)) { it })
    }
}
