package com.nuvio.app.features.profiles

/** Identity of a verified PIN cache entry; numeric profile slots can be reused. */
internal data class ProfilePinIdentity(
    val ownerId: String,
    val backendFingerprint: String,
    val profileIndex: Int,
    val instanceId: String,
    val revision: String,
) {
    val isComplete: Boolean
        get() = ownerId.isNotBlank() && backendFingerprint.isNotBlank() &&
            profileIndex > 0 && instanceId.isNotBlank() && revision.isNotBlank()

    fun accepts(cached: ProfilePinIdentity): Boolean = isComplete && cached.isComplete && this == cached
}
