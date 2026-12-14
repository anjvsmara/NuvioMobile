package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TorrentDownloadOwnershipTest {
    private val key = "a".repeat(64)
    private val file = "td_${key}_fixture.mkv"

    @Test
    fun ownerMaterialSeparatesAccountBackendAndInstance() {
        val base = torrentDownloadOwnerMaterial("owner", "owner", "backend", 1, "row")
        assertNotEquals(null, base)
        assertEquals(base, torrentDownloadOwnerMaterial("owner", "owner", "backend", 1, "row"))
        assertNotEquals(base, torrentDownloadOwnerMaterial("other", "other", "backend", 1, "row"))
        assertNotEquals(base, torrentDownloadOwnerMaterial("owner", "owner", "other", 1, "row"))
        assertNotEquals(base, torrentDownloadOwnerMaterial("owner", "owner", "backend", 2, "row"))
        assertNotEquals(base, torrentDownloadOwnerMaterial("owner", "owner", "backend", 1, "replacement"))
        assertNull(torrentDownloadOwnerMaterial("owner", "other", "backend", 1, "row"))
        assertNull(torrentDownloadOwnerMaterial("", "", "backend", 1, "row"))
        assertNull(torrentDownloadOwnerMaterial("owner", "owner", "", 1, "row"))
        assertNull(torrentDownloadOwnerMaterial("owner", "owner", "backend", 0, "row"))
        assertNull(torrentDownloadOwnerMaterial("owner", "owner", "backend", 1, ""))
    }

    @Test
    fun onlyScopedSafeDestinationMatches() {
        assertEquals("torrent_downloads_v1_$key", torrentDownloadStorageKey(key))
        assertNull(torrentDownloadStorageKey("a"))
        assertNull(torrentDownloadStorageKey("A".repeat(64)))
        assertTrue(torrentDownloadOwnsFile(key, key, file))
        assertFalse(torrentDownloadOwnsFile(key, null, file))
        assertFalse(torrentDownloadOwnsFile(key, "b".repeat(64), file))
        assertFalse(torrentDownloadOwnsFile(null, null, file))
        assertFalse(torrentDownloadOwnsFile(key, key, "legacy.mkv"))
        assertFalse(torrentDownloadOwnsFile(key, key, "td_${key}_../escape"))
        assertFalse(torrentDownloadOwnsFile(key, key, "td_${key}_..\\escape"))
        assertFalse(torrentDownloadOwnsFile(key, key, "td_${key}_"))
    }
}
