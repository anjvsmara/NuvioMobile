package com.nuvio.app.features.usenet

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One file of private key-value preferences on the device. */
internal interface UsenetPreferences {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/** The last startup's existing diagnostics report; no new fields or collection. */
internal class UsenetStartupReportStore {
    private val lock = SynchronizedObject()
    private var preferences: UsenetPreferences? = null
    private val state = MutableStateFlow("")
    val latest: StateFlow<String> = state.asStateFlow()

    fun initialize(openPreferences: () -> UsenetPreferences) {
        synchronized(lock) {
            if (preferences != null) return
            val opened = openPreferences()
            preferences = opened
            state.value = opened.getString(KEY).orEmpty()
        }
    }

    fun save(report: String) {
        synchronized(lock) {
            state.value = report
            preferences?.putString(KEY, report)
        }
    }

    fun clear() {
        synchronized(lock) {
            state.value = ""
            preferences?.remove(KEY)
        }
    }

    private companion object {
        const val KEY = "lastReport"
    }
}

/** The process-wide diagnostics store, preserving the existing Android singleton lifecycle. */
internal object UsenetStartupReports {
    const val PREFERENCES = "usenet_startup_diagnostics"
    private val store = UsenetStartupReportStore()
    val latest: StateFlow<String> = store.latest

    fun initialize(openPreferences: () -> UsenetPreferences) = store.initialize(openPreferences)
    fun save(report: String) = store.save(report)
    fun clear() = store.clear()
}
