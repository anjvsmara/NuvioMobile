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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.NuvioTokens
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
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.extra_episode_sort), style = MaterialTheme.typography.titleLarge)
            EpisodeNavigationSort.entries.forEach { option ->
                TextButton(onClick = {
                    if (!selecting) {
                        selecting = true
                        scope.launch { dismissNuvioBottomSheet(sheetState) { onSelect(option) } }
                    }
                }, enabled = !selecting, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(containerColor = if (option == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, contentColor = if (option == selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label(), modifier = Modifier.weight(1f), fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal)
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
    var selecting by remember { mutableStateOf(false) }
    var pageDirection by remember { mutableIntStateOf(1) }
    val selectEpisode: (MetaVideo) -> Unit = { episode ->
        if (!selecting) {
            selecting = true
            focusManager.clearFocus()
            scope.launch { dismissNuvioBottomSheet(sheetState) { onSelect(episode) } }
        }
    }
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.extra_episode_jump), style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(12.dp)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter(Char::isDigit).take(9) },
                    modifier = Modifier.weight(1f).height(56.dp),
                    enabled = !selecting,
                    singleLine = true,
                    shape = shape,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(selectEpisode) }),
                    placeholder = { Text(stringResource(Res.string.extra_episode_number), maxLines = 1) },
                )
                Button(onClick = { target?.let(selectEpisode) }, enabled = target != null && !selecting, modifier = Modifier.height(56.dp), shape = shape) {
                    Text(stringResource(Res.string.extra_episode_go))
                }
            }
            Text(stringResource(Res.string.extra_episode_jump_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ordered.drop(currentPage * EPISODE_NAV_PAGE_SIZE).take(EPISODE_NAV_PAGE_SIZE).chunked(5).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { episode ->
                                val seen = watched(episode)
                                val upNext = episode.episode == preferred
                                Surface(onClick = { selectEpisode(episode) }, enabled = !selecting, modifier = Modifier.weight(1f).height(42.dp), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant, border = BorderStroke(1.dp, if (upNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)) {
                                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text(episode.episode.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                        if (seen) Surface(Modifier.width(20.dp).height(2.dp), color = MaterialTheme.colorScheme.primary, shape = CircleShape) {}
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (visible.isEmpty()) "—" else "${visible.first().episode}–${visible.last().episode}", style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(Res.string.extra_episode_page, page + 1, pageCount), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { pageDirection = 1; page++ }, enabled = page + 1 < pageCount && !selecting) { Text(stringResource(Res.string.extra_episode_next)) }
            }
        }
    }
}

