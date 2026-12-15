package com.nuvio.app.features.library

import com.nuvio.app.features.anilist.AniListEntry
import com.nuvio.app.features.anilist.AniListListStatus
import com.nuvio.app.features.anilist.AniListMapping
import com.nuvio.app.features.anilist.AniListMedia
import com.nuvio.app.features.anilist.AniListSyncSnapshot
import com.nuvio.app.features.anilist.libraryMembershipLookup as aniListLookup
import com.nuvio.app.features.simkl.SimklAnimeIdPreference
import com.nuvio.app.features.simkl.SimklLibraryEntry
import com.nuvio.app.features.simkl.SimklListStatus
import com.nuvio.app.features.simkl.SimklMedia
import com.nuvio.app.features.simkl.SimklMediaType
import com.nuvio.app.features.simkl.SimklSyncSnapshot
import com.nuvio.app.features.simkl.SimklSyncUiState
import com.nuvio.app.features.simkl.hasCurrentBookmarkSnapshot
import com.nuvio.app.features.simkl.libraryMembershipLookup as simklLookup
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemoteBookmarkMembershipLookupTest {
    private fun simkl(
        type: SimklMediaType,
        status: SimklListStatus? = SimklListStatus.PLAN_TO_WATCH,
        animeType: String? = null,
    ) = SimklLibraryEntry(
        mediaType = type,
        status = status,
        animeType = animeType,
        show = SimklMedia(ids = mapOf(
            "simkl" to JsonPrimitive(101),
            "imdb" to JsonPrimitive("tt1234567"),
            "mal" to JsonPrimitive(202),
        )),
    )

    @Test
    fun simklUsesUpstreamAliasesAndTypedIdentity() {
        val lookup = SimklSyncSnapshot(entries = listOf(simkl(SimklMediaType.SHOWS)))
            .simklLookup(SimklAnimeIdPreference.IMDB)
        assertTrue(lookup.contains(" TT1234567 ", "series"))
        assertTrue(lookup.contains("imdb:tt1234567", "series"))
        assertTrue(lookup.contains("simkl:101", "series"))
        assertFalse(lookup.contains("simkl:101", "movie"))
        assertFalse(lookup.contains("simkl:101", "anime"))
        assertFalse(lookup.contains("simkl:101", "unsupported"))
        assertFalse(lookup.contains("101", "series"))
    }

    @Test
    fun simklAnimeIsNotExcludedAndMoviesRemainDistinct() {
        val series = SimklSyncSnapshot(entries = listOf(simkl(SimklMediaType.ANIME)))
            .simklLookup(SimklAnimeIdPreference.MAL)
        assertTrue(series.contains("mal:202", "anime"))
        assertTrue(series.contains("mal:202", "series"))
        assertFalse(series.contains("mal:202", "movie"))
        val movie = SimklSyncSnapshot(entries = listOf(simkl(SimklMediaType.ANIME, animeType = "movie")))
            .simklLookup(SimklAnimeIdPreference.IMDB)
        assertTrue(movie.contains("mal:202", "movie"))
        assertTrue(movie.contains("mal:202", "anime"))
        assertFalse(movie.contains("mal:202", "series"))
    }

    @Test
    fun simklMissingStatusDoesNotCreateMembership() {
        val lookup = SimklSyncSnapshot(entries = listOf(simkl(SimklMediaType.SHOWS, status = null)))
            .simklLookup(SimklAnimeIdPreference.IMDB)
        assertFalse(lookup.contains("simkl:101", "series"))
    }

    @Test
    fun simklSnapshotBadgeUsesCurrentScopedEntriesWithoutRemoteProof() {
        val snapshot = SimklSyncSnapshot(isInitialized = true, watermark = "first",
            entries = listOf(simkl(SimklMediaType.SHOWS)))
        var live = SimklSyncUiState(snapshot = snapshot, hasLoaded = true)
        var generation = 1
        val lookup = guardedLibraryMembershipLookup(snapshot.simklLookup(SimklAnimeIdPreference.IMDB)) {
            generation == 1 && live.hasCurrentBookmarkSnapshot(snapshot)
        }
        assertTrue(lookup.contains("simkl:101", "series"))
        live = live.copy(isLoading = true)
        assertFalse(lookup.contains("simkl:101", "series"))
        live = live.copy(isLoading = false, snapshot = snapshot.copy(entries = emptyList(), watermark = "next"))
        assertFalse(lookup.contains("simkl:101", "series"))
        live = SimklSyncUiState(snapshot = snapshot, hasLoaded = true)
        generation = 2
        assertFalse(lookup.contains("simkl:101", "series"))
        generation = 3
        assertFalse(lookup.contains("simkl:101", "series"))
    }

    private fun anime(id: Long, format: String = "TV") = AniListEntry(
        id = id, mediaId = id, status = AniListListStatus.PLANNING,
        media = AniListMedia(id = id, format = format),
    )

    private fun aniList(entries: List<AniListEntry> = listOf(anime(42))) = AniListSyncSnapshot(
        viewerId = 7, checkedAtEpochMs = 1L, entries = entries,
        mappings = mapOf(
            42L to AniListMapping(anilist = 42, mal = 101, imdb = "tt1234567"),
            43L to AniListMapping(anilist = 43, mal = 102, imdb = "tt1234567"),
        ),
    )

    @Test
    fun aniListUsesKnownTypedAliasesAndViewer() {
        val snapshot = aniList()
        val lookup = snapshot.aniListLookup(7)
        assertTrue(lookup.contains("anilist:42", "series"))
        assertTrue(lookup.contains("mal:101", "anime"))
        assertTrue(lookup.contains("imdb:tt1234567", "series"))
        assertFalse(lookup.contains("anilist:42", "movie"))
        assertFalse(lookup.contains("anilist:42", "unsupported"))
        assertFalse(snapshot.aniListLookup(8).contains("anilist:42", "series"))
        assertFalse(snapshot.aniListLookup(0).contains("anilist:42", "series"))
        assertFalse(snapshot.copy(checkedAtEpochMs = null).aniListLookup(7).contains("anilist:42", "series"))
    }

    @Test
    fun aniListAmbiguousAliasFailsClosedButNativeIdsRemain() {
        val lookup = aniList(listOf(anime(42), anime(43))).aniListLookup(7)
        assertFalse(lookup.contains("tt1234567", "series"))
        assertTrue(lookup.contains("anilist:42", "series"))
        assertTrue(lookup.contains("anilist:43", "series"))
    }

    @Test
    fun aniListMovieDoesNotBecomeSeriesAndUnknownFormatIsRejected() {
        val lookup = aniList(listOf(anime(42, "MOVIE"), anime(43, "UNKNOWN"))).aniListLookup(7)
        assertTrue(lookup.contains("anilist:42", "movie"))
        assertFalse(lookup.contains("anilist:42", "series"))
        assertFalse(lookup.contains("anilist:43", "series"))
    }

    @Test
    fun capturedIndexCanBeRevokedWithoutChangingMembership() {
        val raw = aniList().aniListLookup(7)
        var generation = 1
        val captured = generation
        val guarded = guardedLibraryMembershipLookup(raw) { generation == captured }
        assertTrue(guarded.contains("anilist:42", "series"))
        generation++
        assertFalse(guarded.contains("anilist:42", "series"))
        generation++
        assertFalse(guarded.contains("anilist:42", "series"))
        assertTrue(raw.contains("anilist:42", "series"))
    }
}
