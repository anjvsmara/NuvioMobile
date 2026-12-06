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
) {
    init {
        require(accountId.isNotBlank())
        require(profileId > 0)
        require(backendUrl.isNotBlank())
    }

    internal val storageKey: String
        get() = "calendar_payload_v2_${if (isAnonymous) "guest" else "account"}_${accountId.length}_${accountId}_${backendUrl.length}_${backendUrl}_$profileId"
}

internal fun calendarCacheOwner(
    accountId: String?,
    profileId: Int,
    isAnonymous: Boolean,
    backendUrl: String,
): CalendarCacheOwner? =
    accountId?.takeIf { it.isNotBlank() && profileId > 0 && backendUrl.isNotBlank() }
        ?.let { CalendarCacheOwner(it, profileId, isAnonymous, backendUrl.trimEnd('/')) }

/** The v1 Extra view mode is a preference, not account data or a snapshot. */
internal fun resolveCalendarViewMode(current: String?, legacy: String?): CalendarViewMode =
    CalendarViewMode.entries.firstOrNull { it.name == current }
        ?: CalendarViewMode.entries.firstOrNull { it.name == legacy }
        ?: CalendarViewMode.MONTH
