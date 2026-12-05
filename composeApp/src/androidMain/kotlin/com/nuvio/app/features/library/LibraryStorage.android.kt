package com.nuvio.app.features.library

import android.content.Context
import android.content.SharedPreferences

actual object LibraryStorage {
    private const val preferencesName = "nuvio_library"
    private fun payloadKey(profileId: Int) = "library_payload_$profileId"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? =
        preferences?.getString(payloadKey(profileId), null)

    private const val calendarViewModeKey = "calendar_view_mode"

    actual fun loadCalendarViewMode(): String? =
        preferences?.getString(calendarViewModeKey, null)

    actual fun saveCalendarViewMode(value: String) {
        preferences?.edit()?.putString(calendarViewModeKey, value)?.apply()
    }

    private fun calendarKey(accountId: String, profileId: Int) = "calendar_v1_${accountId}_$profileId"

    actual fun loadCalendarPayload(accountId: String, profileId: Int): String? =
        preferences?.getString(calendarKey(accountId, profileId), null)

    actual fun saveCalendarPayload(accountId: String, profileId: Int, payload: String) {
        preferences?.edit()?.putString(calendarKey(accountId, profileId), payload)?.apply()
    }

    actual fun savePayload(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(payloadKey(profileId), payload)
            ?.apply()
    }
}
