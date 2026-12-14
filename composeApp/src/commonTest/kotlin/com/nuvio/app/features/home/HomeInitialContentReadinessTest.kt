package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeInitialContentReadinessTest {
    @Test
    fun allReadinessCombinations() {
        for (rows in listOf(false, true)) {
            for (noSources in listOf(false, true)) {
                for (loading in listOf(false, true)) {
                    val expected = when {
                        rows -> true
                        loading -> false
                        else -> noSources
                    }
                    assertEquals(expected, isInitialHomeContentReady(rows, noSources, loading))
                }
            }
        }
    }
}
