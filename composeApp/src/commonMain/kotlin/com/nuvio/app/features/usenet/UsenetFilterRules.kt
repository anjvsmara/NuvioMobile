package com.nuvio.app.features.usenet

import kotlinx.serialization.Serializable

/**
 * What one criterion keeps, hides and prefers. [required]: a release must match one of them.
 * [excluded]: a release matching one is hidden. [included]: a release matching one is kept
 * whatever the other filters say. [preferred], in order: a release matching an earlier one sorts
 * first, when [sortEnabled].
 */
@Serializable
data class UsenetFilterRules(
    val required: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val included: List<String> = emptyList(),
    val preferred: List<String> = emptyList(),
    val sortEnabled: Boolean = true,
) {
    val filters get() = required.isNotEmpty() || excluded.isNotEmpty()

    /** Whether the title's original language is needed to read these rules. */
    fun needsOriginal(sortActive: Boolean) = "original" in required || "original" in excluded ||
        "original" in included || (sortActive && "original" in preferred)

    private fun matches(tags: Set<String>, choice: String, language: Boolean, originalLanguage: String?) =
        if (language) tags.any { languageMatches(it, choice, originalLanguage) } else choice in tags

    internal fun includes(tags: Set<String>, language: Boolean, originalLanguage: String?) =
        included.any { matches(tags, it, language, originalLanguage) }

    /** A language filter hides a release only when every one of its languages is excluded. */
    internal fun allows(tags: Set<String>, language: Boolean, originalLanguage: String?): Boolean {
        if (required.isNotEmpty() && required.none { matches(tags, it, language, originalLanguage) }) return false
        return if (language) tags.any { tag -> excluded.none { languageMatches(tag, it, originalLanguage) } }
            else tags.none { it in excluded }
    }

    /** The position of the first preferred value the release matches; after all of them when none. */
    internal fun rank(tags: Set<String>, language: Boolean, originalLanguage: String?): Int =
        preferred.indexOfFirst { matches(tags, it, language, originalLanguage) }.let { if (it < 0) preferred.size else it }
}

/** What results can be filtered and sorted by; [choices] are a categorical criterion's values. */
enum class UsenetCriterion(val choices: List<String> = emptyList()) {
    RESOLUTION(listOf("2160p", "1440p", "1080p", "720p", "576p", "480p", "360p", "240p", "144p", "Unknown")),
    QUALITY(listOf("BluRay REMUX", "BluRay", "WEB-DL", "WEBRip", "HDRip", "HC HD-Rip", "DVD REMUX", "DVDRip", "HDTV", "CAM", "TS", "TC", "SCR", "Unknown")),
    ENCODE(listOf("AV1", "HEVC", "AVC", "VC-1", "XviD", "DivX", "MPEG-4", "Unknown")),
    VISUAL(listOf("HDR+DV", "DV Only", "HDR Only", "HDR10+", "HDR10", "DV", "HDR", "HLG", "10bit", "3D", "IMAX", "AI", "Upscaled", "SDR", "H-OU", "H-SBS", "Unknown")),
    AUDIO(listOf("Atmos", "DD+", "DD", "DTS:X", "DTS-HD MA", "DTS-HD", "DTS-ES", "DTS", "TrueHD", "PCM", "Opus", "FLAC", "AAC", "Unknown")),
    CHANNEL(listOf("1.0", "2.0", "2.1", "5.1", "6.1", "7.1", "Unknown")),
    AUDIO_LANGUAGE, SUBTITLE_LANGUAGE, INDEXER, SIZE, AGE, INDEXER_PRIORITY;

    val language get() = this == AUDIO_LANGUAGE || this == SUBTITLE_LANGUAGE

    /** Filtered by its values; size, age and indexer priority only sort. */
    val categorical get() = this != SIZE && this != AGE && this != INDEXER_PRIORITY
}

/** Whether a track of language [actual] is [selected], Original standing for [originalLanguage] in both, exclusions included. */
internal fun languageMatches(actual: String, selected: String, originalLanguage: String?): Boolean {
    val track = if (actual == "original" && originalLanguage != null) originalLanguage else actual
    val choice = if (selected == "original" && originalLanguage != null) originalLanguage else selected
    return track.equals(choice, ignoreCase = true) || track.startsWith("$choice-", ignoreCase = true)
}
