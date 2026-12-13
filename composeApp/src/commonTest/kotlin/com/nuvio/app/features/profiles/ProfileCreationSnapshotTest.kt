package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileCreationSnapshotTest {
    private val owner = "fixture-owner"
    private fun profile(index: Int, userId: String = owner) =
        NuvioProfile(userId = userId, profileIndex = index)

    @Test
    fun validEmptyAndOccupiedSlots() {
        assertTrue(validProfileCreationSnapshot(emptyList(), owner))
        assertEquals(1, nextProfileCreationIndex(emptyList()))
        assertTrue(validProfileCreationSnapshot(listOf(profile(1), profile(3)), owner))
        assertEquals(2, nextProfileCreationIndex(listOf(profile(1), profile(3))))
        assertNull(nextProfileCreationIndex((1..MAX_PROFILES).map { profile(it) }))
    }

    @Test
    fun invalidOwnerDuplicateAndOutOfRangeAreRejected() {
        assertFalse(validProfileCreationSnapshot(listOf(profile(1, "other")), owner))
        assertFalse(validProfileCreationSnapshot(listOf(profile(1), profile(1)), owner))
        assertFalse(validProfileCreationSnapshot(listOf(profile(0)), owner))
        assertFalse(validProfileCreationSnapshot(listOf(profile(MAX_PROFILES + 1)), owner))
        assertFalse(validProfileCreationSnapshot(emptyList(), ""))
    }
}
