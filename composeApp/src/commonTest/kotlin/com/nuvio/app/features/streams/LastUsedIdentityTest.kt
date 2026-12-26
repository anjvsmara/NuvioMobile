package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LastUsedIdentityTest {
    @Test fun sourceIdentityUsesProviderAndExactLocatorNotTitle() {
        val a = StreamItem(name = "Same title", addonName = "A", addonId = "addon:a", url = "https://example.invalid/a")
        val b = a.copy(url = "https://example.invalid/b")
        val fingerprint = a.lastUsedFingerprint()
        assertTrue(fingerprint?.isLastUsedDigest() == true)
        assertNotEquals(fingerprint, b.lastUsedFingerprint())
        assertNotEquals(fingerprint, a.copy(addonId = "plugin:b").lastUsedFingerprint())
        assertEquals(fingerprint, a.copy(name = "Renamed").lastUsedFingerprint())
        assertNull(a.copy(url = null).lastUsedFingerprint())
        assertNull(LastUsedIdentity.uniqueIndex(fingerprint, listOf(fingerprint, fingerprint)))
        assertEquals(1, LastUsedIdentity.uniqueIndex(fingerprint, listOf(b.lastUsedFingerprint(), fingerprint)))
    }

    @Test fun mediaKeyDoesNotCrossEpisodesOrFilms() {
        val a = lastUsedMediaKey("series", "show", "show:1:1", 1, 1)
        assertTrue(a?.isLastUsedDigest() == true)
        assertNotEquals(a, lastUsedMediaKey("series", "show", "show:1:2", 1, 2))
        assertNotEquals(a, lastUsedMediaKey("movie", "show", "show:1:1", null, null))
        assertNull(lastUsedMediaKey("series", "show", "show", null, null))
    }
}
