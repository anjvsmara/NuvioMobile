package com.nuvio.app.features.calendar

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CalendarInsertionFramesTest {
    private val scale = object : MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(1f)
    }
    @get:Rule val compose = createComposeRule(effectContext = scale)

    @Test
    fun insertionStartsAtZeroAndManualScrollCompletesWithoutReplay() {
        val enabled = mutableStateOf(true)
        val samples = mutableListOf<Float>()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val progress = rememberAgendaInsertionProgress(inserted = true, enabled = enabled.value)
            val value = progress?.value ?: 1f
            SideEffect { samples += value }
        }
        compose.runOnIdle { assertEquals(0f, samples.first()) }

        compose.mainClock.advanceTimeBy(64L)
        compose.runOnIdle {
            assertTrue(samples.last() > 0f && samples.last() < 1f)
            enabled.value = false
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(1f, samples.last()) }
        compose.mainClock.advanceTimeBy(200L)
        compose.runOnIdle { assertEquals(1f, samples.last()) }
    }

    @Test
    fun reducedMotionHasNoDimInitialFrameOrDelayedReplay() {
        scale.scaleFactor = 0f
        val samples = mutableListOf<Float>()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val progress = rememberAgendaInsertionProgress(inserted = true, enabled = true)
            val value = progress?.value ?: 1f
            SideEffect { samples += value }
        }
        compose.runOnIdle {
            assertEquals(1f, samples.first())
            scale.scaleFactor = 1f
        }
        compose.mainClock.advanceTimeBy(200L)
        compose.runOnIdle { assertTrue(samples.all { it == 1f }) }
    }
}
