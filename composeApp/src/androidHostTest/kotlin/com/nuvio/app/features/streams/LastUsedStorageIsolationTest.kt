package com.nuvio.app.features.streams

import android.app.Application
import android.content.Context
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LastUsedStorageIsolationTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val media = "c".repeat(64)
    private val otherMedia = "d".repeat(64)
    private val source = "e".repeat(64)

    @Before fun reset() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_extra_last_used", Context.MODE_PRIVATE).edit().clear().commit()
        LastUsedStorage.initialize(context)
    }

    @Test fun durableExactKeysAndOwnerRemovalDoNotAffectAnotherProfile() {
        assertTrue(LastUsedStorage.save(a, media, source))
        assertTrue(LastUsedStorage.save(a, otherMedia, source))
        assertTrue(LastUsedStorage.save(b, media, source))
        LastUsedStorage.initialize(RuntimeEnvironment.getApplication())
        assertEquals(source, LastUsedStorage.load(a, media))
        assertTrue(LastUsedStorage.save(a, media, null))
        assertNull(LastUsedStorage.load(a, media))
        assertEquals(source, LastUsedStorage.load(a, otherMedia))
        assertTrue(LastUsedStorage.forgetOwner(a))
        assertNull(LastUsedStorage.load(a, otherMedia))
        assertEquals(source, LastUsedStorage.load(b, media))
    }
}
