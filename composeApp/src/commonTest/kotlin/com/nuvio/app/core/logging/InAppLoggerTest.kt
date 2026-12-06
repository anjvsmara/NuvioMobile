package com.nuvio.app.core.logging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InAppLoggerTest {
    @Test
    fun addonConfigurationUuidIsRedactedWithoutRemovingReadableSlugs() {
        val uuid = "12345678-1234-4abc-8def-123456789abc"
        val url = "https://example.com/stremio/$uuid/meta/series/episode-title-with-slugs"
        val safe = InAppLogger.redactUrl(url)
        assertFalse(safe.contains(uuid))
        assertTrue(safe.contains("/stremio/[redacted]/meta/series/episode-title-with-slugs"))
        assertFalse(InAppLogger.sanitize("Fetching $url config=$uuid").contains(uuid))
        assertFalse(InAppLogger.redactUrl("https://example.com/search?q=prefix-$uuid").contains(uuid))
    }

    @Test
    fun optInCategoriesAndRedaction() {
        InAppLogger.clear()
        InAppLogger.setEnabled(false)
        try {
            InAppLogger.info("App/Startup", "disabled")
            assertTrue(InAppLogger.entries.value.isEmpty())
            InAppLogger.setEnabled(true)
            InAppLogger.clear()
            listOf("App", "Addon", "Metadata", "Streams", "Network", "Player", "Plugin").forEach {
                InAppLogger.info("$it/Test", "token=hidden-test-token https://example.com/private-token?key=hidden-test-key")
            }
            assertEquals(7, InAppLogger.entries.value.size)
            assertEquals(setOf("App", "Addon", "Metadata", "Streams", "Network", "Player", "Plugin"), InAppLogger.entries.value.map { it.category }.toSet())
            assertFalse(InAppLogger.dump().contains("hidden-test-token"))
            assertFalse(InAppLogger.dump().contains("private-token"))
            val safeUrl = InAppLogger.redactUrl("https://example.com/anime/fx-senshi-kurumi-chan-episode-6/?api_key=supersecret&language=en-US")
            assertTrue(safeUrl.contains("/anime/fx-senshi-kurumi-chan-episode-6/"))
            assertTrue(safeUrl.contains("language=en-US"))
            assertFalse(safeUrl.contains("supersecret"))
            assertFalse(InAppLogger.sanitize("Authorization: Bearer example-secret").contains("example-secret"))
            assertFalse(InAppLogger.dump().contains("hidden-test-key"))
            InAppLogger.setEnabled(false)
            InAppLogger.info("App/Startup", "disabled again")
            assertEquals(7, InAppLogger.entries.value.size)
        } finally {
            InAppLogger.setEnabled(false)
            InAppLogger.clear()
        }
    }
}
