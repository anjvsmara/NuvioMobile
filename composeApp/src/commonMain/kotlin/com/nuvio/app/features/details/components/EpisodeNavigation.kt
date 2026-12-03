package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaVideo
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal const val EPISODE_NAV_PAGE_SIZE = 25
internal const val EPISODE_NAV_TOOLBAR_KEY = "extra-episode-toolbar"
internal const val EPISODE_NAV_ROW_PREFIX = "extra-episode-row-"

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

internal fun filterNavigationEpisodes(episodes: List<MetaVideo>, query: String): List<MetaVideo> {
    val q = query.trim()
    if (q.isEmpty()) return episodes
    val number = q.toIntOrNull()
    return episodes.filter { video ->
        if (number != null) video.episode == number
        else video.title.contains(q, ignoreCase = true) || video.overview?.contains(q, ignoreCase = true) == true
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
    query: String,
    onQueryChange: (String) -> Unit,
    count: Int,
    total: Int,
    sort: EpisodeNavigationSort,
    compact: Boolean,
    onExpandSearch: () -> Unit,
    onJump: () -> Unit,
    onSort: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            targetState = compact,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "episode_toolbar",
        ) { collapsed ->
            Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (collapsed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(seasonLabel, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(Res.string.extra_episode_count, count, total), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onExpandSearch) { Icon(Icons.Default.Search, stringResource(Res.string.extra_episode_search)) }
                        IconButton(onClick = onJump) { Icon(Icons.Default.List, stringResource(Res.string.extra_episode_jump)) }
                        IconButton(onClick = onSort) { Icon(Icons.Default.Sort, stringResource(Res.string.extra_episode_sort)) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = query, onValueChange = onQueryChange,
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            placeholder = { Text(stringResource(Res.string.extra_episode_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, stringResource(Res.string.extra_episode_clear)) } }) else null,
                            shape = RoundedCornerShape(14.dp),
                        )
                        OutlinedButton(onClick = onJump, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(stringResource(Res.string.extra_episode_go_to)) }
                        OutlinedButton(onClick = onSort, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(stringResource(Res.string.extra_episode_sort_short)) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(Res.string.extra_episode_count, count, total), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(sort.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeNavigationSortSheet(selected: EpisodeNavigationSort, onSelect: (EpisodeNavigationSort) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.extra_episode_sort), style = MaterialTheme.typography.titleLarge)
            EpisodeNavigationSort.entries.forEach { option ->
                TextButton(onClick = { onSelect(option) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(containerColor = if (option == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, contentColor = if (option == selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)) {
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.extra_episode_jump), style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(input, { input = it.filter(Char::isDigit).take(9) }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(Res.string.extra_episode_number)) })
                Button(onClick = { target?.let(onSelect) }, enabled = target != null) { Text(stringResource(Res.string.extra_episode_go)) }
            }
            Text(stringResource(Res.string.extra_episode_jump_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            visible.chunked(5).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { episode ->
                        val seen = watched(episode)
                        val upNext = episode.episode == preferred
                        Surface(onClick = { onSelect(episode) }, modifier = Modifier.weight(1f).height(42.dp), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant, border = BorderStroke(1.dp, if (upNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)) {
                            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(episode.episode.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                if (seen) Surface(Modifier.width(20.dp).height(2.dp), color = MaterialTheme.colorScheme.primary, shape = CircleShape) {}
                            }
                        }
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { page-- }, enabled = page > 0) { Text(stringResource(Res.string.extra_episode_prev)) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (visible.isEmpty()) "—" else "${visible.first().episode}–${visible.last().episode}", style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(Res.string.extra_episode_page, page + 1, pageCount), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { page++ }, enabled = page + 1 < pageCount) { Text(stringResource(Res.string.extra_episode_next)) }
            }
        }
    }
}

@Composable
internal fun EpisodeEyeBadge(isVisible: Boolean, modifier: Modifier = Modifier) {
    if (isVisible) {
        Surface(modifier = modifier.size(22.dp), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = CircleShape) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Visibility, contentDescription = stringResource(Res.string.extra_episode_watched), modifier = Modifier.size(14.dp))
            }
        }
    }
}
