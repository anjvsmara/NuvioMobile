package com.nuvio.app.features.profiles

internal sealed interface RememberedStartup {
    data object None : RememberedStartup
    data class Enter(val profile: NuvioProfile) : RememberedStartup
    data class Unlock(val profile: NuvioProfile) : RememberedStartup
}

internal fun rememberedStartup(
    profiles: List<NuvioProfile>,
    rememberLastProfileEnabled: Boolean,
    hasEverSelectedProfile: Boolean,
    activeProfileIndex: Int,
): RememberedStartup {
    if (!rememberLastProfileEnabled || !hasEverSelectedProfile) return RememberedStartup.None
    val profile = profiles.singleOrNull { it.profileIndex == activeProfileIndex } ?: return RememberedStartup.None
    return if (profile.pinEnabled) RememberedStartup.Unlock(profile) else RememberedStartup.Enter(profile)
}
