package com.nuvio.app.features.tmdb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TmdbTrailerDetailsTest {
    @Test
    fun sharedResponseAvoidsSecondDetailsRequest() = runTest {
        var fallbackCalls = 0
        val result = reuseTmdbTrailerDetails({ 3 }) { fallbackCalls++; 4 }
        assertEquals(3, result)
        assertEquals(0, fallbackCalls)
    }

    @Test
    fun absentSharedResponseKeepsOriginalFallback() = runTest {
        var fallbackCalls = 0
        assertEquals(4, reuseTmdbTrailerDetails<Int>({ null }) { fallbackCalls++; 4 })
        assertEquals(1, fallbackCalls)
        assertEquals(null, reuseTmdbTrailerDetails<Int>({ null }) { null })
    }

    @Test
    fun cancellationDoesNotStartAnotherRequest() = runTest {
        var fallbackCalls = 0
        assertFailsWith<CancellationException> {
            reuseTmdbTrailerDetails<Int>({ throw CancellationException("cancelled") }) {
                fallbackCalls++
                4
            }
        }
        assertEquals(0, fallbackCalls)
    }
}
