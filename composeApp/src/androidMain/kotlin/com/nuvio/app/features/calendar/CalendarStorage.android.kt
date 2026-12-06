package com.nuvio.app.features.calendar

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.features.library.LibraryStorage

internal actual object CalendarStorage {
    private const val preferencesName = "nuvio_calendar"
    private const val viewModeKey = "calendar_view_mode"
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(owner: CalendarCacheOwner): String? =
        preferences?.getString(owner.storageKey, null)

    actual fun savePayload(owner: CalendarCacheOwner, payload: String) {
        preferences?.edit()?.putString(owner.storageKey, payload)?.apply()
    }

    actual fun removePayload(owner: CalendarCacheOwner) {
        preferences?.edit()?.remove(owner.storageKey)?.apply()
    }

    actual fun loadViewMode(): String? =
        resolveCalendarViewMode(
            preferences?.getString(viewModeKey, null), LibraryStorage.loadCalendarViewMode(),
        ).name

    actual fun saveViewMode(value: String) {
        // Keep the existing Extra preference in sync while the legacy screen is retained.
        preferences?.edit()?.putString(viewModeKey, value)?.apply()
        LibraryStorage.saveCalendarViewMode(value)
    }
}
