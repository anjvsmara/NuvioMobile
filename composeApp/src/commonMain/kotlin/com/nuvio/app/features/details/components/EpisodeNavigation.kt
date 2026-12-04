package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.platform.LocalFocusManager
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
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watching.domain.isReleasedBy
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal const val EPISODE_NAV_PAGE_SIZE = 25
internal const val EPISODE_NAV_TOOLBAR_KEY = "extra-episode-toolbar"
internal const val EPISODE_NAV_ROW_PREFIX = "extra-episode-row-"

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

@Composable
internal fun EpisodeNavigationToolbar(
    seasonLabel: String,
    total: Int,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(seasonLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(Res.string.extra_episode_total, total), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onJump) {
                    EpisodeNavigationGlyph(description = stringResource(Res.string.settings_meta_episodes))
                }
            }
        }
    }
}

@Composable
private fun EpisodeNavigationGlyph(description: String) {
    val tint = MaterialTheme.colorScheme.onSurface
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
) {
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
    val visible = ordered.drop(page * EPISODE_NAV_PAGE_SIZE).take(EPISODE_NAV_PAGE_SIZE)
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.settings_meta_episodes),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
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
                        tint = if (searchExpanded) tokens.colors.accent else tokens.colors.textMuted,
                    )
                }
            }
            // Match the native Search field (NuvioInputField), with numeric IME actions.
            val inputShape = RoundedCornerShape(NuvioTokens.Radius.xl)
            if (seasons.size > 1) {
                EpisodeSeasonDropdown(
                    seasons = seasons,
                    selectedSeason = season,
                    enabled = !selecting,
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
                enter = fadeIn(tween(NuvioTokens.Motion.fastMillis)),
                exit = fadeOut(tween(NuvioTokens.Motion.fastMillis)),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter(Char::isDigit).take(9) },
                    modifier = Modifier.weight(1f).heightIn(min = NuvioTokens.Space.s56),
                    enabled = !selecting,
                    singleLine = true,
                    shape = inputShape,
                    placeholder = {
                        Text(
                            stringResource(Res.string.extra_episode_number),
                            color = tokens.colors.textMuted,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.colors.textPrimary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(selectEpisode) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.colors.borderFocus,
                        unfocusedBorderColor = tokens.colors.borderDefault,
                        focusedContainerColor = tokens.colors.surfaceCard,
                        unfocusedContainerColor = tokens.colors.surfaceCard,
                        cursorColor = tokens.colors.accent,
                    ),
                )
                Button(
                    onClick = { target?.let(selectEpisode) },
                    enabled = target != null && !selecting,
                    modifier = Modifier.height(NuvioTokens.Space.s56),
                    shape = inputShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.colors.accent,
                        contentColor = tokens.colors.onAccent,
                        disabledContainerColor = tokens.colors.overlayHover,
                        disabledContentColor = tokens.colors.textDisabled,
                    ),
                ) {
                    Text(stringResource(Res.string.extra_episode_go))
                }
            }
            }
            AnimatedContent(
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
                                        if (artwork != null) {
                                            AsyncImage(
                                                model = artwork,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                                    .then(if (unaired) Modifier.blur(8.dp) else Modifier),
                                            )
                                            if (unaired) {
                                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
                                            }
                                            Box(
                                                Modifier.fillMaxSize().background(
                                                    Brush.verticalGradient(
                                                        0f to Color.Black.copy(alpha = 0.65f),
                                                        0.55f to Color.Transparent,
                                                    )
                                                )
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
                                                unaired && artwork != null -> Color.White.copy(alpha = 0.78f)
                                                unaired -> tokens.colors.textMuted
                                                activeSelection -> tokens.colors.onAccent
                                                artwork != null -> Color.White
                                                else -> tokens.colors.textPrimary
                                            },
                                            modifier = Modifier.align(Alignment.TopStart)
                                                .padding(NuvioTokens.Space.s4)
                                                .then(
                                                    if (activeSelection) Modifier.clip(RoundedCornerShape(50)).background(tokens.colors.accent)
                                                    else Modifier
                                                )
                                                .padding(horizontal = if (activeSelection) NuvioTokens.Space.s5 else NuvioTokens.Space.s2),
                                            maxLines = 1,
                                        )
                                        if (seen) {
                                            Box(
                                                Modifier.align(Alignment.BottomEnd)
                                                    .padding(NuvioTokens.Space.s3)
                                                    .clip(RoundedCornerShape(NuvioTokens.Radius.sm))
                                                    .background(Color.Black.copy(alpha = 0.65f))
                                                    .padding(NuvioTokens.Space.s4)
                                                    .size(NuvioTokens.Space.s4)
                                                    .clip(CircleShape)
                                                    .background(tokens.colors.accent)
                                            )
                                        }
                                        if (highlighted) {
                                            Box(
                                                Modifier.matchParentSize()
                                                    .border(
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    TextButton(onClick = { pageDirection = -1; page-- }, enabled = page > 0 && !selecting, contentPadding = PaddingValues(horizontal = NuvioTokens.Space.s4)) { Text(stringResource(Res.string.extra_episode_prev)) }
                }
                val range = if (visible.isEmpty()) "—" else "${visible.first().episode}–${visible.last().episode}"
                val pageLabel = stringResource(Res.string.extra_episode_page, page + 1, pageCount)
                Text(
                    "$range · $pageLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(2.6f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    TextButton(onClick = { pageDirection = 1; page++ }, enabled = page + 1 < pageCount && !selecting, contentPadding = PaddingValues(horizontal = NuvioTokens.Space.s4)) { Text(stringResource(Res.string.extra_episode_next)) }
                }
            }
        }
    }
}


@Composable
private fun EpisodeSeasonDropdown(
    seasons: List<Int>,
    selectedSeason: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val density = LocalDensity.current
    val shape = RoundedCornerShape(NuvioTokens.Radius.xl)
    var expanded by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    val labels = seasons.associateWith { season ->
        if (season == 0) stringResource(Res.string.episodes_specials)
        else stringResource(Res.string.episodes_season, season)
    }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .onSizeChanged { widthPx = it.width }
                .heightIn(min = 44.dp)
                .clip(shape)
                .background(tokens.colors.surfaceCard)
                .border(1.dp, if (expanded) tokens.colors.borderFocus else tokens.colors.borderDefault, shape)
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                labels[selectedSeason].orEmpty(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = tokens.colors.textMuted)
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(with(density) { widthPx.toDp() })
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
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.colors.accent, modifier = Modifier.size(tokens.icons.md))
                        }
                    },
                )
            }
        }
    }
}
