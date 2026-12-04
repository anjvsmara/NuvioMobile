package com.nuvio.app.features.library

internal expect object LibraryStorage {
    fun loadPayload(profileId: Int): String?
    fun savePayload(profileId: Int, payload: String)
    fun loadCalendarPayload(accountId: String, profileId: Int): String?
    fun saveCalendarPayload(accountId: String, profileId: Int, payload: String)
}
