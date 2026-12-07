package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import com.nuvio.app.core.sync.decodeSyncString
import com.nuvio.app.core.sync.encodeSyncString
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.CustomThemeColors
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.membership.MemberAssetStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileStorage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ThemeSettingsRepositoryTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE).edit().clear().commit()
        ThemeSettingsStorage.initialize(context)
        MemberAssetStorage.initialize(context)
        MemberAccessRepository.clearLocalState()
        ThemeSettingsRepository.clearLocalState()
    }

    @AfterTest
    fun clearState() {
        ThemeSettingsRepository.clearLocalState()
    }

    @Test
    fun adaptedThemeNamesRoundTripThroughLocalReloadAndProfileSync() {
        val themes = listOf(AppTheme.MESSENGER, AppTheme.AMETHYST, AppTheme.BLOSSOM, AppTheme.LAGOON, AppTheme.SUNSET)
        for (theme in themes) {
            ThemeSettingsRepository.setTheme(theme)
            val payload = ThemeSettingsStorage.exportToSyncPayload()
            assertEquals(theme.name, payload.decodeSyncString("selected_theme"))

            ThemeSettingsRepository.setTheme(AppTheme.WHITE)
            ThemeSettingsStorage.replaceFromSyncPayload(payload)
            ThemeSettingsStorage.initialize(RuntimeEnvironment.getApplication())
            ThemeSettingsRepository.clearLocalState()
            ThemeSettingsRepository.ensureLoaded()
            assertEquals(theme, ThemeSettingsRepository.selectedThemePreference.value)
            assertEquals(theme, ThemeSettingsRepository.selectedTheme.value)
        }
    }

    @Test
    fun legacyAndUnknownSyncNamesContinueToResolveThroughExistingFallback() {
        ThemeSettingsStorage.replaceFromSyncPayload(buildJsonObject {
            put("selected_theme", encodeSyncString("OCEAN"))
        })
        ThemeSettingsRepository.onProfileChanged()
        assertEquals(AppTheme.OCEAN, ThemeSettingsRepository.selectedTheme.value)

        ThemeSettingsStorage.replaceFromSyncPayload(buildJsonObject {
            put("selected_theme", encodeSyncString("FUTURE_THEME"))
        })
        ThemeSettingsRepository.onProfileChanged()
        assertNull(ThemeSettingsRepository.selectedThemePreference.value)
        assertEquals(AppTheme.WHITE, ThemeSettingsRepository.selectedTheme.value)
        assertEquals("FUTURE_THEME", ThemeSettingsStorage.loadSelectedTheme())
    }

    @Test
    fun cachedProfileSwitchRestoresEachProfilesThemeAndSyncStaysScoped() {
        ProfileStorage.initialize(RuntimeEnvironment.getApplication())
        fun restoreProfile(profileId: Int) {
            ProfileStorage.savePayload(
                """{"userId":"fixture-owner","activeProfileIndex":$profileId,"profiles":[
                    {"id":"fixture-a","profile_index":1},{"id":"fixture-b","profile_index":2}]}""",
            )
            assertTrue(ProfileRepository.loadCachedProfiles())
            assertEquals(profileId, ProfileRepository.activeProfileId)
        }

        try {
            restoreProfile(1)
            ThemeSettingsRepository.setTheme(AppTheme.AMETHYST)

            restoreProfile(2)
            assertEquals(AppTheme.WHITE, ThemeSettingsRepository.selectedTheme.value)
            ThemeSettingsStorage.replaceFromSyncPayload(buildJsonObject {
                put("selected_theme", encodeSyncString("SUNSET"))
            })
            ThemeSettingsRepository.onProfileChanged()
            assertEquals(AppTheme.SUNSET, ThemeSettingsRepository.selectedTheme.value)

            restoreProfile(1)
            assertEquals(AppTheme.AMETHYST, ThemeSettingsRepository.selectedTheme.value)
            assertEquals("AMETHYST", ThemeSettingsStorage.exportToSyncPayload().decodeSyncString("selected_theme"))
            assertEquals("SUNSET", ThemeSettingsStorage.loadSelectedTheme(profileId = 2))
        } finally {
            ProfileStorage.savePayload("")
            ProfileRepository.clearInMemory()
        }
    }

    @Test
    fun glowDefaultsOnAndRetainsItsPreferenceAcrossStyleChangesAndReloads() {
        ThemeSettingsRepository.ensureLoaded()
        assertEquals(true, ThemeSettingsRepository.navBarGlowEnabled.value)

        ThemeSettingsRepository.setNavBarGlowEnabled(false)
        ThemeSettingsRepository.setNavBarStyle(NavBarStyle.CLASSIC)
        ThemeSettingsRepository.setNavBarStyle(NavBarStyle.COMPACT)
        ThemeSettingsRepository.clearLocalState()
        ThemeSettingsRepository.ensureLoaded()

        assertEquals(false, ThemeSettingsRepository.navBarGlowEnabled.value)
        assertEquals(NavBarStyle.COMPACT, ThemeSettingsRepository.navBarStyle.value)

        ThemeSettingsStorage.replaceFromSyncPayload(kotlinx.serialization.json.buildJsonObject {})
        ThemeSettingsRepository.onProfileChanged()
        assertEquals(true, ThemeSettingsRepository.navBarGlowEnabled.value)
    }

    @Test
    fun nonMembersCanSaveAndReloadASolidCustomTheme() {
        val colors = CustomThemeColors.solid(0x2255AA)

        ThemeSettingsRepository.setCustomTheme(colors)
        ThemeSettingsRepository.onProfileChanged()

        assertEquals(AppTheme.CUSTOM, ThemeSettingsRepository.selectedTheme.value)
        assertEquals(colors, ThemeSettingsRepository.customThemeColors.value)
        assertEquals(colors, ThemeSettingsRepository.customThemePreference.value)
        assertEquals(colors.encode(), ThemeSettingsStorage.loadCustomThemeColors())
    }

    @Test
    fun savingAGradientWithoutMembershipStoresOnlyItsMainColor() {
        ThemeSettingsRepository.setCustomTheme(CustomThemeColors(0x112233, 0x445566, 0x778899))
        val expected = CustomThemeColors.solid(0x445566)

        assertEquals(AppTheme.CUSTOM, ThemeSettingsRepository.selectedTheme.value)
        assertEquals(expected, ThemeSettingsRepository.customThemeColors.value)
        assertEquals(expected, ThemeSettingsRepository.customThemePreference.value)
        assertEquals(expected.encode(), ThemeSettingsStorage.loadCustomThemeColors())
    }

    @Test
    fun loadingASyncedGradientWithoutMembershipPreservesTheSavedStops() {
        val saved = CustomThemeColors(0x112233, 0x445566, 0x778899)
        ThemeSettingsStorage.saveCustomThemeColors(saved.encode())
        ThemeSettingsStorage.saveSelectedTheme(AppTheme.CUSTOM.name)

        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.setTheme(AppTheme.WHITE)
        ThemeSettingsRepository.setTheme(AppTheme.CUSTOM)

        assertEquals(AppTheme.CUSTOM, ThemeSettingsRepository.selectedTheme.value)
        assertEquals(CustomThemeColors.solid(0x445566), ThemeSettingsRepository.customThemeColors.value)
        assertEquals(saved, ThemeSettingsRepository.customThemePreference.value)
        assertEquals(saved.encode(), ThemeSettingsStorage.exportToSyncPayload().decodeSyncString("custom_theme_colors"))
    }
}
