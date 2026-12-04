package com.nuvio.app.features.library

import platform.Foundation.NSUserDefaults

actual object LibraryStorage {
    private fun payloadKey(profileId: Int) = "library_payload_$profileId"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey(profileId))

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
