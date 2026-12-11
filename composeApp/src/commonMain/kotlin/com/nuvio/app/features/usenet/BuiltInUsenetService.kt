package com.nuvio.app.features.usenet

/** The wording of results and failures, as format patterns; English where no translation is loaded. */
internal data class UsenetLabels(
    val indexerPaused: String = "%1\$s: indexer limit reached, paused until %2\$s.",
    val indexerFailed: String = "%1\$s: indexer search failed. Check the API URL, key and limits.",
    val sizeSeasonShare: String = "%1\$s whole season (~%2\$s per episode)",
    val sizePackShare: String = "%1\$s whole pack (~%2\$s per episode)",
    val sizeSeason: String = "%1\$s (whole season)",
    val sizePack: String = "%1\$s (whole pack)",
)
