package com.nuvio.app.features.settings

internal expect object SentrySettingsPlatform {
    val crashReportsSupported: Boolean
}

internal expect object SentrySettingsStorage {
    fun loadDebugEnabled(): Boolean
    fun saveDebugEnabled(enabled: Boolean)
    fun loadEnabled(): Boolean?
    fun saveEnabled(enabled: Boolean)
}
