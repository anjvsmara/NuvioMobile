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
import com.nuvio.app.features.simkl.SimklBookmarkSession
import com.nuvio.app.features.simkl.SimklBookmarkEvidence
import com.nuvio.app.features.simkl.SimklActivities
import com.nuvio.app.features.simkl.SimklSyncSnapshot
import com.nuvio.app.features.simkl.SimklSyncUiState
import com.nuvio.app.features.simkl.verifySimklBookmarkCollection
import com.nuvio.app.features.simkl.validatedBookmarkEntries
import com.nuvio.app.features.simkl.decodeSimklBookmarkCategory
import com.nuvio.app.features.simkl.collectSimklBookmarkCategories
import kotlinx.coroutines.test.runTest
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

    @Test
    fun confirmedAniListReceiptCanAdvanceOnlyCurrentProof() {
        val next = snapshot.copy(entries = entries + AniListEntry(id = 2, mediaId = 43))
        val advanced = proof.advanceAfterConfirmedMutation(selection, auth, state, next)
        assertTrue(advanced != null)
        assertTrue(advanced.accepts(selection, auth, state.copy(snapshot = next)))
        assertFalse(proof.accepts(selection, auth, state.copy(snapshot = next)))
        assertNull(proof.advanceAfterConfirmedMutation(selection.copy(generation = 2), auth, state, next))
        assertNull(proof.advanceAfterConfirmedMutation(selection, auth.copy(viewer = AniListViewer(id = 8)), state, next))
        assertNull(proof.advanceAfterConfirmedMutation(selection, auth, state.copy(isLoading = true), next))
        assertNull(proof.advanceAfterConfirmedMutation(selection, auth, state, next.copy(viewerId = 8)))
        assertNull(proof.advanceAfterConfirmedMutation(selection, auth, state, next.copy(checkedAtEpochMs = 2)))
    }

    @Test
    fun perTypeSimklResponseDistinguishesDocumentedEmptyFromError() {
        val type = SimklMediaType.SHOWS
        assertEquals(emptyList(), decodeSimklBookmarkCategory("{}", type))
        assertEquals(emptyList(), decodeSimklBookmarkCategory("null", type))
        assertEquals(emptyList(), decodeSimklBookmarkCategory("""{"shows":[]}""", type))
        assertEquals(1, decodeSimklBookmarkCategory("""{"shows":[{"status":"plantowatch","show":{"ids":{"simkl":42}}}]}""", type)?.size)
        for (body in listOf("", "[]", """{"shows":null}""", """{"movies":[]}""",
            """{"error":"rate_limit"}""", """{"shows":[],"error":"partial"}""",
            """{"shows":[{"status":"unknown","show":{"ids":{"simkl":42}}}]}""",
            """{"shows":[{"status":"plantowatch","show":{"ids":{"simkl":42,"imdb":{}}}}]}""")
        ) assertNull(decodeSimklBookmarkCategory(body, type))
    }

    @Test
    fun simklCollectionStopsOnInvalidResponseOrScopeChange() = runTest {
        val calls = mutableListOf<SimklMediaType>()
        assertEquals(emptyList(), collectSimklBookmarkCategories({ true }) {
            calls += it
            "{}"
        })
        assertEquals(SimklMediaType.entries.toList(), calls)
        calls.clear()
        assertNull(collectSimklBookmarkCategories({ true }) {
            calls += it
            """{"error":"partial"}"""
        })
        assertEquals(1, calls.size)
        calls.clear()
        var current = true
        assertNull(collectSimklBookmarkCategories({ current }) {
            calls += it
            current = false
            "{}"
        })
        assertEquals(1, calls.size)
    }

    @Test
    fun simklEvidenceRejectsReusedProfileAndChangedSnapshot() {
        val session = SimklBookmarkSession(1, 1)
        val observed = listOf(SimklLibraryEntry())
        val sync = SimklSyncUiState(snapshot = SimklSyncSnapshot(entries = observed, watermark = "w"), hasLoaded = true)
        val evidence = SimklBookmarkEvidence(selection, session, 7, emptyList(), observed, "w")
        assertTrue(evidence.accepts(selection, session, sync))
        assertFalse(evidence.accepts(selection.copy(generation = 2), session, sync))
        assertFalse(evidence.accepts(selection, SimklBookmarkSession(1, 1), sync))
        assertFalse(evidence.accepts(selection, null, sync))
        assertFalse(evidence.accepts(selection, session, sync.copy(isLoading = true)))
        assertFalse(evidence.accepts(selection, session, sync.copy(snapshot = sync.snapshot.copy(entries = observed.map { it.copy() }))))
        assertFalse(evidence.accepts(selection, session, sync.copy(snapshot = sync.snapshot.copy(watermark = "new"))))
    }

    @Test
    fun simklVerificationRequiresStableActivitiesAndAccount() = runTest {
        var calls = 0
        val activities = SimklActivities(all = "w")
        assertEquals(7L to emptyList<SimklLibraryEntry>(), verifySimklBookmarkCollection(
            { true }, { 7L }, { activities }, { emptyList() },
        ))
        assertNull(verifySimklBookmarkCollection(
            { true }, { 7L }, { SimklActivities(all = (++calls).toString()) }, { emptyList() },
        ))
        calls = 0
        assertNull(verifySimklBookmarkCollection(
            { true }, { null }, { calls++; activities }, { emptyList() },
        ))
        assertEquals(0, calls)
        var current = true
        assertNull(verifySimklBookmarkCollection(
            { current }, { current = false; 7L }, { calls++; activities }, { emptyList() },
        ))
        assertEquals(0, calls)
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
