package com.nuvio.app.core.ui

import androidx.compose.ui.semantics.Role
import com.nuvio.app.features.settings.AppIconChoice
import com.nuvio.app.features.settings.AppIconOption

import com.nuvio.app.features.player.EpisodeSeasonChip

import com.nuvio.app.features.player.AddonFilterChip

import com.nuvio.app.features.watchprogress.ContinueWatchingSectionStyle

import com.nuvio.app.features.settings.ContinueWatchingStyleOption

import com.nuvio.app.features.settings.SettingsGroupDivider

import com.nuvio.app.features.settings.UsenetChip
import com.nuvio.app.features.settings.DebugLogFilterChip
import com.nuvio.app.features.details.components.DetailArtworkMetaBadge
import com.nuvio.app.features.player.PassiveRebufferIndicator
import kotlin.test.assertNotEquals
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performTextInput
import com.nuvio.app.features.settings.tonalSettingsInputColors
import android.app.Application
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.painter.ColorPainter
import com.nuvio.app.features.settings.SettingsNavigationRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.components.EpisodeNavigationJumpSheet
import com.nuvio.app.features.library.LibrarySourceSwitch
import com.nuvio.app.features.library.LibraryViewMode
import com.nuvio.app.features.settings.TonalDetailOption
import com.nuvio.app.features.settings.TonalPosterOption
import com.nuvio.app.features.settings.settingsFooterContent
import com.nuvio.app.features.settings.MetaEpisodeCardStyleOption
import com.nuvio.app.features.details.MetaEpisodeCardStyle
import com.nuvio.app.features.settings.SettingsGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectivePolishTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun debugLogFilterChipsKeepSelectionAcrossThemeChanges() {
        val selected = mutableStateOf("All")
        val theme = mutableStateOf(AppTheme.MESSENGER)
        val events = mutableListOf<String>()
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                SettingsGroup(isTablet = false) {
                    Row {
                        listOf("All", "Warn").forEach { label ->
                            DebugLogFilterChip(label, selected.value == label) {
                                selected.value = label
                                events += label
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Warn").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithText("All").assertIsNotSelected()
        compose.runOnIdle { theme.value = AppTheme.WHITE }
        compose.onNodeWithText("Warn").assertIsSelected()
        compose.onNodeWithText("All").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("Warn", "All"), events) }
    }

    @Test
    fun detailArtworkBadgeHasReadableFrostOnBrightAndDarkBackdrops() {
        compose.setContent {
            NuvioTheme {
                Row {
                    Box(Modifier.background(Color.White)) {
                        DetailArtworkMetaBadge("TV-14", Modifier.testTag("detail-bright"))
                    }
                    Box(Modifier.background(Color.Black)) {
                        DetailArtworkMetaBadge("TV-14", Modifier.testTag("detail-dark"))
                    }
                }
            }
        }
        val bright = compose.onNodeWithTag("detail-bright").captureToImage().toPixelMap()
        val dark = compose.onNodeWithTag("detail-dark").captureToImage().toPixelMap()
        val brightFill = bright[bright.width / 2, 1]
        val darkFill = dark[dark.width / 2, 1]
        assertTrue(choiceContrast(Color.White, brightFill) >= 4.5f)
        assertTrue(choiceContrast(Color.White, darkFill) >= 4.5f)
        assertTrue(brightFill.luminance() > darkFill.luminance())
    }

    @Test
    fun posterOptionsKeepNativeHeightAndVisualFillWhileSelectionRemainsClickable() {
        val selected = mutableStateOf(true)
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.AMETHYST) {
                Row(Modifier.background(Color.Black)) {
                    Box(Modifier.testTag("tonal")) {
                        TonalPosterOption("Preset", selected.value) { selected.value = false }
                    }
                    Box(Modifier.testTag("native")) {
                        FilterChip(selected = true, onClick = {}, label = { Text("Preset") }, border = null)
                    }
                }
            }
        }
        fun image(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        val native = image("native")
        val tonal = image("tonal")
        assertEquals(native.height, tonal.height)
        assertEquals(native.width, tonal.width)
        val nativeRows = (0 until native.height).filter { native[native.width / 7, it] != Color.Black }
        val tonalRows = (0 until tonal.height).filter { tonal[tonal.width / 7, it] != Color.Black }
        assertEquals(nativeRows, tonalRows)
        compose.onNode(androidx.compose.ui.test.hasText("Preset").and(
            androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("tonal")),
        )).assertIsSelected().performClick().assertIsNotSelected()
    }

    @Test
    fun modeOptionsAndLibraryTabsPreserveSelectionAndCallbacksAcrossThemeChange() {
        val mode = mutableStateOf(LibraryViewMode.Saved)
        val dark = mutableStateOf(false)
        val theme = mutableStateOf(AppTheme.MESSENGER)
        val events = mutableListOf<LibraryViewMode>()
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                Column {
                    LibrarySourceSwitch(mode.value, showServers = true, onModeSelected = {
                        events += it
                        mode.value = it
                    })
                    TonalDetailOption("Normal fixture", !dark.value) { dark.value = false }
                    TonalDetailOption("Cinematic fixture", dark.value) { dark.value = true }
                }
            }
        }
        compose.onNodeWithText("Saved").assertIsSelected()
        compose.onNodeWithText("Cloud").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithText("Cinematic fixture").performClick().assertIsSelected()
        compose.runOnIdle { theme.value = AppTheme.OCEAN }
        compose.onNodeWithText("Cloud").assertIsSelected()
        compose.onNodeWithText("Saved").performClick().assertIsSelected()
        compose.onNodeWithText("Normal fixture").assertIsNotSelected()
        compose.runOnIdle {
            theme.value = AppTheme.MESSENGER
            assertEquals(listOf(LibraryViewMode.Cloud, LibraryViewMode.Saved), events)
        }
        compose.onNodeWithText("Saved").assertIsSelected()
    }

    @Test
    fun librarySourceTabsUseUniformBorderlessTonalFill() {
        val mode = mutableStateOf(LibraryViewMode.Saved)
        val theme = mutableStateOf(AppTheme.MESSENGER)
        val amoled = mutableStateOf(false)
        val servers = mutableStateOf(true)
        var parent = Color.Unspecified
        var accent = Color.Unspecified
        var surface = Color.Unspecified
        val calls = mutableListOf<LibraryViewMode>()
        compose.setContent {
            NuvioTheme(appTheme = theme.value, amoled = amoled.value) {
                val background = MaterialTheme.colorScheme.background
                val primary = MaterialTheme.colorScheme.primary
                val card = MaterialTheme.nuvio.colors.surface
                SideEffect {
                    parent = background
                    accent = primary
                    surface = card
                }
                Box(Modifier.background(background)) {
                    LibrarySourceSwitch(mode.value, showServers = servers.value, onModeSelected = {
                        mode.value = it
                        calls += it
                    })
                }
            }
        }
        fun assertFill(label: String, selected: Boolean) {
            val pixels = compose.onNodeWithText(label).captureToImage().toPixelMap()
            val expected = if (!selected && label != "Servers") surface else tonalChoiceFill(parent, accent, selected)
            val x = pixels.width / 2
            // Sample the flat top edge and the padded interior, away from the glyphs.
            // An accent outline would differ from the expected uniform fill.
            for (y in listOf(0, 1, pixels.height / 6)) {
                val actual = pixels[x, y]
                assertTrue(kotlin.math.abs(actual.red - expected.red) <= 0.05f, "$label red y=$y")
                assertTrue(kotlin.math.abs(actual.green - expected.green) <= 0.05f, "$label green y=$y")
                assertTrue(kotlin.math.abs(actual.blue - expected.blue) <= 0.05f, "$label blue y=$y")
            }
        }
        for (preset in listOf(AppTheme.MESSENGER, AppTheme.WHITE, AppTheme.CUSTOM)) {
            for (black in listOf(false, true)) {
                compose.runOnIdle {
                    theme.value = preset
                    amoled.value = black
                    mode.value = LibraryViewMode.Saved
                }
                compose.onNodeWithText("Saved").assertIsSelected()
                assertFill("Saved", true)
                assertFill("Cloud", false)
                assertFill("Servers", false)
                compose.onNodeWithText("Cloud").performClick().assertIsSelected()
                assertFill("Saved", false)
                assertFill("Cloud", true)
                compose.onNodeWithText("Servers").performClick()
                assertFill("Servers", true)
                assertFill("Cloud", false)
            }
        }
        compose.runOnIdle {
            mode.value = LibraryViewMode.Saved
            servers.value = false
            assertEquals(List(6) { listOf(LibraryViewMode.Cloud, LibraryViewMode.Servers) }.flatten(), calls)
        }
        compose.onNodeWithText("Servers").assertDoesNotExist()
        compose.onNodeWithText("Saved").assertIsSelected()
    }

    @Test
    fun jumpPageLabelHasOnlyPageNumbersAndUnairedTileIsStillSelectable() {
        val episodes = (1..26).map { number ->
            MetaVideo("fixture-$number", "Episode $number", available = number != 26, season = 1, episode = number)
        }
        val calls = mutableListOf<Pair<Int, String>>()
        compose.setContent {
            NuvioTheme {
                EpisodeNavigationJumpSheet(
                    episodesBySeason = mapOf(1 to episodes),
                    seasonPosters = emptyMap(),
                    seriesPoster = null,
                    seasons = listOf(1),
                    initialSeason = 1,
                    lastJumpBySeason = emptyMap(),
                    upNextSeason = 1,
                    upNextEpisode = 1,
                    watched = { false },
                    onSelect = { season, episode -> calls += season to episode.id },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Page 1 of 2").assertExists()
        compose.onNodeWithText("1–25", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Prev").assertIsNotEnabled()
        compose.onNodeWithText("1").assertIsSelected().assertIsEnabled()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Page 2 of 2").assertExists()
        compose.onNodeWithText("Next").assertIsNotEnabled()
        compose.onNodeWithText("26").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(1 to "fixture-26"), calls) }
    }

    @Test
    fun glassFallbackKeepsArtworkAndReadableWhiteOnBrightBackground() {
        compose.setContent {
            Column {
                Box(Modifier.size(80.dp).background(Color.White)
                    .background(artworkStatusFrost(Color(0xFFB45309))).testTag("home"))
                Box(Modifier.size(80.dp).background(Color.White).background(UnairedEpisodeFrost).testTag("episode"))
                Box(Modifier.size(80.dp).background(Color(0xFF152232))) {
                    Box(Modifier.size(40.dp, 80.dp).background(Color.White.copy(alpha = 0.08f)))
                    Box(Modifier.size(80.dp).background(AniListSyncFrost).testTag("sync"))
                }
            }
        }
        fun pixels(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        val badge = pixels("home")
        for (y in 1 until badge.height - 1) {
            val bg = badge[badge.width / 2, y].luminance()
            assertTrue(1.05f / (bg + 0.05f) >= 4.5f)
        }
        val poster = pixels("episode")
        val numberBackdrop = poster[poster.width / 2, poster.height / 4].luminance()
        assertTrue(1.05f / (numberBackdrop + 0.05f) >= 4.5f)
        assertTrue(poster[poster.width / 2, poster.height * 3 / 4].luminance() > numberBackdrop)
        val strip = pixels("sync")
        val y = strip.height / 2
        assertTrue(strip[strip.width / 4, y].luminance() > strip[strip.width * 3 / 4, y].luminance())
    }

    @Test
    fun newBorderlessGlassFallbackKeepsReadableWhiteTextAndGradient() {
        compose.setContent {
            Column {
                Box(Modifier.size(120.dp, 40.dp).background(Color.White)
                    .artworkGradientStatusGlass(null, ThemeColors.Messenger.accentStops(AccentRole.Fill))
                    .testTag("gradient-badge"))
                Box(Modifier.size(120.dp, 40.dp).background(Color.White)
                    .softArtworkStatusGlass(null).testTag("neutral-badge"))
            }
        }
        fun pixels(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        val gradient = pixels("gradient-badge")
        val y = gradient.height / 2
        assertNotEquals(gradient[gradient.width / 8, y], gradient[gradient.width * 7 / 8, y])
        val neutral = pixels("neutral-badge")
        for (badge in listOf(gradient, neutral)) {
            for (x in 1 until badge.width - 1) {
                val luminance = badge[x, badge.height / 2].luminance()
                assertTrue(1.05f / (luminance + 0.05f) >= 4.5f)
            }
        }
    }

    @Test
    fun tonalSettingsInputHasVisibleRestingFillAndStillAcceptsText() {
        val value = mutableStateOf("")
        var parentColor = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val parent = MaterialTheme.nuvio.colors.surface
                SideEffect { parentColor = parent }
                Box(Modifier.background(parent)) {
                    NuvioOutlinedTextField(
                        value = value.value,
                        onValueChange = { value.value = it },
                        modifier = Modifier.width(240.dp).testTag("tonalInput"),
                        colors = tonalSettingsInputColors(),
                    )
                }
            }
        }
        val input = compose.onNodeWithTag("tonalInput")
        val pixels = input.captureToImage().toPixelMap()
        assertTrue(choiceContrast(pixels[pixels.width / 2, pixels.height / 2], parentColor) >= InputFillContrast - 0.03f)
        input.performClick().assertIsFocused().performTextInput("fixture")
        compose.runOnIdle { assertEquals("fixture", value.value) }
    }

    @Test
    fun tonalPolicyUsesBorderlessRestAndPreservesOtherIndicators() {
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val tokens = MaterialTheme.nuvio.colors
                val native = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Color.Magenta,
                    disabledBorderColor = Color.Cyan,
                    errorBorderColor = Color.Red,
                )
                val tonal = native.withTonalInputSurface(tokens.surface, tokens.accent)
                SideEffect {
                    val fill = inputTonalFill(tokens.surface, tokens.accent)
                    assertEquals(Color.Transparent, tonal.unfocusedIndicatorColor)
                    assertTrue(choiceContrast(fill, tokens.surface) >= InputFillContrast - 0.01f)
                    assertTrue(choiceContrast(tonal.unfocusedTextColor, fill) >= 4.5f)
                    assertEquals(Color.Magenta, native.unfocusedIndicatorColor)
                    assertEquals(Color.Cyan, tonal.disabledIndicatorColor)
                    assertEquals(Color.Red, tonal.errorIndicatorColor)
                    assertEquals(native.focusedIndicatorColor, tonal.focusedIndicatorColor)
                    assertEquals(native.cursorColor, tonal.cursorColor)
                    assertEquals(inputTonalFill(tokens.surface, tokens.accent), tonal.unfocusedContainerColor)
                    assertNotEquals(tokens.surface, tonal.unfocusedContainerColor)
                    val black = native.withTonalInputSurface(Color.Black, tokens.accent)
                    assertEquals(inputTonalOutline(black.unfocusedContainerColor, Color.Black, tokens.accent), black.unfocusedIndicatorColor)
                }
                NuvioOutlinedTextField("fixture", {}, Modifier.testTag("disabledTonal"), enabled = false, colors = tonal)
            }
        }
        compose.onNodeWithTag("disabledTonal").assertIsNotEnabled()
    }

    @Test
    fun usenetChipsPaintOnlyNativeVisualBoundsAndKeepSelection() {
        val selected = mutableStateOf(true)
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                Row(Modifier.background(Color.Black)) {
                    Box(Modifier.testTag("usenet")) {
                        UsenetChip("4", selected.value) { selected.value = false }
                    }
                    Box(Modifier.testTag("nativeChip")) {
                        FilterChip(selected = true, onClick = {}, label = { Text("4") }, border = null)
                    }
                }
            }
        }
        fun image(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        val actual = image("usenet")
        val native = image("nativeChip")
        assertEquals(native.height, actual.height)
        assertEquals(native.width, actual.width)
        val nativeRows = (0 until native.height).filter { native[native.width / 7, it] != Color.Black }
        val actualRows = (0 until actual.height).filter { actual[actual.width / 7, it] != Color.Black }
        assertEquals(nativeRows, actualRows)
        compose.onNode(androidx.compose.ui.test.hasText("4").and(
            androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("usenet")),
        )).assertIsSelected().performClick().assertIsNotSelected()
    }

    @Test
    fun episodeCardOptionsRemainSelectableInBothDirections() {
        val selected = mutableStateOf(MetaEpisodeCardStyle.List)
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                SettingsGroup(isTablet = false) {
                    Row {
                        for (style in MetaEpisodeCardStyle.entries) {
                            Box(Modifier.weight(1f)) {
                                MetaEpisodeCardStyleOption(style, selected.value == style, false) { selected.value = style }
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Horizontal").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithText("List").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithText("Horizontal").assertIsNotSelected()
    }

    @Test
    fun passiveRebufferDoesNotPaintABackingOverTheVideo() {
        val videoColor = Color(0xFFBD42AF)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(160.dp).background(videoColor)) {
                    PassiveRebufferIndicator()
                }
            }
        }
        val pixels = compose.onNodeWithTag("passive-rebuffer").captureToImage().toPixelMap()
        // Inside the old circle but outside the 40dp spinner.
        assertEquals(videoColor, pixels[pixels.width / 2, pixels.height / 20])
    }

    @Test
    fun sharedRebufferKeepsPositionWhileItsClickOwnershipChanges() {
        val controlsVisible = mutableStateOf(true)
        var clicks = 0
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(160.dp)) {
                    PassiveRebufferIndicator(
                        hitSize = 68.dp,
                        onTogglePlayback = if (controlsVisible.value) ({ clicks++ }) else null,
                    )
                }
            }
        }
        val indicator = compose.onNodeWithTag("passive-rebuffer")
        indicator.assertIsDisplayed().assertHasClickAction()
        val visibleBounds = indicator.fetchSemanticsNode().boundsInRoot
        indicator.performClick()
        compose.runOnIdle { controlsVisible.value = false }
        indicator.assertIsDisplayed().assertHasNoClickAction()
        assertEquals(visibleBounds, indicator.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { controlsVisible.value = true }
        indicator.assertIsDisplayed().assertHasClickAction()
        assertEquals(visibleBounds, indicator.fetchSemanticsNode().boundsInRoot)
        indicator.performClick()
        compose.runOnIdle { assertEquals(2, clicks) }
    }

    @Test
    fun settingsNavigationIconTileStaysNeutralAcrossThemesAndLayouts() {
        val theme = mutableStateOf(AppTheme.WHITE)
        val amoled = mutableStateOf(false)
        val tablet = mutableStateOf(false)
        val custom = mutableStateOf(CustomThemeColors.Default)
        var accent = Color.Unspecified
        val brand = Color(0xFFEF732C)
        var clicks = 0
        compose.setContent {
            NuvioTheme(appTheme = theme.value, amoled = amoled.value, customThemeColors = custom.value) {
                val currentAccent = MaterialTheme.nuvio.colors.accent
                SideEffect { accent = currentAccent }
                SettingsGroup(isTablet = tablet.value) {
                    SettingsNavigationRow("Vector", null, icon = Icons.Filled.PlayArrow,
                        isTablet = tablet.value, onClick = { clicks++ })
                    SettingsNavigationRow("Painter", null, iconPainter = ColorPainter(brand),
                        isTablet = tablet.value, onClick = { clicks++ })
                    SettingsNavigationRow("Disabled", null, icon = Icons.Filled.PlayArrow,
                        enabled = false, isTablet = tablet.value, onClick = { clicks++ })
                }
            }
        }
        fun near(expected: Color, actual: Color) {
            assertEquals(expected.red, actual.red, absoluteTolerance = 0.04f)
            assertEquals(expected.green, actual.green, absoluteTolerance = 0.04f)
            assertEquals(expected.blue, actual.blue, absoluteTolerance = 0.04f)
        }
        fun checkTiles(enhanced: Boolean) {
            val tiles = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("settings-navigation-icon"),
                useUnmergedTree = true)
            val vector = tiles[0].captureToImage().toPixelMap()
            val painter = tiles[1].captureToImage().toPixelMap()
            val neutral = Color(0xFF323236)
            for (pixels in listOf(vector, painter)) {
                near(neutral, pixels[pixels.width / 2, pixels.height / 10])
            }
            val glyph = vector[vector.width / 2, vector.height / 2]
            if (enhanced) {
                assertTrue(glyph.luminance() > neutral.luminance() + 0.3f, "Gradient glyph must stay readable")
            } else {
                near(accent, glyph)
            }
            near(brand, painter[painter.width / 2, painter.height / 2])
        }
        for (wide in listOf(false, true)) {
            for (black in listOf(false, true)) {
                for (preset in listOf(AppTheme.WHITE, AppTheme.OCEAN, AppTheme.JADE, AppTheme.MESSENGER, AppTheme.CUSTOM)) {
                    compose.runOnIdle {
                        tablet.value = wide
                        amoled.value = black
                        theme.value = preset
                        custom.value = CustomThemeColors.Default
                    }
                    checkTiles(preset == AppTheme.MESSENGER)
                }
            }
        }
        // Dark custom colors must not tint the tile. Glyph policy is deliberately unchanged.
        compose.runOnIdle { custom.value = CustomThemeColors.solid(0x101010) }
        checkTiles(false)
        compose.onNodeWithText("Vector").assertIsEnabled().performClick()
        compose.onNodeWithText("Painter").assertIsEnabled().performClick()
        compose.onNodeWithText("Disabled").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(2, clicks) }
    }

    @Test
    fun footerUsesCurrentExtraDisplayVersionWithoutUpstreamPrefix() {
        compose.setContent {
            NuvioTheme {
                LazyColumn { settingsFooterContent(isTablet = false) }
            }
        }
        compose.onNodeWithText("Nuvio UI Lab 04 r2").assertIsDisplayed()
        compose.onNodeWithText("Upstream", substring = true).assertDoesNotExist()
    }

    @Test
    fun equivalentInputsInSameCardRenderSameFillAndPageUsesOwnSurface() {
        var parent = Color.Unspecified
        var page = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val colors = MaterialTheme.nuvio.colors
                SideEffect {
                    parent = colors.surface
                    page = colors.background
                }
                Column(Modifier.background(colors.background)) {
                    NuvioSurfaceCard {
                        NuvioInputField("", {}, "", Modifier.testTag("cardInput"))
                        NuvioOutlinedTextField("", {}, Modifier.testTag("settingsInput"), colors = tonalSettingsInputColors())
                    }
                    NuvioInputField("", {}, "", Modifier.testTag("pageInput"))
                }
            }
        }
        fun center(tag: String): Color {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        val cardFill = center("cardInput")
        val settingsFill = center("settingsInput")
        assertTrue(kotlin.math.abs(cardFill.red - settingsFill.red) < 0.01f)
        assertTrue(kotlin.math.abs(cardFill.green - settingsFill.green) < 0.01f)
        assertTrue(kotlin.math.abs(cardFill.blue - settingsFill.blue) < 0.01f)
        assertTrue(choiceContrast(cardFill, parent) >= InputFillContrast - 0.03f)
        assertTrue(choiceContrast(center("pageInput"), page) >= InputFillContrast - 0.03f)
    }

    @Test
    fun bottomSheetDividerOptOutPreservesHeightAndDefaultPaint() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(200.dp).background(Color.Black)) {
                    Box(Modifier.testTag("visible-line")) { NuvioBottomSheetDivider() }
                    Box(Modifier.testTag("hidden-line")) { NuvioBottomSheetDivider(showLine = false) }
                }
            }
        }
        val visible = compose.onNodeWithTag("visible-line").captureToImage().toPixelMap()
        val hidden = compose.onNodeWithTag("hidden-line").captureToImage().toPixelMap()
        assertEquals(visible.height, hidden.height)
        assertEquals(visible.width, hidden.width)
        assertTrue(hidden.height > 0)
        assertEquals(Color.Black, hidden[hidden.width / 2, 0])
        assertNotEquals(Color.Black, visible[visible.width / 2, 0])
    }

    @Test
    fun appIconChoiceUsesSelectedWashWithoutChangingSelectionOrEnabledState() {
        val selected = mutableStateOf(false)
        val enabled = mutableStateOf(true)
        val theme = mutableStateOf(AppTheme.LAGOON)
        var clicks = 0
        compose.setContent {
            NuvioTheme(appTheme = theme.value) {
                AppIconChoice(
                    icon = AppIconOption.ORIGINAL,
                    selected = selected.value,
                    pending = false,
                    enabled = enabled.value,
                    onClick = { selected.value = !selected.value; clicks++ },
                    modifier = Modifier.width(180.dp).testTag("app-icon-choice"),
                )
            }
        }
        val choice = compose.onNodeWithTag("app-icon-choice")
        fun topFill(): Color {
            val pixels = choice.captureToImage().toPixelMap()
            return pixels[pixels.width / 2, 5]
        }
        for (preset in listOf(AppTheme.LAGOON, AppTheme.WHITE)) {
            compose.runOnIdle { theme.value = preset; selected.value = false }
            choice.assertIsNotSelected().assertIsEnabled()
            val inactive = topFill()
            val bounds = choice.fetchSemanticsNode().boundsInRoot
            choice.performClick().assertIsSelected()
            assertEquals(bounds, choice.fetchSemanticsNode().boundsInRoot)
            assertNotEquals(inactive, topFill())
            choice.performClick().assertIsNotSelected()
        }
        compose.runOnIdle { selected.value = true; enabled.value = false }
        choice.assertIsSelected().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(4, clicks) }
    }

    @Test
    fun singleEpisodePageOmitsEntireFooterAndKeepsSelection() {
        val episodes = (1..10).map { number ->
            MetaVideo("single-$number", "Episode $number", season = 1, episode = number)
        }
        val calls = mutableListOf<Pair<Int, String>>()
        compose.setContent {
            NuvioTheme {
                EpisodeNavigationJumpSheet(
                    episodesBySeason = mapOf(1 to episodes),
                    seasonPosters = emptyMap(),
                    seriesPoster = null,
                    seasons = listOf(1),
                    initialSeason = 1,
                    lastJumpBySeason = emptyMap(),
                    upNextSeason = 1,
                    upNextEpisode = 3,
                    watched = { false },
                    onSelect = { season, episode -> calls += season to episode.id },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Page 1 of 1").assertDoesNotExist()
        compose.onNodeWithText("Prev").assertDoesNotExist()
        compose.onNodeWithText("Next").assertDoesNotExist()
        compose.onNodeWithText("3").assertIsSelected().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(1 to "single-3"), calls) }
    }

    @Test
    fun settingsDividerDoesNotPaintAcrossItsGroup() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.width(200.dp).background(Color.Black).testTag("divider-fixture")) {
                    Box(Modifier.size(20.dp))
                    SettingsGroupDivider(isTablet = false)
                    Box(Modifier.size(20.dp))
                }
            }
        }
        val pixels = compose.onNodeWithTag("divider-fixture").captureToImage().toPixelMap()
        for (y in 0 until pixels.height) {
            assertEquals(Color.Black, pixels[pixels.width * 3 / 4, y])
        }
    }

    @Test
    fun radioDialogChoicesOnlyHighlightSelectedAndPreserveCheckboxStyle() {
        val selected = mutableStateOf(false)
        val clicks = mutableListOf<String>()
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                Column(Modifier.width(250.dp).background(Color.Black)) {
                    DialogOption("Radio fixture A", !selected.value, { selected.value = false }, Modifier.testTag("radio-a"))
                    DialogOption("Radio fixture B", selected.value, { selected.value = true; clicks += "B" }, Modifier.testTag("radio-b"))
                    DialogOption("Checkbox fixture", false, {}, Modifier.testTag("checkbox"), role = Role.Checkbox)
                }
            }
        }
        fun fill(tag: String): Color {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, 2]
        }
        assertEquals(Color.Black, fill("radio-b"))
        assertNotEquals(Color.Black, fill("radio-a"))
        assertNotEquals(Color.Black, fill("checkbox"))
        compose.onNodeWithText("Radio fixture B").performClick().assertIsSelected()
        assertEquals(Color.Black, fill("radio-a"))
        assertNotEquals(Color.Black, fill("radio-b"))
        compose.runOnIdle { assertEquals(listOf("B"), clicks) }
    }

    @Test
    fun continueWatchingSelectedCardUsesEpisodeCardFill() {
        val selected = mutableStateOf(true)
        var expected = Color.Unspecified
        var inactive = Color.Unspecified
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                val colors = MaterialTheme.nuvio.colors
                val unselected = MaterialTheme.colorScheme.surface
                SideEffect {
                    expected = com.nuvio.app.features.settings.episodeCardStyleFill(colors.surface, colors.accent, true)
                    inactive = unselected
                }
                Box(Modifier.width(180.dp).testTag("cw-style-fixture")) {
                    ContinueWatchingStyleOption(ContinueWatchingSectionStyle.Poster, selected.value, false) {
                        selected.value = !selected.value
                    }
                }
            }
        }
        fun assertFill(color: Color) {
            val pixels = compose.onNodeWithTag("cw-style-fixture").captureToImage().toPixelMap()
            val actual = pixels[pixels.width / 2, 3]
            assertTrue(kotlin.math.abs(actual.red - color.red) < 0.05f)
            assertTrue(kotlin.math.abs(actual.green - color.green) < 0.05f)
            assertTrue(kotlin.math.abs(actual.blue - color.blue) < 0.05f)
        }
        compose.waitForIdle()
        assertFill(expected)
        compose.onNodeWithText("Poster").performClick()
        assertFill(inactive)
    }

    @Test
    fun playerFilterAndSeasonChipsUseAccentGradientWhenSelected() {
        val selected = mutableStateOf(false)
        val clicks = mutableListOf<String>()
        compose.setContent {
            NuvioTheme(appTheme = AppTheme.MESSENGER) {
                Column(Modifier.background(Color.Black)) {
                    Box(Modifier.testTag("source-choice-fixture")) {
                        AddonFilterChip("Source fixture", selected.value, { selected.value = !selected.value; clicks += "source" })
                    }
                    Box(Modifier.testTag("season-choice-fixture")) {
                        EpisodeSeasonChip("Season fixture", selected.value) { selected.value = !selected.value; clicks += "season" }
                    }
                }
            }
        }
        fun difference(tag: String): Float {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            val a = pixels[pixels.width / 3, pixels.height / 6]
            val b = pixels[pixels.width * 2 / 3, pixels.height / 6]
            return kotlin.math.abs(a.red - b.red) + kotlin.math.abs(a.green - b.green) + kotlin.math.abs(a.blue - b.blue)
        }
        for (tag in listOf("source-choice-fixture", "season-choice-fixture")) {
            assertTrue(difference(tag) < 0.03f, "$tag inactive")
        }
        compose.onNodeWithText("Source fixture").performClick()
        for (tag in listOf("source-choice-fixture", "season-choice-fixture")) {
            assertTrue(difference(tag) > 0.03f, "$tag selected")
        }
        compose.onNodeWithText("Season fixture").performClick()
        compose.runOnIdle { assertEquals(listOf("source", "season"), clicks) }
    }

}
