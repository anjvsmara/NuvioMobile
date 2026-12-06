package com.nuvio.app.features.calendar

/**
 * Cache identity for the raw upstream Calendar snapshot. A profile number alone
 * is not an owner identity. Do not fall back to the old profile-only payload.
 * The unauthenticated/loading state has no persistent cache owner.
 */
internal data class CalendarCacheOwner(
    val accountId: String,
    val profileId: Int,
    val isAnonymous: Boolean,
    val backendUrl: String,
    // Stable server row identity prevents a reused profile number from reading
    // the previous profile's derived cache. Guest profiles have no server row.
    val profileInstanceId: String = "",
) {
    init {
        require(accountId.isNotBlank())
        require(profileId > 0)
        require(backendUrl.isNotBlank())
    }

    internal val storageKey: String
        get() = "calendar_payload_v2_${if (isAnonymous) "guest" else "account"}_${accountId.length}_${accountId}_${backendUrl.length}_${backendUrl}_${profileId}_${profileInstanceId.length}_$profileInstanceId"

    internal val canPersist: Boolean get() = isAnonymous || profileInstanceId.isNotBlank()
}

internal fun calendarCacheOwner(
    accountId: String?,
    profileId: Int,
    isAnonymous: Boolean,
    backendUrl: String,
    profileInstanceId: String = "",
): CalendarCacheOwner? =
    accountId?.takeIf { it.isNotBlank() && profileId > 0 }
        ?.let { account -> normalizeCalendarBackend(backendUrl)?.let { CalendarCacheOwner(account, profileId, isAnonymous, it, profileInstanceId) } }

// A Supabase endpoint must be an origin, not a credential-bearing or query URL.
// Fail closed for unsupported custom endpoints; never persist their secrets.
internal fun normalizeCalendarBackend(raw: String): String? {
    val value = raw.trim().trimEnd('/')
    if (value.any { it.isWhitespace() || it in "@?#\\%" }) return null
    val origin = Regex("""https?://(?:[A-Za-z0-9.-]+|\[[0-9A-Fa-f:]+\])(?::[0-9]{1,5})?""")
    return value.takeIf { origin.matches(it) }
}

/** The v1 Extra view mode is a preference, not account data or a snapshot. */
internal fun resolveCalendarViewMode(current: String?, legacy: String?): CalendarViewMode =
    CalendarViewMode.entries.firstOrNull { it.name == current }
        ?: CalendarViewMode.entries.firstOrNull { it.name == legacy }
        ?: CalendarViewMode.MONTH
