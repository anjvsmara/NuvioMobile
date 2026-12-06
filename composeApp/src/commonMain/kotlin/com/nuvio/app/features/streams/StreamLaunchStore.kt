package com.nuvio.app.features.streams

data class StreamLaunch(
    val profileId: Int,
    val type: String,
    val videoId: String,
    val parentMetaId: String? = null,
    val parentMetaType: String? = null,
    val title: String,
    val logo: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeThumbnail: String? = null,
    val pauseDescription: String? = null,
    val resumePositionMs: Long? = null,
    val resumeProgressFraction: Float? = null,
    val manualSelection: Boolean = false,
    val startFromBeginning: Boolean = false,
)

object StreamLaunchStore {
    private var nextLaunchId = 1L
    private val launches = mutableMapOf<Long, StreamLaunch>()
    private val headerScopes = mutableMapOf<Long, StreamHeaderTitleScope>()

    fun put(launch: StreamLaunch): Long {
        val launchId = nextLaunchId++
        launches[launchId] = launch
        return launchId
    }

    internal fun put(launch: StreamLaunch, headerScope: StreamHeaderTitleScope?): Long =
        put(launch).also { id -> if (headerScope != null) headerScopes[id] = headerScope }

    internal fun headerScope(launchId: Long): StreamHeaderTitleScope? = headerScopes[launchId]

    fun get(launchId: Long): StreamLaunch? = launches[launchId]

    fun remove(launchId: Long) {
        launches.remove(launchId)
        headerScopes.remove(launchId)
    }

    fun clear() {
        nextLaunchId = 1L
        launches.clear()
        headerScopes.clear()
    }
}
