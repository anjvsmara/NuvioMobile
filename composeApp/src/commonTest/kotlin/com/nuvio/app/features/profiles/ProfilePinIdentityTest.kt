package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfilePinIdentityTest {
    private val expected = ProfilePinIdentity("fixture-account", "fixture-backend", 2, "fixture-instance", "revision-1")

    @Test
    fun exactIdentityOnly() {
        assertTrue(expected.accepts(expected))
        assertTrue(expected.accepts(expected.copy()))
        assertFalse(expected.accepts(expected.copy(ownerId = "other")))
        assertFalse(expected.accepts(expected.copy(backendFingerprint = "other")))
        assertFalse(expected.accepts(expected.copy(profileIndex = 1)))
        assertFalse(expected.accepts(expected.copy(instanceId = "replacement")))
        assertFalse(expected.accepts(expected.copy(revision = "revision-2")))
    }

    @Test
    fun incompleteAndLegacyIdentityCannotAuthorize() {
        assertFalse(expected.accepts(expected.copy(ownerId = "")))
        assertFalse(expected.accepts(expected.copy(backendFingerprint = "")))
        assertFalse(expected.accepts(expected.copy(instanceId = "")))
        assertFalse(expected.accepts(expected.copy(revision = "")))
        assertFalse(expected.accepts(expected.copy(profileIndex = 0)))
        assertFalse(expected.copy(ownerId = "").accepts(expected.copy(ownerId = "")))
        assertFalse(expected.accepts(ProfilePinIdentity("", "", 0, "", "")))
    }
}
