package com.nuvio.app.core.poster

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.calendar.CalendarCacheOwner
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.calendar.CalendarSelection
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// New surfaces are explicit, owner-bound device-local opt-ins. The six upstream
// screen settings and their sync format are deliberately left unchanged.
internal enum class ExtraPosterSurface(val key: String) {
    CALENDAR("calendar"), JUMP("jump_to_episode"),
}

internal data class ExtraPosterSurfaceRecord(val pattern: String, val surfaces: Set<ExtraPosterSurface>) {
    fun encode(): Set<String> = surfaces.mapTo(mutableSetOf()) { it.key }.apply { add("pattern:$pattern") }

    companion object {
        fun decode(record: Set<String>?): ExtraPosterSurfaceRecord? {
            val values = record.orEmpty()
            val pattern = values.filter { it.startsWith("pattern:") }.singleOrNull()
                ?.removePrefix("pattern:") ?: return null
            return ExtraPosterSurfaceRecord(pattern, ExtraPosterSurface.entries.filter { it.key in values }.toSet())
        }
    }
}

internal fun extraPosterOwnerKey(owner: CalendarCacheOwner): String =
    "extra_poster_surface_v1_" + owner.storageKey

internal data class ExtraPosterScope(val selection: CalendarSelection, val owner: CalendarCacheOwner)

internal data class ExtraPosterPreference(
    val scope: ExtraPosterScope,
    val pattern: String,
    val enabled: Set<ExtraPosterSurface>,
    val revision: Long,
) {
    fun isCurrent(): Boolean =
        ExtraPosterSurfaceRepository.revision.value == revision &&
            CustomPosterUrlRepository.pattern.value == pattern &&
            CalendarRuntimeRepository.selection.value == scope.selection &&
            CalendarRuntimeRepository.isReady(scope.selection)

    fun patternFor(surface: ExtraPosterSurface): String? =
        pattern.takeIf { it.isNotBlank() && surface in enabled && isCurrent() }
}

internal object ExtraPosterSurfaceRepository {
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()

    fun scope(selection: CalendarSelection?): ExtraPosterScope? =
        selection?.let { selected ->
            CalendarRuntimeRepository.withReadyPosterOwner(selected) { ExtraPosterScope(selected, it) }
        }

    private fun record(owner: CalendarCacheOwner): ExtraPosterSurfaceRecord? =
        ExtraPosterSurfaceRecord.decode(CustomPosterUrlStorage.loadExtraSurfaceRecord(extraPosterOwnerKey(owner)))

    private fun patternMatches(pattern: String): Boolean =
        CustomPosterUrlRepository.pattern.value == pattern &&
            CustomPosterUrlStorage.loadPattern().orEmpty().trim() == pattern

    fun read(scope: ExtraPosterScope, pattern: String, revision: Long): ExtraPosterPreference? =
        CalendarRuntimeRepository.withReadyPosterOwner(scope.selection) { owner ->
            if (owner != scope.owner || _revision.value != revision || !patternMatches(pattern)) null
            else ExtraPosterPreference(
                scope, pattern, record(owner)?.takeIf { it.pattern == pattern }?.surfaces.orEmpty(), revision,
            )
        }

    fun setEnabled(preference: ExtraPosterPreference, surface: ExtraPosterSurface, enabled: Boolean) {
        CalendarRuntimeRepository.withReadyPosterOwner(preference.scope.selection) { owner ->
            if (owner != preference.scope.owner || !preference.isCurrent() ||
                !patternMatches(preference.pattern) || preference.pattern.isBlank()
            ) return@withReadyPosterOwner
            val current = record(owner)?.takeIf { it.pattern == preference.pattern }?.surfaces.orEmpty()
            val updated = if (enabled) current + surface else current - surface
            if (updated == current) return@withReadyPosterOwner
            CustomPosterUrlStorage.saveExtraSurfaceRecord(
                extraPosterOwnerKey(owner),
                ExtraPosterSurfaceRecord(preference.pattern, updated).encode().takeIf { updated.isNotEmpty() },
            )
            _revision.value += 1
        }
    }

    // Only a save/clear explicitly performed in the settings screen can carry
    // the approval to a changed URL. An external sync with a different pattern
    // fails closed until the owner enables the surfaces again.
    fun onPatternSaved(previous: ExtraPosterPreference?, nextPattern: String) {
        if (previous == null) return
        val pattern = nextPattern.trim()
        CalendarRuntimeRepository.withReadyPosterOwner(previous.scope.selection) { owner ->
            if (owner != previous.scope.owner || _revision.value != previous.revision || !patternMatches(pattern)) {
                return@withReadyPosterOwner
            }
            val old = record(owner)?.takeIf { it.pattern == previous.pattern } ?: return@withReadyPosterOwner
            if (old.pattern == pattern) return@withReadyPosterOwner
            CustomPosterUrlStorage.saveExtraSurfaceRecord(extraPosterOwnerKey(owner), old.copy(pattern = pattern).encode())
            _revision.value += 1
        }
    }

    // Called under the Calendar lifecycle lock on guest profile deletion,
    // before its numeric index can be reused.
    fun forgetOwner(owner: CalendarCacheOwner) {
        CustomPosterUrlStorage.saveExtraSurfaceRecord(extraPosterOwnerKey(owner), null)
        _revision.value += 1
    }
}

@Composable
internal fun rememberExtraPosterPreference(): ExtraPosterPreference? {
    val selected by CalendarRuntimeRepository.selection.collectAsState()
    val auth by AuthRepository.state.collectAsState()
    val profile by ProfileRepository.state.collectAsState()
    val server by ServerConfigurationRepository.active.collectAsState()
    val pattern by CustomPosterUrlRepository.pattern.collectAsState()
    val revision by ExtraPosterSurfaceRepository.revision.collectAsState()
    val scope = remember(selected, auth, profile.activeProfile, server.backendUrl) {
        ExtraPosterSurfaceRepository.scope(selected)
    }
    return remember(scope, pattern, revision) {
        scope?.let { ExtraPosterSurfaceRepository.read(it, pattern, revision) }
    }?.takeIf { it.isCurrent() }
}

internal val LocalExtraPosterPreference = staticCompositionLocalOf<ExtraPosterPreference?> { null }

internal data class ExtraPosterArtwork(val url: String, val fallback: String?)

internal fun resolveExtraPosterUrl(pattern: String?, id: String?, type: String?, shape: String): String? {
    if (pattern.isNullOrBlank() || id.isNullOrBlank() || type.isNullOrBlank()) return null
    if (shape != "poster" && "{shape}" !in pattern) return null
    return CustomPosterUrlResolver.resolve(
        pattern, CustomPosterUrlResolver.extractIds(id),
        if (type.equals("movie", ignoreCase = true)) "movie" else "series", shape,
    )?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
}

internal fun extraPosterArtwork(url: String?, original: String?): ExtraPosterArtwork? =
    url?.takeIf { it != original }?.let { ExtraPosterArtwork(it, original?.takeIf(String::isNotBlank)) }

@Composable
internal fun ExtraPosterImage(
    preference: ExtraPosterPreference,
    artwork: ExtraPosterArtwork,
    modifier: Modifier,
    colorFilter: ColorFilter? = null,
    presentationScope: Any? = null,
) {
    if (!preference.isCurrent()) return
    val context = LocalPlatformContext.current
    key(preference.scope, preference.pattern, artwork, presentationScope) {
        val model = remember(context, artwork) {
            val builder = ImageRequest.Builder(context)
                .data(artwork.url)
                .crossfade(NuvioTokens.Motion.fastMillis)
            artwork.fallback?.let {
                builder.memoryCacheKeyExtras(mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to it))
            }
            builder.build()
        }
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = colorFilter,
            // Neither a late result nor the crossfade from an old owner can
            // draw once the captured scope/settings are retired.
            modifier = modifier.drawWithContent { if (preference.isCurrent()) drawContent() },
        )
    }
}
