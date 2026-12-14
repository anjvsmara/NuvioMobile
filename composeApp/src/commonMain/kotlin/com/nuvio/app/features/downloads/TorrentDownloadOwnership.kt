package com.nuvio.app.features.downloads

/** New torrent records must be attributable without relying on a reusable numeric slot. */
internal fun torrentDownloadOwnerMaterial(
    accountId: String,
    profileOwnerId: String?,
    backendUrl: String,
    profileIndex: Int,
    instanceId: String?,
): String? {
    if (accountId.isBlank() || profileOwnerId != accountId ||
        backendUrl.isBlank() || profileIndex <= 0 || instanceId.isNullOrBlank()
    ) return null
    return listOf("torrent-download-owner-v1", accountId, backendUrl, profileIndex.toString(), instanceId)
        .joinToString("") { "${it.length}:$it" }
}

internal fun validTorrentDownloadOwnerKey(value: String?): Boolean =
    value != null && value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

internal fun torrentDownloadStorageKey(ownerKey: String): String? =
    if (validTorrentDownloadOwnerKey(ownerKey)) "torrent_downloads_v1_$ownerKey" else null

internal fun torrentDownloadOwnsFile(ownerKey: String?, itemOwnerKey: String?, fileName: String): Boolean =
    validTorrentDownloadOwnerKey(ownerKey) && ownerKey == itemOwnerKey &&
        fileName.startsWith("td_${ownerKey}_") &&
        fileName.length > "td_${ownerKey}_".length &&
        fileName.none { it == '/' || it == '\\' || it == '\u0000' }
