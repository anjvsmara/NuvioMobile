package com.nuvio.app.features.settings

import com.nuvio.app.features.addons.ADDON_ROW_KEY_PREFIX
import com.nuvio.app.features.addons.BUILT_IN_USENET_ROW_KEY
import com.nuvio.app.features.addons.isAddonListRowKey
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class SettingsReorderKeyTest {
    private val tailKey = "nuvio_reorder_tail_space"
    private val catalogKeys = listOf(
        homescreenCatalogRowKey("fixture"),
        homescreenCatalogBlockKey("fixture"),
    )
    private val addonKeys = listOf(
        ADDON_ROW_KEY_PREFIX + "https://example.invalid/manifest.json",
        BUILT_IN_USENET_ROW_KEY,
    )

    @Test
    fun syntheticTailAndHeaderAreNotReorderTargets() {
        val rejectedKeys = listOf(tailKey, HOMESCREEN_CATALOGS_HEADER_KEY, 42)
        val allKeys = catalogKeys + addonKeys + rejectedKeys

        for (rejected in rejectedKeys) {
            for (key in allKeys) {
                assertFalse(moveSettingsListRow(rejected, key))
                assertFalse(moveSettingsListRow(key, rejected))
            }
        }
    }

    @Test
    fun catalogAndAddonMovesCannotCrossNamespaces() {
        for (catalog in catalogKeys) {
            for (addon in addonKeys) {
                assertFalse(moveSettingsListRow(catalog, addon))
                assertFalse(moveSettingsListRow(addon, catalog))
            }
        }
    }

    @Test
    fun generatedKeysDoNotCollideWithSyntheticTail() {
        for (suffix in listOf("", tailKey, HOMESCREEN_CATALOGS_HEADER_KEY, ADDON_ROW_KEY_PREFIX)) {
            assertNotEquals(tailKey, homescreenCatalogRowKey(suffix))
            assertNotEquals(tailKey, homescreenCatalogBlockKey(suffix))
            assertNotEquals(tailKey, ADDON_ROW_KEY_PREFIX + suffix)
        }
        assertFalse(isAddonListRowKey(tailKey))
        assertFalse(isAddonListRowKey(HOMESCREEN_CATALOGS_HEADER_KEY))
    }
}
