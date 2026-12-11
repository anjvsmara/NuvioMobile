package com.nuvio.app.core.ui

import com.nuvio.app.features.library.LibraryMembershipLookup
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PosterLibraryBadgeTest {
    @Test
    fun membershipBadgeRequiresMembershipAndNoWatchedBadge() {
        assertTrue(shouldShowLibraryBadge(isInLibrary = true, isWatched = false))
        assertFalse(shouldShowLibraryBadge(isInLibrary = true, isWatched = true))
        assertFalse(shouldShowLibraryBadge(isInLibrary = false, isWatched = true))
        assertFalse(shouldShowLibraryBadge(isInLibrary = false, isWatched = false))
    }

    @Test
    fun defaultLookupNeverShowsMembership() {
        assertFalse(LibraryMembershipLookup.NONE.contains("tt123", "movie"))
        assertFalse(LibraryMembershipLookup.NONE.contains("anilist:123", "series"))
    }
}
