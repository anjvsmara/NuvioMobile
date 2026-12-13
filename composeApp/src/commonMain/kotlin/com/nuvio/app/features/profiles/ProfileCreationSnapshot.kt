package com.nuvio.app.features.profiles

/** A failed or contradictory read must not be interpreted as a free slot. */
internal fun validProfileCreationSnapshot(profiles: List<NuvioProfile>, ownerId: String): Boolean =
    ownerId.isNotBlank() &&
        profiles.all { it.userId == ownerId && it.profileIndex in 1..MAX_PROFILES } &&
        profiles.map { it.profileIndex }.distinct().size == profiles.size

internal fun nextProfileCreationIndex(profiles: List<NuvioProfile>): Int? {
    val occupied = profiles.map { it.profileIndex }.toSet()
    return (1..MAX_PROFILES).firstOrNull { it !in occupied }
}
