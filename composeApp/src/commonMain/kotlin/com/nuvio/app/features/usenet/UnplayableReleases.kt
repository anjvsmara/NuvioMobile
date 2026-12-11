package com.nuvio.app.features.usenet

import kotlinx.serialization.Serializable

/** Where [UnplayableReleases] persists; the app uses private platform preferences. */
internal interface UnplayableReleaseStorage {
    fun load(): String?
    fun save(value: String)
    /** Changes when the stored list is cleared from outside, so a loaded copy is dropped. */
    val generation: Int get() = 0
}

@Serializable
internal data class UnplayableRelease(val kind: String, val at: Long, val providers: String,
    val episode: Int? = null, val posted: Long? = null)

/** How another episode of the same upload last went: [episode] failed, or played. */
internal data class SiblingOutcome(val episode: Int, val failed: Boolean, val blank: Boolean = false)

/** How a release last went with the current providers: it failed for good, or it played recently. */
internal data class ReleaseOutcome(val failed: Boolean = false, val played: Boolean = false)
