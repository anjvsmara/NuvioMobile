package com.nuvio.app.features.library

import platform.Foundation.NSUserDefaults

actual object LibraryStorage {
    private fun payloadKey(profileId: Int) = "library_payload_$profileId"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey(profileId))

    private const val calendarViewModeKey = "calendar_view_mode"

    actual fun loadCalendarViewMode(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(calendarViewModeKey)

    actual fun saveCalendarViewMode(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = calendarViewModeKey)
    }

    private fun calendarKey(accountId: String, profileId: Int) = "calendar_v1_${accountId}_$profileId"

    actual fun loadCalendarPayload(accountId: String, profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(calendarKey(accountId, profileId))

    actual fun saveCalendarPayload(accountId: String, profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = calendarKey(accountId, profileId))
    }

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey(profileId))
    }
}
