package com.nuvio.app.features.library

import com.nuvio.app.features.anilist.AniListAuthScope
import com.nuvio.app.features.anilist.AniListAuthState
import com.nuvio.app.features.anilist.AniListBookmarkEvidence
import com.nuvio.app.features.anilist.AniListEntry
import com.nuvio.app.features.anilist.AniListSyncSnapshot
import com.nuvio.app.features.anilist.AniListSyncState
import com.nuvio.app.features.anilist.AniListViewer
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.simkl.SimklAllItemsResponse
import com.nuvio.app.features.simkl.SimklLibraryEntry
import com.nuvio.app.features.simkl.SimklListStatus
import com.nuvio.app.features.simkl.SimklMedia
import com.nuvio.app.features.simkl.SimklMediaType
import com.nuvio.app.features.simkl.validatedBookmarkEntries
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteBookmarkEvidenceTest {
    private val selection = CalendarSelection(1, "fixture-owner", 1, "https://example.invalid", "fixture-profile")
    private val scope = AniListAuthScope(1, 1)
    private val entries = listOf(AniListEntry(id = 1, mediaId = 42))
    private val snapshot = AniListSyncSnapshot(viewerId = 7, entries = entries, checkedAtEpochMs = 1)
    private val auth = AniListAuthState(scope = scope, isAuthenticated = true, viewer = AniListViewer(id = 7))
    private val state = AniListSyncState(scope = scope, snapshot = snapshot)
    private val proof = AniListBookmarkEvidence(selection, scope, 7, entries)

    @Test
    fun onlyCurrentAuthoritativeEntriesAreAdmitted() {
        assertTrue(proof.accepts(selection, auth, state))
        assertFalse(proof.accepts(null, auth, state))
        assertFalse(proof.accepts(selection.copy(generation = 3), auth, state))
        assertFalse(proof.accepts(selection.copy(profileInstanceId = "replacement"), auth, state))
        assertFalse(proof.accepts(selection, auth.copy(scope = scope.copy(generation = 2)), state))
        assertFalse(proof.accepts(selection, auth.copy(isAuthenticated = false), state))
        assertFalse(proof.accepts(selection, auth.copy(viewer = AniListViewer(id = 8)), state))
        assertFalse(proof.accepts(selection, auth, state.copy(snapshot = snapshot.copy(entries = entries.map { it.copy() }))))
        assertFalse(proof.accepts(selection, auth, state.copy(snapshot = snapshot.copy(checkedAtEpochMs = null))))
        assertFalse(proof.accepts(selection, auth, state.copy(isLoading = true)))
    }

    private val row = SimklLibraryEntry(
        status = SimklListStatus.PLAN_TO_WATCH,
        show = SimklMedia(ids = mapOf("simkl" to JsonPrimitive(42))),
    )

    @Test
    fun simklMissingCategoryIsNotExplicitEmpty() {
        assertNull(SimklAllItemsResponse().validatedBookmarkEntries(SimklMediaType.SHOWS))
        assertEquals(emptyList(), SimklAllItemsResponse(shows = emptyList()).validatedBookmarkEntries(SimklMediaType.SHOWS))
        assertEquals(listOf(row), SimklAllItemsResponse(shows = listOf(row)).validatedBookmarkEntries(SimklMediaType.SHOWS))
    }

    @Test
    fun simklRejectsPartialRowsAndDuplicateIdentity() {
        fun validated(vararg entries: SimklLibraryEntry) =
            SimklAllItemsResponse(shows = entries.toList()).validatedBookmarkEntries(SimklMediaType.SHOWS)
        assertNull(validated(row.copy(status = null)))
        assertNull(validated(row.copy(show = SimklMedia())))
        assertNull(validated(row.copy(show = SimklMedia(ids = mapOf("simkl" to JsonObject(emptyMap()))))))
        assertNull(validated(row.copy(movie = row.show)))
        assertNull(validated(row, row))
    }
}
