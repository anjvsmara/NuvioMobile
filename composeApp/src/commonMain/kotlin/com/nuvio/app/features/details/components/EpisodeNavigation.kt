package com.nuvio.app.features.details.components

import com.nuvio.app.core.ui.NavigationGlassBlurRadius
import com.nuvio.app.core.ui.UnairedEpisodeFrost
import com.nuvio.app.core.ui.NuvioAccentText
import com.nuvio.app.core.ui.accentBorder
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nuvio.app.core.ui.NuvioWatchedBadge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.nuvio.app.core.poster.ExtraPosterImage
import com.nuvio.app.core.poster.ExtraPosterSurface
import com.nuvio.app.core.poster.extraPosterArtwork
import com.nuvio.app.core.poster.resolveExtraPosterUrl
import com.nuvio.app.core.poster.rememberExtraPosterPreference
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.watching.domain.isReleasedBy
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.accentBackground
import com.nuvio.app.core.ui.accentGlyph

internal const val EPISODE_NAV_PAGE_SIZE = 25
internal const val EPISODE_NAV_TOOLBAR_KEY = "extra-episode-toolbar"
internal const val EPISODE_NAV_ROW_PREFIX = "extra-episode-row-"

internal data class HorizontalEpisodeJump(val requestId: Long, val season: Int, val video: MetaVideo) {
    fun indexIn(episodes: List<MetaVideo>): Int = episodes.indexOfFirst {
        it.id == video.id && it.season == video.season && it.episode == video.episode
    }
}

internal class HorizontalEpisodeNavigation(
    val selectedSeason: Int?,
    val onSeasonSelect: (Int) -> Unit,
    val jump: HorizontalEpisodeJump?,
    val onJumpHandled: (HorizontalEpisodeJump) -> Unit,
    val toolbar: @Composable () -> Unit,
)

internal fun episodeNavigationRowKeys(episodes: List<MetaVideo>): List<String> {
    val occurrences = mutableMapOf<String, Int>()
    return episodes.map { episode ->
        val base = "$EPISODE_NAV_ROW_PREFIX${episode.season}:${episode.episode}:${episode.id}"
        val occurrence = occurrences[base] ?: 0
        occurrences[base] = occurrence + 1
        "$base#$occurrence"
    }
}

internal enum class EpisodeNavigationSort { FIRST, LAST, RATING, AIRED, UNWATCHED }

internal fun sortNavigationEpisodes(
    episodes: List<MetaVideo>,
    sort: EpisodeNavigationSort,
    ratings: Map<Pair<Int, Int>, Double>,
    watched: (MetaVideo) -> Boolean,
    today: String,
): List<MetaVideo> {
    val chronological = compareBy<MetaVideo> { it.episode ?: Int.MAX_VALUE }
    fun rating(video: MetaVideo): Double? =
        (video.season?.let { s -> video.episode?.let { e -> ratings[s to e] } } ?: video.rating)
            ?.takeIf { it.isFinite() && it > 0.0 }
    fun aired(video: MetaVideo): String? = video.released?.take(10)
        ?.takeIf { it.length == 10 && it[4] == '-' && it[7] == '-' && it <= today }
    return when (sort) {
        EpisodeNavigationSort.FIRST -> episodes.sortedWith(chronological)
        EpisodeNavigationSort.LAST -> episodes.sortedWith(compareByDescending<MetaVideo> { it.episode ?: Int.MIN_VALUE })
        EpisodeNavigationSort.RATING -> episodes.sortedWith(compareByDescending<MetaVideo> { rating(it) ?: Double.NEGATIVE_INFINITY }.then(chronological))
        EpisodeNavigationSort.AIRED -> episodes.sortedWith(compareByDescending<MetaVideo> { aired(it).orEmpty() }.then(chronological))
        EpisodeNavigationSort.UNWATCHED -> episodes.sortedWith(compareBy<MetaVideo> { watched(it) }.then(chronological))
    }
}

internal fun episodeNavigationPage(episodes: List<MetaVideo>, preferred: Int?): Int =
    episodes.indexOfFirst { it.episode == preferred && preferred != null }.coerceAtLeast(0) / EPISODE_NAV_PAGE_SIZE

internal fun episodeToolbarContainerColor(
    mode: MetaScreenBackgroundMode,
    background: Color,
    surface: Color,
    dominant: Color,
    primaryText: Color,
    secondaryText: Color,
    pinned: Boolean = true,
): Color {
    // Inline controls reveal the page backdrop; pinned controls cover the rows.
    if (!pinned && mode != MetaScreenBackgroundMode.Normal) return Color.Transparent
    val candidate = when (mode) {
        MetaScreenBackgroundMode.Normal -> background
        MetaScreenBackgroundMode.Cinematic -> surface
        MetaScreenBackgroundMode.DominantColor -> dominant
    }.compositeOver(background)
    // Dominant mode must match the page; adjust the foreground instead of replacing its backdrop.
    if (mode == MetaScreenBackgroundMode.DominantColor) return candidate
    return if (episodeToolbarContrast(primaryText, candidate) >= 4.5f &&
        episodeToolbarContrast(secondaryText, candidate) >= 4.5f) candidate else background
}

private fun episodeToolbarContrast(text: Color, background: Color): Float {
    val textLightness = text.compositeOver(background).luminance()
    val surfaceLightness = background.luminance()
    return (maxOf(textLightness, surfaceLightness) + 0.05f) /
        (minOf(textLightness, surfaceLightness) + 0.05f)
}

internal fun episodeToolbarForegroundColor(
    mode: MetaScreenBackgroundMode,
    background: Color,
    dominant: Color,
    preferred: Color,
): Color {
    if (mode != MetaScreenBackgroundMode.DominantColor) return preferred
    val backdrop = dominant.compositeOver(background)
    if (episodeToolbarContrast(preferred, backdrop) >= 4.5f) return preferred
    return if (episodeToolbarContrast(Color.Black, backdrop) >=
        episodeToolbarContrast(Color.White, backdrop)) Color.Black else Color.White
}

@Composable
internal fun EpisodeNavigationToolbar(
    seasonLabel: String,
    total: Int,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.background,
    primaryText: Color = MaterialTheme.colorScheme.onSurface,
    secondaryText: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(modifier = modifier.fillMaxWidth(), color = containerColor, contentColor = primaryText) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(seasonLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(Res.string.extra_episode_total, total), style = MaterialTheme.typography.labelMedium, color = secondaryText)
                }
                IconButton(onClick = onJump) {
                    EpisodeNavigationGlyph(description = stringResource(Res.string.settings_meta_episodes), tint = primaryText)
                }
            }
        }
    }
}

@Composable
private fun EpisodeNavigationGlyph(description: String, tint: Color) {
    Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
        val u = size.minDimension / 24f
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, point(x1, y1), point(x2, y2), strokeWidth = 2f * u, cap = StrokeCap.Round)
        for (y in listOf(5f, 12f, 19f)) {
            line(10f, y, 21f, y)
            drawCircle(tint, 1.5f * u, point(4f, y))
        }
    }
}

private val UnairedArtworkFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.72f) })
private val ReleasedArtworkScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.65f),
    0.55f to Color.Transparent,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeNavigationJumpSheet(
    episodesBySeason: Map<Int, List<MetaVideo>>,
    seasonPosters: Map<Int, String>,
    seriesPoster: String?,
    seasons: List<Int>,
    initialSeason: Int,
    lastJumpBySeason: Map<Int, Int>,
    upNextSeason: Int?,
    upNextEpisode: Int?,
    watched: (MetaVideo) -> Boolean,
    onSelect: (Int, MetaVideo) -> Unit,
    onDismiss: () -> Unit,
    seriesId: String? = null,
    seriesType: String? = null,
) {
    val posterPreference = rememberExtraPosterPreference()
    val pattern = posterPreference?.patternFor(ExtraPosterSurface.JUMP)
    val customPoster = remember(pattern, seriesId, seriesType) {
        resolveExtraPosterUrl(pattern, seriesId, seriesType, "poster")
    }
    val todayIsoDate = CurrentDateProvider.todayIsoDate()
    var season by remember { mutableIntStateOf(initialSeason) }
    val episodes = episodesBySeason[season].orEmpty()
    val ordered = remember(episodes) { episodes.filter { it.episode != null }.sortedBy { it.episode } }
    val preferred = lastJumpBySeason[season]?.takeIf { n -> ordered.any { it.episode == n } }
        ?: upNextEpisode?.takeIf { season == upNextSeason && ordered.any { video -> video.episode == it } }
        ?: ordered.firstOrNull()?.episode
    val pageCount = ((ordered.size + EPISODE_NAV_PAGE_SIZE - 1) / EPISODE_NAV_PAGE_SIZE).coerceAtLeast(1)
    var page by remember(season, ordered, preferred) { mutableIntStateOf(episodeNavigationPage(ordered, preferred)) }
    var input by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val target = input.toIntOrNull()?.let { n -> ordered.firstOrNull { it.episode == n } }
    val targetAvailable = target?.let { isReleasedBy(todayIsoDate = todayIsoDate, releasedDate = it.released, available = it.available) } == true
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var selecting by remember { mutableStateOf(false) }
    var pageDirection by remember { mutableIntStateOf(1) }
    val selectEpisode: (MetaVideo) -> Unit = { episode ->
        if (!selecting) {
            selecting = true
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
            // Scroll behind the outgoing sheet rather than waiting for it to disappear.
            onSelect(season, episode)
            scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) }
        }
    }
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,

    ) {
        val tokens = MaterialTheme.nuvio
        val upNextLabel = stringResource(Res.string.settings_playback_page_up_next)
        val watchedLabel = stringResource(Res.string.episodes_cd_watched)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.sheetPadding)
                .padding(vertical = NuvioTokens.Space.s16),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().testTag("extra-episode-jump-header")) {
                val hasSeasons = seasons.size > 1
                // Keep the title and the trailing icon anchored, even on compact devices.
                val normalWidth = (maxWidth - 156.dp).coerceIn(48.dp, 108.dp)
                val compactWidth = ((maxWidth - 164.dp) / 2).coerceIn(44.dp, 64.dp)
                val seasonWidth by animateDpAsState(
                    targetValue = if (searchExpanded) compactWidth else normalWidth,
                    animationSpec = tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard),
                    label = "episode-season-width",
                )
                val fieldWidth = if (hasSeasons) compactWidth else normalWidth
                Row(
                    Modifier.fillMaxWidth().heightIn(min = NuvioTokens.Space.s48),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.settings_meta_episodes),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasSeasons) {
                        EpisodeSeasonDropdown(
                            seasons = seasons,
                            selectedSeason = season,
                            enabled = !selecting,
                            compact = searchExpanded,
                            modifier = Modifier.width(seasonWidth),
                            onSelect = { selected ->
                                if (season != selected) {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    input = ""
                                    pageDirection = 1
                                    season = selected
                                }
                            },
                        )
                    }
                    AnimatedVisibility(
                        visible = searchExpanded,
                        enter = expandHorizontally(
                            animationSpec = tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard),
                            expandFrom = Alignment.End,
                        ) + fadeIn(tween(NuvioTokens.Motion.fastMillis)),
                        exit = shrinkHorizontally(
                            animationSpec = tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard),
                            shrinkTowards = Alignment.End,
                        ) + fadeOut(tween(NuvioTokens.Motion.fastMillis)),
                    ) {
                        val focusRequester = remember { FocusRequester() }
                        val shape = RoundedCornerShape(NuvioTokens.Radius.md)
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it.filter(Char::isDigit).take(9) },
                            modifier = Modifier.width(fieldWidth).height(NuvioTokens.Space.s36)
                                .focusRequester(focusRequester),
                            enabled = !selecting && searchExpanded,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (input.isNotEmpty() && !targetAvailable) lerp(tokens.colors.textPrimary, tokens.colors.surfaceSheet, 0.57f) else tokens.colors.textPrimary,
                            ),
                            cursorBrush = SolidColor(tokens.colors.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { target?.let(selectEpisode) }),
                            decorationBox = { innerTextField ->
                                Box(
                                    Modifier.fillMaxSize().clip(shape)
                                        .background(lerp(tokens.colors.surfaceSheet, tokens.colors.textPrimary, 0.07f))
                                        .padding(horizontal = NuvioTokens.Space.s8),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (input.isEmpty()) {
                                        Text("EP", style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted, maxLines = 1)
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        LaunchedEffect(Unit) {
                            if (searchExpanded) {
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            }
                        }
                    }
                    IconButton(
                        modifier = Modifier.size(NuvioTokens.Space.s48),
                        enabled = !selecting,
                        onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) {
                                input = ""
                                focusManager.clearFocus(force = true)
                                keyboardController?.hide()
                            }
                        },
                    ) {
                        Icon(
                            if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(if (searchExpanded) Res.string.action_close else Res.string.compose_nav_search),
                            tint = tokens.colors.textMuted,
                        )
                    }
                }
            }
            AnimatedContent(
                // Extra: lift only the grid within the existing measured sheet.
                modifier = Modifier.offset(y = -NuvioTokens.Space.s4).testTag("extra-episode-jump-grid"),
                targetState = season to page,
                transitionSpec = {
                    val duration = NuvioTokens.Motion.fastMillis
                    val direction = pageDirection
                    (slideInHorizontally(tween(duration, easing = NuvioTokens.Motion.standard)) { direction * it / 4 } + fadeIn(tween(duration))) togetherWith
                        (slideOutHorizontally(tween(duration, easing = NuvioTokens.Motion.standard)) { -direction * it / 4 } + fadeOut(tween(duration)))
                },
                label = "episode-page",
            ) { (shownSeason, currentPage) ->
                val shownEpisodes = episodesBySeason[shownSeason].orEmpty().filter { it.episode != null }.sortedBy { it.episode }
                val shownPreferred = lastJumpBySeason[shownSeason]?.takeIf { n -> shownEpisodes.any { it.episode == n } }
                    ?: upNextEpisode?.takeIf { shownSeason == upNextSeason && shownEpisodes.any { video -> video.episode == it } }
                    ?: shownEpisodes.firstOrNull()?.episode
                val poster = seasonPosters[shownSeason]?.takeIf { it.isNotBlank() }
                    ?: shownEpisodes.firstNotNullOfOrNull { it.seasonPoster?.takeIf(String::isNotBlank) }
                    ?: seriesPoster?.takeIf { it.isNotBlank() }
                val custom = remember(customPoster, poster) { extraPosterArtwork(customPoster, poster) }
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
                    shownEpisodes.drop(currentPage * EPISODE_NAV_PAGE_SIZE).take(EPISODE_NAV_PAGE_SIZE).chunked(5).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
                            row.forEach { episode ->
                                val unaired = !isReleasedBy(todayIsoDate = todayIsoDate, releasedDate = episode.released, available = episode.available)
                                val seen = watched(episode)
                                val highlighted = episode.episode == shownPreferred
                                val upNext = highlighted && lastJumpBySeason[shownSeason] == null &&
                                    shownSeason == upNextSeason && episode.episode == upNextEpisode
                                val status = listOfNotNull(upNextLabel.takeIf { upNext }, watchedLabel.takeIf { seen }).joinToString(", ")
                                val activeSelection = highlighted && !unaired
                                val shape = RoundedCornerShape(10.dp)
                                val artwork = poster
                                Surface(
                                    onClick = { selectEpisode(episode) },
                                    enabled = !selecting && shownSeason == season,
                                    modifier = Modifier.weight(1f).aspectRatio(0.72f)
                                        .semantics {
                                            selected = highlighted
                                            if (status.isNotEmpty()) stateDescription = status
                                        },
                                    shape = shape,
                                    color = tokens.colors.surfaceCard,
                                    contentColor = tokens.colors.textPrimary,
                                ) {
                                    Box(Modifier.fillMaxSize()) {
                                        if (artwork != null || custom != null) {
                                            val filter = if (unaired) UnairedArtworkFilter else null
                                            val artworkModifier = Modifier.fillMaxSize()
                                                .then(if (unaired) Modifier.blur(NavigationGlassBlurRadius) else Modifier)
                                            if (custom != null && posterPreference != null) {
                                                ExtraPosterImage(posterPreference, custom, artworkModifier, filter)
                                            } else if (artwork != null) {
                                                AsyncImage(
                                                    model = artwork,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    colorFilter = filter,
                                                    modifier = artworkModifier,
                                                )
                                            }
                                            Box(
                                                Modifier.fillMaxSize().background(
                                                    if (unaired) UnairedEpisodeFrost else ReleasedArtworkScrim,
                                                ),
                                            )
                                        }
                                        Text(
                                            text = episode.episode.toString(),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = when {
                                                unaired -> FontWeight.Normal
                                                activeSelection -> FontWeight.Bold
                                                else -> FontWeight.SemiBold
                                            },
                                            color = when {
                                                unaired && (artwork != null || custom != null) -> Color.White
                                                unaired -> tokens.colors.textMuted
                                                activeSelection -> tokens.colors.onAccent
                                                artwork != null -> Color.White
                                                else -> tokens.colors.textPrimary
                                            },
                                            modifier = Modifier.align(Alignment.TopStart)
                                                .padding(NuvioTokens.Space.s4)
                                                .then(
                                                    if (activeSelection) Modifier.clip(RoundedCornerShape(50)).accentBackground(tokens.colors.accent)
                                                    else Modifier
                                                )
                                                .padding(horizontal = if (activeSelection) NuvioTokens.Space.s5 else NuvioTokens.Space.s2),
                                            maxLines = 1,
                                        )
                                        if (seen) {
                                            NuvioWatchedBadge(
                                                modifier = Modifier.align(Alignment.BottomEnd)
                                                    .padding(NuvioTokens.Space.s3),
                                                badgeSize = 16.dp,
                                                iconSize = 10.dp,
                                                // The tile already announces its watched status.
                                                announce = false,
                                            )
                                        }
                                        if (highlighted) {
                                            Box(
                                                Modifier.matchParentSize()
                                                    .accentBorder(
                                                        NuvioTokens.Border.medium,
                                                        if (unaired) tokens.colors.accent.copy(alpha = tokens.opacity.muted) else tokens.colors.accent,
                                                        shape,
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (pageCount > 1) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        EpisodePageButton(
                            label = stringResource(Res.string.extra_episode_prev),
                            enabled = page > 0 && !selecting,
                            onClick = { pageDirection = -1; page-- },
                        )
                    }
                    Text(
                        stringResource(Res.string.extra_episode_page, page + 1, pageCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(2.6f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        EpisodePageButton(
                            label = stringResource(Res.string.extra_episode_next),
                            enabled = page + 1 < pageCount && !selecting,
                            onClick = { pageDirection = 1; page++ },
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun EpisodePageButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val background = lerp(tokens.colors.surfaceSheet, tokens.colors.textPrimary, 0.07f)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.width(68.dp).height(NuvioTokens.Space.s36),
        shape = RoundedCornerShape(NuvioTokens.Radius.md),
        contentPadding = PaddingValues(horizontal = NuvioTokens.Space.s4),
        colors = ButtonDefaults.textButtonColors(
            containerColor = background,
            contentColor = tokens.colors.accent,
            disabledContainerColor = background,
            disabledContentColor = tokens.colors.textDisabled,
        ),
    ) {
        NuvioAccentText(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, active = enabled)
    }
}

@Composable
private fun EpisodeSeasonDropdown(
    seasons: List<Int>,
    selectedSeason: Int,
    enabled: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val density = LocalDensity.current
    val shape = RoundedCornerShape(NuvioTokens.Radius.md)
    var expanded by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    val labels = seasons.associateWith { season ->
        if (season == 0) stringResource(Res.string.episodes_specials)
        else stringResource(Res.string.episodes_season, season)
    }
    Box(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .onSizeChanged { widthPx = it.width }
                .height(NuvioTokens.Space.s36)
                .clip(shape)
                .background(lerp(tokens.colors.surfaceSheet, tokens.colors.textPrimary, 0.07f))
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = if (compact) NuvioTokens.Space.s4 else NuvioTokens.Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (compact) "S$selectedSeason" else labels[selectedSeason].orEmpty(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = tokens.colors.textMuted, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(maxOf(168.dp, with(density) { widthPx.toDp() }))
                .heightIn(max = 280.dp),
            shape = shape,
            containerColor = tokens.colors.surfaceCard,
        ) {
            seasons.forEach { season ->
                NuvioBottomSheetActionRow(
                    title = labels[season].orEmpty(),
                    selected = season == selectedSeason,
                    onClick = {
                        expanded = false
                        onSelect(season)
                    },
                    trailingContent = {
                        if (season == selectedSeason) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.colors.accent, modifier = Modifier.size(tokens.icons.md).accentGlyph())
                        }
                    },
                )
            }
        }
    }
}
