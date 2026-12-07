package com.nuvio.app.core.poster

import android.app.Application
import android.content.Context
import com.nuvio.app.core.storage.PlatformLocalAccountDataCleaner
import com.nuvio.app.features.calendar.CalendarCacheOwner
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExtraPosterStorageIsolationTest {
    private val owner = CalendarCacheOwner("test-account", 1, false, "https://server.example", "first")
    private val record = ExtraPosterSurfaceRecord("https://example.com/{id}", setOf(ExtraPosterSurface.CALENDAR)).encode()

    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_extra_poster_surfaces", Context.MODE_PRIVATE).edit().clear().commit()
        CustomPosterUrlStorage.initialize(context)
        PlatformLocalAccountDataCleaner.initialize(context)
    }

    @AfterTest
    fun clear() {
        RuntimeEnvironment.getApplication().getSharedPreferences("nuvio_extra_poster_surfaces", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun onlyExactOwnerReadsRecordAndWipeRemovesIt() {
        val key = extraPosterOwnerKey(owner)
        CustomPosterUrlStorage.saveExtraSurfaceRecord(key, record)
        assertEquals(record, CustomPosterUrlStorage.loadExtraSurfaceRecord(key))
        assertNull(CustomPosterUrlStorage.loadExtraSurfaceRecord(extraPosterOwnerKey(owner.copy(profileInstanceId = "second"))))
        assertNull(CustomPosterUrlStorage.loadExtraSurfaceRecord(extraPosterOwnerKey(owner.copy(accountId = "other"))))
        PlatformLocalAccountDataCleaner.wipe()
        assertNull(CustomPosterUrlStorage.loadExtraSurfaceRecord(key))
    }

    @Test
    fun guestDeletionDoesNotEraseOtherProfile() {
        val guest = owner.copy(isAnonymous = true, profileInstanceId = "")
        val first = extraPosterOwnerKey(guest)
        val second = extraPosterOwnerKey(guest.copy(profileId = 2))
        CustomPosterUrlStorage.saveExtraSurfaceRecord(first, record)
        CustomPosterUrlStorage.saveExtraSurfaceRecord(second, record)
        ExtraPosterSurfaceRepository.forgetOwner(guest)
        assertNull(CustomPosterUrlStorage.loadExtraSurfaceRecord(first))
        assertEquals(record, CustomPosterUrlStorage.loadExtraSurfaceRecord(second))
    }
}
