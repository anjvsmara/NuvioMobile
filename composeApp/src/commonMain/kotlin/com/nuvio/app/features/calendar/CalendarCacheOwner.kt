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
) {
    init {
        require(accountId.isNotBlank())
        require(profileId > 0)
    }

    internal val storageKey: String
        get() = "calendar_payload_v2_${if (isAnonymous) "guest" else "account"}_${accountId.length}_${accountId}_$profileId"
}

internal fun calendarCacheOwner(
    accountId: String?,
    profileId: Int,
    isAnonymous: Boolean,
): CalendarCacheOwner? =
    accountId?.takeIf { it.isNotBlank() && profileId > 0 }
        ?.let { CalendarCacheOwner(it, profileId, isAnonymous) }

/** The v1 Extra view mode is a preference, not account data or a snapshot. */
internal fun resolveCalendarViewMode(current: String?, legacy: String?): CalendarViewMode =
    CalendarViewMode.entries.firstOrNull { it.name == current }
        ?: CalendarViewMode.entries.firstOrNull { it.name == legacy }
        ?: CalendarViewMode.MONTH
