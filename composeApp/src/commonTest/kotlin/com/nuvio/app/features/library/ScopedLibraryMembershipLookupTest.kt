package com.nuvio.app.features.library

import com.nuvio.app.core.ui.PosterCardStyleUiState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScopedLibraryMembershipLookupTest {
    private fun item(id: String, type: String = "series") =
        LibraryItem(id = id, type = type, name = id, savedAtEpochMs = 1L)

    @Test
    fun exactLocalMembershipAndTypeArePreserved() {
        val state = LibraryLocalState()
        val loading = state.beginProfileLoad(1).snapshot
        val snapshot = checkNotNull(state.completeProfileLoad(loading.token, 1, listOf(item("tt123"))))
        val lookup = snapshot.membershipLookup { state.isContentCurrent(snapshot) }
        assertTrue(lookup.contains("tt123", "series"))
        assertTrue(lookup.contains(" tt123 ", " SERIES "))
        assertFalse(lookup.contains("tt123", "movie"))
        assertFalse(lookup.contains("TT123", "series"))
    }

    @Test
    fun oldLookupFailsAfterMutationAndProfileRoundTrip() {
        val state = LibraryLocalState()
        val a = state.beginProfileLoad(1).snapshot
        val snapshot = checkNotNull(state.completeProfileLoad(a.token, 1, listOf(item("a"))))
        val old = snapshot.membershipLookup { state.isContentCurrent(snapshot) }
        assertTrue(old.contains("a", "series"))
        state.upsert(item("new"))
        assertFalse(old.contains("a", "series"))
        val b = state.beginProfileLoad(2).snapshot
        state.completeProfileLoad(b.token, 2, listOf(item("b")))
        val aAgain = state.beginProfileLoad(1).snapshot
        val ready = checkNotNull(state.completeProfileLoad(aAgain.token, 1, listOf(item("a"))))
        assertFalse(old.contains("a", "series"))
        assertTrue(ready.membershipLookup { state.isContentCurrent(ready) }.contains("a", "series"))
    }

    @Test
    fun notReadyAndInvalidatedDuringReadFailClosed() {
        val state = LibraryLocalState()
        val loading = state.beginProfileLoad(1).snapshot
        assertFalse(loading.membershipLookup { true }.contains("a", "series"))
        var admitted = true
        val lookup = guardedLibraryMembershipLookup(LibraryMembershipLookup { _, _ ->
            admitted = false
            true
        }) { admitted }
        assertFalse(lookup.contains("a", "series"))
        assertFalse(lookup.contains("a", "series"))
    }

    @Test
    fun posterVisibilityDoesNotChangeDetailMembership() {
        var admitted = true
        var badgeEnabled = true
        val detail = guardedLibraryMembershipLookup(LibraryMembershipLookup { id, type ->
            id == "fixture" && type == "series"
        }) { admitted }
        val poster = posterLibraryMembershipLookup(detail) { badgeEnabled }
        assertTrue(detail.contains("fixture", "series"))
        assertTrue(poster.contains("fixture", "series"))
        badgeEnabled = false
        assertTrue(detail.contains("fixture", "series"))
        assertFalse(poster.contains("fixture", "series"))
        admitted = false
        badgeEnabled = true
        assertFalse(detail.contains("fixture", "series"))
        assertFalse(poster.contains("fixture", "series"))
    }

    @Test
    fun posterPreferenceDefaultsOnLikeUpstream() {
        assertTrue(PosterCardStyleUiState().showLibraryBadge)
        assertFalse(PosterCardStyleUiState().copy(showLibraryBadge = false).showLibraryBadge)
    }
}
