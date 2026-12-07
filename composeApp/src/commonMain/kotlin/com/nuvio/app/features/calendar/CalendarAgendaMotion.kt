package com.nuvio.app.features.calendar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.app.core.ui.NuvioTokens

internal data class AgendaArtworkPolicy(
    val scope: Any,
    val episodeKey: String,
    val useEpisodeThumbnails: Boolean,
    val blurUnwatched: Boolean,
    val blurArtwork: Boolean,
)

/** A slot belongs to one keyed row/scope/policy. It keeps a cache key, never an image. */
internal class AgendaArtworkHandoff {
    var placeholder: MemoryCache.Key? = null
        private set

    fun finish(attempt: Any, currentAttempt: Any, loaded: MemoryCache.Key?) {
        if (attempt === currentAttempt) placeholder = loaded
    }
}

private data class EpisodeArtworkRequest(
    val model: ImageRequest,
    val placeholderOwner: AgendaArtworkHandoff?,
)

@Composable
internal fun CalendarEpisodeArtwork(
    url: String,
    modifier: Modifier,
    policy: AgendaArtworkPolicy?,
    imageLoader: ImageLoader = SingletonImageLoader.get(LocalPlatformContext.current),
) {
    val context = LocalPlatformContext.current
    val handoff = remember(context, imageLoader, policy) { if (policy != null) AgendaArtworkHandoff() else null }
    val currentHandoff = rememberUpdatedState(handoff)
    val attempt = remember(context, imageLoader, url) { Any() }
    val currentAttempt = rememberUpdatedState(attempt)
    val request = remember(attempt) {
        val previous = handoff?.placeholder
        val builder = ImageRequest.Builder(context)
            .data(url)
            .crossfade(NuvioTokens.Motion.fastMillis)
        if (previous != null) builder.placeholderMemoryCacheKey(previous)
        if (handoff != null) {
            // On unchanged URLs keep the request, but retire its admission to
            // the handoff slot when the corresponding scope/blur policy changes.
            fun finish(key: MemoryCache.Key?) {
                if (currentHandoff.value === handoff) handoff.finish(attempt, currentAttempt.value, key)
            }
            builder.listener(
                onSuccess = { _, result -> finish(result.memoryCacheKey) },
                onError = { _, _ -> finish(null) },
                onCancel = { finish(null) },
            )
        }
        EpisodeArtworkRequest(builder.build(), handoff.takeIf { previous != null })
    }
    AsyncImage(
        model = request.model,
        contentDescription = null,
        imageLoader = imageLoader,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        transform = { state ->
            val owner = request.placeholderOwner
            guardAgendaArtwork(
                state,
                placeholderIsCurrent = owner?.let {
                    { currentHandoff.value === it && currentAttempt.value === attempt }
                },
                resultIsCurrent = if (policy != null) ({ currentAttempt.value === attempt }) else null,
            )
        },
    )
}

/** Coil uses the transformed loading painter as the start of its crossfade. */
internal fun guardAgendaArtwork(
    state: AsyncImagePainter.State,
    placeholderIsCurrent: (() -> Boolean)?,
    resultIsCurrent: (() -> Boolean)?,
): AsyncImagePainter.State = when {
    state is AsyncImagePainter.State.Loading && placeholderIsCurrent != null ->
        state.painter?.let { state.copy(painter = GuardedArtworkPainter(it, placeholderIsCurrent)) } ?: state
    state is AsyncImagePainter.State.Success && resultIsCurrent != null ->
        state.copy(painter = GuardedArtworkPainter(state.painter, resultIsCurrent))
    else -> state
}

private class GuardedArtworkPainter(
    private val painter: Painter,
    private val mayDraw: () -> Boolean,
) : Painter(), RememberObserver {
    override val intrinsicSize get() = painter.intrinsicSize

    override fun DrawScope.onDraw() {
        if (mayDraw()) with(painter) { draw(size) }
    }

    // AsyncImage calls the painter lifecycle when its request state changes.
    override fun onRemembered() {
        (painter as? RememberObserver)?.onRemembered()
    }

    override fun onForgotten() {
        (painter as? RememberObserver)?.onForgotten()
    }

    override fun onAbandoned() {
        (painter as? RememberObserver)?.onAbandoned()
    }
}

/** Compare against the last composed contents of this day, not a previous visit. */
internal class AgendaEntryHistory {
    private var previous: List<String> = emptyList()

    fun insertions(next: List<String>, enabled: Boolean): Set<String> {
        if (!enabled || previous.isEmpty() || next.size <= previous.size) return emptySet()
        val old = previous.toHashSet()
        if (next.filter { it in old } != previous) return emptySet()
        return next.filterNotTo(mutableSetOf()) { it in old }
    }

    fun commit(keys: List<String>) {
        previous = keys
    }
}

@Composable
internal fun agendaInsertionMotion(inserted: Boolean, enabled: Boolean): Modifier {
    val progress = rememberAgendaInsertionProgress(inserted, enabled) ?: return Modifier
    return Modifier.clipToBounds().graphicsLayer {
        alpha = 0.65f + 0.35f * progress.value
        translationY = 4.dp.toPx() * (1f - progress.value)
    }
}

@Composable
internal fun rememberAgendaInsertionProgress(inserted: Boolean, enabled: Boolean): State<Float>? {
    // A mounted row gets at most one reveal. Rows on a warm mount or after
    // scrolling do not become eligible on a later recomposition.
    if (!remember { inserted && enabled }) return null
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val animate = enabled && scale?.scaleFactor != 0f
    val reveal = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(animate) {
        if (animate) {
            reveal.animateTo(1f, tween(NuvioTokens.Motion.fastMillis, easing = NuvioTokens.Motion.standard))
        } else {
            reveal.snapTo(1f)
        }
    }
    // Skip drawing intermediate values immediately on manual scroll or scale zero.
    return if (animate) reveal.asState() else remember { mutableFloatStateOf(1f) }
}
