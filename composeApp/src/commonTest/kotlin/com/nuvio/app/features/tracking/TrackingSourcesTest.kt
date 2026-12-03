package com.nuvio.app.features.tracking

import com.nuvio.app.features.library.LibrarySourceMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrackingSourcesTest {
    @Test
    fun `stored legacy source names retain their meaning`() {
        assertEquals(WatchProgressSource.TRAKT, WatchProgressSource.fromStorage("TRAKT"))
        assertEquals(WatchProgressSource.NUVIO_SYNC, WatchProgressSource.fromStorage("NUVIO_SYNC"))
        assertEquals(LibrarySourceMode.TRAKT, librarySourceModeFromStorage("TRAKT"))
    }

    @Test
    fun `remote watch source falls back when its provider is disconnected`() {
        assertEquals(
            WatchProgressSource.NUVIO_SYNC,
            effectiveWatchProgressSource(WatchProgressSource.SIMKL) { false },
        )
        assertEquals(
            WatchProgressSource.SIMKL,
            effectiveWatchProgressSource(WatchProgressSource.SIMKL) { it == TrackingProviderId.SIMKL },
        )
    }

    @Test
    fun `remote library source falls back to local when disconnected`() {
        assertEquals(
            LibrarySourceMode.LOCAL,
            effectiveLibrarySourceMode(LibrarySourceMode.SIMKL) { false },
        )
        assertEquals(
            LibrarySourceMode.SIMKL,
            effectiveLibrarySourceMode(LibrarySourceMode.SIMKL) { it == TrackingProviderId.SIMKL },
        )
    }

    @Test
    fun `hidden preferences fall back without changing supported choices`() {
        assertEquals(WatchProgressSource.NUVIO_SYNC, WatchProgressSource.TRAKT.visiblePreference())
        assertEquals(WatchProgressSource.NUVIO_SYNC, WatchProgressSource.MDBLIST.visiblePreference())
        assertEquals(WatchProgressSource.ANILIST, WatchProgressSource.ANILIST.visiblePreference())
        assertEquals(WatchProgressSource.SIMKL, WatchProgressSource.SIMKL.visiblePreference())
        assertEquals(LibrarySourceMode.LOCAL, LibrarySourceMode.TRAKT.visiblePreference())
        assertEquals(LibrarySourceMode.LOCAL, LibrarySourceMode.MDBLIST.visiblePreference())
        assertEquals(LibrarySourceMode.ANILIST, LibrarySourceMode.ANILIST.visiblePreference())
        assertEquals(LibrarySourceMode.SIMKL, LibrarySourceMode.SIMKL.visiblePreference())
    }

    @Test
    fun `local sources have no remote provider`() {
        assertNull(WatchProgressSource.NUVIO_SYNC.providerId)
        assertNull(LibrarySourceMode.LOCAL.providerId)
    }
}
