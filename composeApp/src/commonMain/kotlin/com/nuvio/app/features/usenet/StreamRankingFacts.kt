package com.nuvio.app.features.usenet

/** Facts are independent of preferences and parsed once for each incoming release. */
internal data class StreamRankingFacts(
    val title: String,
    val resolution: Int,
    val quality: StreamReleaseQuality,
    val codec: String,
    val visual: Set<String>,
    val audio: Set<String>,
    val knownLanguages: Set<String>? = null,
    val group: String,
    val sizeBytes: Long? = null,
    val publishedAt: Long? = null,
    val indexer: String = "",
    val mediaType: String = "movie"
) {
    val languages: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        knownLanguages ?: StreamReleaseParser.languages(title)
    }
    companion object {
        fun parse(title: String): StreamRankingFacts = StreamReleaseParser.parse(title)
        fun sortResolution(title: String): Int = StreamReleaseParser.sortResolution(title)
        /** The languages [text] names, as codes such as en, ja or multi. */
        fun languagesOf(text: String): Set<String> = StreamReleaseParser.languages(text)
    }
}

/** The first tier [facts] belong to, by position; -1 when none. */
internal fun StreamRankingProfile.tierOf(facts: StreamRankingFacts): Int = tiers.indexOfFirst {
    (it.resolutions.isEmpty() || facts.resolution in it.resolutions) &&
        (it.qualities.isEmpty() || facts.quality in it.qualities)
}

/**
 * Its own fixed patterns run on the platform's regex (java.util.regex on Android, about twice as fast
 * as RE2J for them); they stay linear in the bounded title, since none nests or leaves open a
 * quantifier. Patterns that users write in profiles are [UserPattern]s. `\z` ends the text as `$`
 * does in RE2J (java.util.regex's `$` also matches before a final line break).
 */
internal val ITUNES_SOURCE_TAG = Regex("(?<![A-Za-z0-9])iT(?![A-Za-z0-9])")

private object StreamReleaseParser {
    private fun pattern(value: String) = Regex(value, RegexOption.IGNORE_CASE)
    private fun token(value: String) = pattern("(?:^|[^a-z0-9])(?:$value)(?:\\z|[^a-z0-9])")
    private val resolution = pattern("(?:^|[^0-9])(2160|1440|1080|720|576|480|360|240|144)p?(?:\\z|[^0-9])")
    private val uhd = token("4k|uhd")
    private val remux = token("remux")
    private val bluray = token("blu[ ._-]?ray|b[dr]rip|bdremux|b[dr]mv")
    private val webDl = token("web[ ._-]?dl|webdl")
    private val web = token("web")
    private val webRip = token("web[ ._-]?rip")
    private val hdtv = token("hdtv")
    private val dvd = token("dvd|dvdrip|dvdremux")
    private val cam = token("cam|hdcam|telesync|telecine|hdts|ts|tc|scr|dvdscr")
    private val hevc = token("hevc|[xh][ ._-]?265|h265")
    private val avc = token("avc|[xh][ ._-]?264|h264")
    private val av1 = token("av1")
    private val dv = token("dv|dovi|dolby[ ._-]?vision")
    private val hdr = token("hdr|hdr10|hdr10plus|hdr10\\+|hlg")
    private val hdrPlus = token("hdr10plus|hdr10\\+")
    private val sdr = token("sdr")
    private val atmos = token("atmos")
    private val trueHd = token("true[ ._-]?hd")
    private val dtsHd = token("dts[ ._-]?(?:hd|x)")
    private val ddp = token("ddp|e[ ._-]?ac3|dd\\+")
    private val aac = token("aac")
    private val group = pattern("-((?:D-Z0N3)|[a-z0-9][a-z0-9._]{1,31})\\z")
    private val animeGroup = pattern("^\\[([a-z][a-z0-9 _-]{1,30})\\]")
    private val extension = pattern("\\.(?:mkv|mp4|m2ts|ts|nzb)\\z")
    private val languagePatterns = linkedMapOf(
        "en" to token("english|eng|en"), "ja" to token("japanese|jpn|ja"), "de" to token("german|ger|deu|de"),
        "fr" to token("french|fre|fra|vff|vfq|truefrench|fr"), "nl" to token("dutch|nld|nederlands|nl"),
        "es" to token("spanish|spa|castellano|es"), "it" to token("italian|ita|it"), "pt" to token("portuguese|por|ptbr|pt"),
        "ko" to token("korean|kor|ko"), "zh" to token("chinese|chi|zho|mandarin|zh"), "hi" to token("hindi|hin|hi"),
        "ru" to token("russian|rus|ru"), "uk" to token("ukrainian|ukr"), "ar" to token("arabic|ara"),
        "pl" to token("polish|pol"), "tr" to token("turkish|tur"), "multi" to token("multi|multi[ ._-]?audio"),
        "dual" to token("dual|dual[ ._-]?audio")
    )
    private fun Regex.has(text: String) = containsMatchIn(text)
    fun languages(title: String): Set<String> {
        val languageTitle = ITUNES_SOURCE_TAG.replace(title, " ")
        return languagePatterns.filterValues { it.has(languageTitle) }.keys.toSet()
    }
    private fun resolutionIn(text: String): Int =
        resolution.find(text)?.groupValues?.get(1)?.toInt() ?: if (uhd.has(text)) 2160 else 0
    fun sortResolution(title: String): Int = resolutionIn(extension.replaceFirst(title.take(2048), ""))
    fun parse(title: String): StreamRankingFacts {
        // Bound custom/indexer input before applying even linear-time matchers.
        val text = extension.replaceFirst(title.take(2048), "")
        val pixels = resolutionIn(text)
        val quality = when {
            cam.has(text) -> StreamReleaseQuality.CAM
            remux.has(text) -> StreamReleaseQuality.REMUX
            bluray.has(text) -> StreamReleaseQuality.BLURAY
            webRip.has(text) -> StreamReleaseQuality.WEBRIP
            webDl.has(text) -> StreamReleaseQuality.WEB_DL
            hdtv.has(text) -> StreamReleaseQuality.HDTV
            dvd.has(text) -> StreamReleaseQuality.DVD
            web.has(text) -> StreamReleaseQuality.WEB_DL
            else -> StreamReleaseQuality.UNKNOWN
        }
        val hasDv = dv.has(text)
        val hasHdr = hdr.has(text)
        val visual = buildSet {
            if (hasDv) add(if (hasHdr) "HDR_DV" else "DV_ONLY")
            if (hasDv) add("DV")
            if (hasHdr) add("HDR")
            if (hdrPlus.has(text)) add("HDR10_PLUS")
            if (sdr.has(text)) add("SDR")
            if (!hasDv && !hasHdr) add("NO_HDR_LABEL")
        }
        val audio = buildSet {
            if (atmos.has(text)) add("ATMOS")
            if (trueHd.has(text)) add("TRUEHD")
            if (dtsHd.has(text)) add("DTS_HD")
            if (ddp.has(text)) add("DDP")
            if (aac.has(text)) add("AAC")
        }
        val releaseGroup = group.find(text)?.groupValues?.get(1) ?: animeGroup.find(text)?.groupValues?.get(1) ?: ""
        return StreamRankingFacts(title = title.take(2048), resolution = pixels, quality = quality,
            codec = when { hevc.has(text) -> "HEVC"; av1.has(text) -> "AV1"; avc.has(text) -> "AVC"; else -> "UNKNOWN" },
            visual = visual, audio = audio, group = releaseGroup)
    }
}
