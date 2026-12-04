package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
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
internal fun EpisodeNavigationSort.label(): String = stringResource(when (this) {
    EpisodeNavigationSort.FIRST -> Res.string.extra_episode_first
    EpisodeNavigationSort.LAST -> Res.string.extra_episode_last
    EpisodeNavigationSort.RATING -> Res.string.extra_episode_rating
    EpisodeNavigationSort.AIRED -> Res.string.extra_episode_aired
    EpisodeNavigationSort.UNWATCHED -> Res.string.extra_episode_unwatched
})

@Composable
internal fun EpisodeNavigationToolbar(
    seasonLabel: String,
    total: Int,
    onJump: () -> Unit,
    onSort: () -> Unit,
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
                    EpisodeNavigationGlyph(sort = false, description = stringResource(Res.string.extra_episode_jump))
                }
                IconButton(onClick = onSort) {
                    EpisodeNavigationGlyph(sort = true, description = stringResource(Res.string.extra_episode_sort))
                }
            }
        }
    }
}

@Composable
private fun EpisodeNavigationGlyph(sort: Boolean, description: String) {
    val tint = LocalContentColor.current
    Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
        val u = size.minDimension / 24f
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, point(x1, y1), point(x2, y2), strokeWidth = 2f * u, cap = StrokeCap.Round)
        for (y in listOf(5f, 12f, 19f)) {
            line(10f, y, 21f, y)
            if (!sort) drawCircle(tint, 1.5f * u, point(4f, y))
        }
        if (sort) {
            line(4f, 19f, 4f, 5f)
            line(1f, 8f, 4f, 5f)
            line(4f, 5f, 7f, 8f)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeNavigationSortSheet(selected: EpisodeNavigationSort, onSelect: (EpisodeNavigationSort) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var selecting by remember { mutableStateOf(false) }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val tokens = MaterialTheme.nuvio
        Column(
            Modifier.fillMaxWidth().padding(horizontal = tokens.spacing.sheetPadding)
                .padding(top = NuvioTokens.Space.s12, bottom = NuvioTokens.Space.s20),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
        ) {
            Text(stringResource(Res.string.extra_episode_sort), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(NuvioTokens.Space.s4))
            EpisodeNavigationSort.entries.forEach { option ->
                TextButton(onClick = {
                    if (!selecting) {
                        selecting = true
                        scope.launch { dismissNuvioBottomSheet(sheetState) { onSelect(option) } }
                    }
                },
                    enabled = !selecting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = NuvioTokens.Space.s48),
                    shape = tokens.shapes.chip,
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (option == selected) tokens.colors.overlaySelected else Color.Transparent,
                        contentColor = tokens.colors.textPrimary,
                    ),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label(), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal)
                        if (option == selected) Text("✓")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeNavigationJumpSheet(
    episodes: List<MetaVideo>,
    preferred: Int?,
    watched: (MetaVideo) -> Boolean,
    onSelect: (MetaVideo) -> Unit,
    onDismiss: () -> Unit,
) {
    val ordered = remember(episodes) { episodes.filter { it.episode != null }.sortedBy { it.episode } }
    val pageCount = ((ordered.size + EPISODE_NAV_PAGE_SIZE - 1) / EPISODE_NAV_PAGE_SIZE).coerceAtLeast(1)
    var page by remember(ordered, preferred) { mutableIntStateOf(episodeNavigationPage(ordered, preferred)) }
    var input by remember { mutableStateOf("") }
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
            onSelect(episode)
            scope.launch { dismissNuvioBottomSheet(sheetState, onDismiss) }
        }
    }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val tokens = MaterialTheme.nuvio
        val upNextLabel = stringResource(Res.string.settings_playback_page_up_next)
        val watchedLabel = stringResource(Res.string.episodes_cd_watched)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.sheetPadding)
                .padding(top = NuvioTokens.Space.s12, bottom = NuvioTokens.Space.s20),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        ) {
            Text(stringResource(Res.string.extra_episode_jump), style = MaterialTheme.typography.titleLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s16),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                    Surface(
                        modifier = Modifier.size(NuvioTokens.Space.s12),
                        shape = tokens.shapes.compactCard,
                        color = tokens.colors.focusBackground,
                        border = BorderStroke(tokens.borders.hairline, tokens.colors.borderSelected),
                    ) {}
                    Text(upNextLabel, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                    Surface(Modifier.size(NuvioTokens.Space.s5), color = tokens.colors.accent, shape = CircleShape) {}
                    Text(watchedLabel, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = tokens.colors.surfaceCard,
                shape = tokens.shapes.chip,
            ) {
                Row(
                    Modifier.padding(NuvioTokens.Space.s4).heightIn(min = NuvioTokens.Space.s48),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.filter(Char::isDigit).take(9) },
                        modifier = Modifier.weight(1f).padding(horizontal = NuvioTokens.Space.s14),
                        enabled = !selecting,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = tokens.colors.textPrimary),
                        cursorBrush = SolidColor(tokens.colors.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { target?.let(selectEpisode) }),
                        decorationBox = { innerTextField ->
                            Box(Modifier.fillMaxWidth().heightIn(min = NuvioTokens.Space.s48), contentAlignment = Alignment.CenterStart) {
                                if (input.isEmpty()) Text(
                                    stringResource(Res.string.extra_episode_number),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.colors.textMuted,
                                    maxLines = 1,
                                )
                                innerTextField()
                            }
                        },
                    )
                    Button(
                        onClick = { target?.let(selectEpisode) },
                        enabled = target != null && !selecting,
                        modifier = Modifier.height(NuvioTokens.Space.s48),
                        shape = tokens.shapes.chip,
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
                targetState = page,
                transitionSpec = {
                    val duration = NuvioTokens.Motion.fastMillis
                    val direction = pageDirection
                    (slideInHorizontally(tween(duration, easing = NuvioTokens.Motion.standard)) { direction * it / 4 } + fadeIn(tween(duration))) togetherWith
                        (slideOutHorizontally(tween(duration, easing = NuvioTokens.Motion.standard)) { -direction * it / 4 } + fadeOut(tween(duration)))
                },
                label = "episode-page",
            ) { currentPage ->
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
                    ordered.drop(currentPage * EPISODE_NAV_PAGE_SIZE).take(EPISODE_NAV_PAGE_SIZE).chunked(5).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
                            row.forEach { episode ->
                                val seen = watched(episode)
                                val upNext = episode.episode == preferred
                                val status = listOfNotNull(upNextLabel.takeIf { upNext }, watchedLabel.takeIf { seen }).joinToString(", ")
                                Surface(
                                    onClick = { selectEpisode(episode) },
                                    enabled = !selecting,
                                    modifier = Modifier.weight(1f).height(NuvioTokens.Space.s48)
                                        .semantics { if (status.isNotEmpty()) stateDescription = status },
                                    shape = tokens.shapes.compactCard,
                                    color = if (upNext) tokens.colors.focusBackground else tokens.colors.surfaceCard,
                                    contentColor = tokens.colors.textPrimary,
                                    border = if (upNext) BorderStroke(tokens.borders.hairline, tokens.colors.borderSelected) else null,
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            episode.episode.toString(),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (seen && !upNext) tokens.colors.textSecondary else tokens.colors.textPrimary,
                                            maxLines = 1,
                                        )
                                        if (seen) {
                                            Surface(
                                                Modifier.align(Alignment.BottomCenter)
                                                    .padding(bottom = NuvioTokens.Space.s5)
                                                    .size(NuvioTokens.Space.s4),
                                                color = tokens.colors.accent,
                                                shape = CircleShape,
                                            ) {}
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
                TextButton(onClick = { pageDirection = -1; page-- }, enabled = page > 0 && !selecting) { Text(stringResource(Res.string.extra_episode_prev)) }
                val range = if (visible.isEmpty()) "—" else "${visible.first().episode}–${visible.last().episode}"
                val pageLabel = stringResource(Res.string.extra_episode_page, page + 1, pageCount)
                Text(
                    "$range · $pageLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                TextButton(onClick = { pageDirection = 1; page++ }, enabled = page + 1 < pageCount && !selecting) { Text(stringResource(Res.string.extra_episode_next)) }
            }
        }
    }
}

