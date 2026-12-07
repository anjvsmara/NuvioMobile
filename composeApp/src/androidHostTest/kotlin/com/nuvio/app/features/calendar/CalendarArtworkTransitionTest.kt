package com.nuvio.app.features.calendar

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.EventListener
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImagePainter
import coil3.compose.CrossfadePainter
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarArtworkTransitionTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun actualCoilCrossfadeStopsDrawingOldArtworkOnBlurScopeAndUrlChanges() {
        for (change in listOf("blur-on", "blur-off", "scope", "url")) {
            val old = CountingPainter()
            val incoming = CountingPainter()
            val owner = Any()
            val attempt = Any()
            var currentOwner = owner
            var currentAttempt = attempt
            val placeholder = guardAgendaArtwork(
                AsyncImagePainter.State.Loading(old),
                placeholderIsCurrent = { currentOwner === owner && currentAttempt === attempt },
                resultIsCurrent = null,
            ).painter
            val request = ImageRequest.Builder(context).data("fixture:b").build()
            val end = guardAgendaArtwork(
                AsyncImagePainter.State.Success(incoming, success(request)),
                placeholderIsCurrent = null,
                resultIsCurrent = { currentAttempt === attempt },
            ).painter
            val time = TestTimeSource()
            val fade = CrossfadePainter(placeholder, end, duration = 150.milliseconds, timeSource = time, fadeStart = false)
            draw(fade)
            assertEquals(1, old.draws, change)
            time += 50.milliseconds
            draw(fade)
            assertEquals(2, old.draws, change)
            assertEquals(1, incoming.draws, change)

            if (change == "url") currentAttempt = Any() else currentOwner = Any()
            time += 20.milliseconds
            draw(fade)
            assertEquals(2, old.draws, "$change: old placeholder must not draw mid-fade")
            assertEquals(if (change == "url") 1 else 2, incoming.draws, change)

            if (change == "scope") currentOwner = Any() // Fresh slot even when returning to the prior profile.
            time += 20.milliseconds
            draw(fade)
            assertEquals(2, old.draws, "$change: old slot must not draw again")
        }
    }

    @Test
    fun sameUrlKeepsCoilRequestAndStaleCallbacksCannotSeedAnotherPolicyOrUrl() {
        val urls = listOf("fixture:a", "fixture:b", "fixture:c", "fixture:d", "fixture:e")
        val permits = urls.associateWith { CompletableDeferred<Unit>() }
        val started = CopyOnWriteArrayList<ImageRequest>()
        val completed = CopyOnWriteArrayList<Any>()
        val errors = CopyOnWriteArrayList<Throwable>()
        val loaderCache = AtomicReference<MemoryCache?>()
        val loader = ImageLoader.Builder(context)
            .diskCache(null)
            .components {
                add(Interceptor { chain ->
                    val request = chain.request
                    permits.getValue(request.data.toString()).await()
                    val result = success(request)
                    result.memoryCacheKey?.let { chainCacheKey ->
                        loaderCache.get()?.set(chainCacheKey, MemoryCache.Value(result.image))
                    }
                    result
                })
            }
            .eventListener(object : EventListener() {
                override fun onStart(request: ImageRequest) { started += request }
                override fun onSuccess(request: ImageRequest, result: SuccessResult) { completed += request.data }
                override fun onError(request: ImageRequest, result: ErrorResult) { errors += result.throwable }
            })
            .build()
        loaderCache.set(loader.memoryCache)

        val firstScope = Any()
        val alternateScope = Any()
        val policy = mutableStateOf(AgendaArtworkPolicy(firstScope, "episode", true, true, true))
        val url = mutableStateOf(urls.first())

        fun awaitStart(index: Int): ImageRequest {
            compose.onNodeWithTag(urls[index]).assertExists()
            compose.waitUntil(5_000) {
                ShadowLooper.idleMainLooper()
                started.size > index || errors.isNotEmpty()
            }
            errors.firstOrNull()?.let { throw AssertionError("Coil fixture failed to start", it) }
            return started[index]
        }
        fun finish(index: Int) {
            permits.getValue(urls[index]).complete(Unit)
            compose.waitUntil(5_000) {
                ShadowLooper.idleMainLooper()
                urls[index] in completed || errors.isNotEmpty()
            }
            errors.firstOrNull()?.let { throw AssertionError("Coil fixture failed to finish", it) }
            compose.waitForIdle()
        }
        fun changeUrl(index: Int) = compose.runOnIdle { url.value = urls[index] }

        try {
            compose.setContent {
                val currentUrl = url.value
                CalendarEpisodeArtwork(currentUrl, Modifier.size(32.dp).testTag(currentUrl), policy.value, loader)
            }
            assertNull(awaitStart(0).placeholderMemoryCacheKey)
            finish(0)
            changeUrl(1)
            val b = awaitStart(1)
            assertEquals(key(urls[0]), b.placeholderMemoryCacheKey)

            compose.runOnIdle { policy.value = policy.value.copy(blurUnwatched = false, blurArtwork = false) }
            compose.waitForIdle()
            assertEquals(2, started.size)
            assertSame(b, started.last())
            finish(1)
            changeUrl(2)
            assertNull(awaitStart(2).placeholderMemoryCacheKey)
            finish(2)
            compose.runOnIdle {
                b.listener?.onSuccess(b, success(b))
                b.listener?.onCancel(b)
                url.value = urls[3]
            }
            val d = awaitStart(3)
            assertEquals(key(urls[2]), d.placeholderMemoryCacheKey)

            compose.runOnIdle { policy.value = policy.value.copy(scope = alternateScope) }
            compose.waitForIdle()
            compose.runOnIdle {
                policy.value = policy.value.copy(scope = firstScope, blurUnwatched = true, blurArtwork = true)
            }
            compose.waitForIdle()
            assertEquals(4, started.size)
            assertSame(d, started.last())
            finish(3)
            changeUrl(4)
            assertNull(awaitStart(4).placeholderMemoryCacheKey)
        } finally {
            loader.shutdown()
            loaderCache.set(null)
        }
    }

    private fun key(data: Any) = MemoryCache.Key(data.toString())

    private fun success(request: ImageRequest) = SuccessResult(
        image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImage(),
        request = request,
        dataSource = DataSource.MEMORY,
        memoryCacheKey = key(request.data),
        isPlaceholderCached = request.placeholderMemoryCacheKey != null,
    )

    private fun draw(painter: Painter) {
        val size = Size(8f, 8f)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(ImageBitmap(8, 8)), size) {
            with(painter) { draw(size) }
        }
    }

    private class CountingPainter : Painter() {
        var draws = 0
        override val intrinsicSize = Size(8f, 8f)
        override fun DrawScope.onDraw() { draws++ }
    }
}
