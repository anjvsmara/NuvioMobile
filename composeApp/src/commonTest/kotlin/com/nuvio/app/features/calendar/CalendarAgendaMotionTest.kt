package com.nuvio.app.features.calendar

import coil3.memory.MemoryCache
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarAgendaMotionTest {
    @Test
    fun artworkHandoffKeepsOnlyCurrentSuccessAndClearsOnFailureOrCancellation() {
        val handoff = AgendaArtworkHandoff()
        val original = Any()
        val replacement = Any()
        val latest = Any()
        val oldKey = MemoryCache.Key("fixture-original")
        val replacementKey = MemoryCache.Key("fixture-replacement")

        assertNull(handoff.placeholder)
        handoff.finish(original, original, oldKey)
        assertEquals(oldKey, handoff.placeholder)
        handoff.finish(original, replacement, null)
        assertEquals(oldKey, handoff.placeholder)
        handoff.finish(replacement, replacement, replacementKey)
        assertEquals(replacementKey, handoff.placeholder)
        handoff.finish(replacement, latest, oldKey)
        assertEquals(replacementKey, handoff.placeholder)
        handoff.finish(latest, latest, null)
        assertNull(handoff.placeholder)
    }

    @Test
    fun newPolicySlotsCannotInheritSuccessFromEarlierScope() {
        val firstVisit = AgendaArtworkHandoff()
        val changedPolicy = AgendaArtworkHandoff()
        val returnVisit = AgendaArtworkHandoff()
        val attempt = Any()
        firstVisit.finish(attempt, attempt, MemoryCache.Key("fixture-original"))
        assertNull(changedPolicy.placeholder)
        assertNull(returnVisit.placeholder)
    }

    @Test
    fun insertionOnlyForAdditionsToMountedNonemptyDay() {
        val history = AgendaEntryHistory()
        val old = listOf("a", "b")
        assertEquals(emptySet(), history.insertions(old, enabled = true))
        history.commit(old)
        assertEquals(setOf("new"), history.insertions(listOf("new", "a", "b"), enabled = true))
        assertEquals(emptySet(), history.insertions(listOf("new", "b", "a"), enabled = true))
        assertEquals(emptySet(), history.insertions(listOf("new", "b"), enabled = true))
        assertEquals(emptySet(), history.insertions(old + "new", enabled = false))
        history.commit(old + "new")
        assertEquals(emptySet(), history.insertions(old + "new", enabled = true))
    }
}
