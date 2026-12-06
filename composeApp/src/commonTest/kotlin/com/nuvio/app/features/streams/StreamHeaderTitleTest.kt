package com.nuvio.app.features.streams

import com.nuvio.app.features.library.LibraryItem
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamHeaderTitleTest {
    private fun item(id: String, type: String, title: String) =
        LibraryItem(id = id, type = type, name = title, savedAtEpochMs = 0L)

    @Test
    fun exactCurrentLibraryTitleIsPresentationOnly() {
        val launch = StreamLaunch(1, "series", "episode-id", "show-id", "series", "Romaji")
        val title = resolveStreamHeaderTitle(
            launch.title, launch.parentMetaType, launch.parentMetaId,
            listOf(item("show-id", "movie", "Wrong type"), item("show-id", "series", "English")), true,
        )
        assertEquals("English", title)
        assertEquals("Romaji", launch.title)
        assertEquals("episode-id", launch.videoId)
    }

    @Test
    fun staleMissingBlankOrAmbiguousTitleFallsBack() {
        val exact = item("show-id", "series", "English")
        assertEquals("Raw", resolveStreamHeaderTitle("Raw", "series", "show-id", listOf(exact), false))
        assertEquals("Raw", resolveStreamHeaderTitle("Raw", "series", "other", listOf(exact), true))
        assertEquals("Raw", resolveStreamHeaderTitle("Raw", "series", "show-id", listOf(exact.copy(name = " ")), true))
        assertEquals("Raw", resolveStreamHeaderTitle("Raw", "series", "show-id", listOf(exact, exact.copy(name = "Other title")), true))
    }
}
