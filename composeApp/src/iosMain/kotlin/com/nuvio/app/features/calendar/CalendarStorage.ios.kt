package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryStorage
import platform.Foundation.NSUserDefaults

internal actual object CalendarStorage {
    private const val viewModeKey = "calendar_view_mode"

    actual fun loadPayload(owner: CalendarCacheOwner): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(owner.storageKey)

    actual fun savePayload(owner: CalendarCacheOwner, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = owner.storageKey)
    }

    actual fun removePayload(owner: CalendarCacheOwner) {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(owner.storageKey)
    }

    actual fun loadViewMode(): String? =
        resolveCalendarViewMode(
            NSUserDefaults.standardUserDefaults.stringForKey(viewModeKey), LibraryStorage.loadCalendarViewMode(),
        ).name

    actual fun saveViewMode(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = viewModeKey)
        LibraryStorage.saveCalendarViewMode(value)
    }
}
