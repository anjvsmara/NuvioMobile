package com.nuvio.app.features.settings

import platform.Foundation.NSUserDefaults

internal actual object SentrySettingsPlatform {
    actual val crashReportsSupported: Boolean = false
}

internal actual object SentrySettingsStorage {
    private const val enabledKey = "sentry_enabled"

    actual fun loadDebugEnabled(): Boolean = NSUserDefaults.standardUserDefaults.boolForKey("debug_logging_enabled")
    actual fun saveDebugEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = "debug_logging_enabled")
    }
    actual fun loadEnabled(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(enabledKey) != null) {
            defaults.boolForKey(enabledKey)
        } else {
            null
        }
    }

    actual fun saveEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = enabledKey)
    }
}
