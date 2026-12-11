package com.nuvio.app.features.library

import androidx.compose.runtime.compositionLocalOf

fun interface LibraryMembershipLookup {
    fun contains(itemId: String, itemType: String): Boolean

    companion object {
        val NONE = LibraryMembershipLookup { _, _ -> false }
    }
}

val LocalLibraryMembershipLookup = compositionLocalOf { LibraryMembershipLookup.NONE }

/** Admission is checked before and after reading a captured membership snapshot. */
internal fun guardedLibraryMembershipLookup(
    lookup: LibraryMembershipLookup,
    isCurrent: () -> Boolean,
): LibraryMembershipLookup = LibraryMembershipLookup { id, type ->
    isCurrent() && lookup.contains(id, type) && isCurrent()
}

internal fun LibraryLocalSnapshot.membershipLookup(isCurrent: () -> Boolean): LibraryMembershipLookup {
    if (!hasLoaded || !isCurrent()) return LibraryMembershipLookup.NONE
    val keys = items.mapTo(HashSet()) { libraryItemKey(it.id, it.type) }
    return guardedLibraryMembershipLookup(
        LibraryMembershipLookup { id, type -> libraryItemKey(id, type) in keys },
        isCurrent,
    )
}
