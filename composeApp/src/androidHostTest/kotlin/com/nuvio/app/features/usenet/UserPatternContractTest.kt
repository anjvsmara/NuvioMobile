package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserPatternContractTest {
    @Test fun `user patterns keep RE2J validation and case insensitive matching`() {
        assertTrue(isValidRankingPattern("(?:x26[45]|hevc)"))
        for (pattern in listOf("(?=x)", "(?!x)", "(?<=x)", "(?<!x)", "(a)\\1", "(", "a++")) {
            assertFalse(isValidRankingPattern(pattern), pattern)
        }
        val pattern = UserPattern("HEVC")
        assertTrue(pattern.containsMatchIn("Movie.2025.1080p.hevc-GRP"))
        assertFalse(pattern.containsMatchIn("Movie.2025.1080p.avc-GRP"))
    }

    @Test fun `nested quantifiers retain bounded RE2J matching`() {
        val pattern = UserPattern("(a+)+b")
        assertFalse(pattern.containsMatchIn("a".repeat(2048)))
        assertTrue(pattern.containsMatchIn("a".repeat(2048) + "b"))
    }
}
