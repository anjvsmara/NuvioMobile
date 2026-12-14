package com.nuvio.app.core.sync

internal data class ProfileSettingsSelection(
    val generation: Long,
    val ownerId: String,
    val profileIndex: Int,
    val instanceId: String,
)

/** Access under the caller's selection lock. No settings may be admitted during a switch. */
internal class ProfileSettingsSelectionGate {
    private var generation = 0L
    var current: ProfileSettingsSelection? = null
        private set

    fun begin(): Long {
        current = null
        return ++generation
    }

    fun complete(ticket: Long, ownerId: String, profileIndex: Int, instanceId: String): Boolean {
        if (ticket != generation || ticket == 0L || current != null ||
            ownerId.isBlank() || profileIndex <= 0 || instanceId.isBlank()
        ) return false
        current = ProfileSettingsSelection(ticket, ownerId, profileIndex, instanceId)
        return true
    }
}
