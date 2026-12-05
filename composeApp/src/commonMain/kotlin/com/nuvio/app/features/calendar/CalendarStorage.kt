package com.nuvio.app.features.calendar

internal expect object CalendarStorage {
    fun loadPayload(owner: CalendarCacheOwner): String?
    fun savePayload(owner: CalendarCacheOwner, payload: String)
    fun loadViewMode(): String?
    fun saveViewMode(value: String)
}
