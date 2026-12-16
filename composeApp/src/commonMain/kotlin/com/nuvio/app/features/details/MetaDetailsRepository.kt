package com.nuvio.app.features.details

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.PerformanceLog
import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.calendar.CalendarRuntimeRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.servers.ServerUserStateProjection
import com.nuvio.app.features.servers.message
import com.nuvio.app.features.servers.serverFailure
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.trakt.TraktRelatedRepository
import com.nuvio.app.features.trakt.MoreLikeThisSourcePreference
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.trakt.shouldUseTraktMoreLikeThis
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

enum class MetadataCaller {
    Details, PosterNavigation, DeepLink, StreamSelection, Player, Usenet, Server,
    Home, HomeHero, Shuffle, Calendar, CalendarOffline, Notifications, Tracking, Watched, Resume, Other,
}

object MetaDetailsRepository {
    private data class CachedMetaEntry(
        val baseMeta: MetaDetails,
        val metaScreenMeta: MetaDetails? = null,
        val metaScreenSettingsFingerprint: String? = null,
    )

    private val log = Logger.withTag("MetaDetailsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(MetaDetailsUiState())
    val uiState: StateFlow<MetaDetailsUiState> = _uiState.asStateFlow()
    private var activeRequestKey: String? = null
    private val _episodeTextGeneration = MutableStateFlow(0L)
    internal val episodeTextGeneration: StateFlow<Long> = _episodeTextGeneration.asStateFlow()
    private val cachedMetaByRequestKey = mutableMapOf<String, CachedMetaEntry>()

    fun load(type: String, id: String, caller: MetadataCaller = MetadataCaller.Details) {
        val requestKey = "$type:$id"
        ServerItemRef.parse(id)?.let { ref ->
            loadServerMeta(requestKey, ref, caller)
            return
        }
        val currentState = _uiState.value
        val mdbListSettings = MdbListSettingsRepository.snapshot()
        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(mdbListSettings)

        cachedMetaByRequestKey[requestKey]?.let { cachedEntry ->
            recordCache(caller, "hit")
            cachedEntry.metaScreenMeta
                ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
                ?.let { cachedMeta ->
                    _uiState.value = MetaDetailsUiState(meta = cachedMeta.withUnreleasedFilter())
                    activeRequestKey = requestKey
                    return
                }

            val cachedBaseMeta = cachedEntry.baseMeta
            if (!shouldEnrichForMetaScreen(cachedBaseMeta, id, mdbListSettings)) {
                _uiState.value = MetaDetailsUiState(meta = cachedBaseMeta.withUnreleasedFilter())
                activeRequestKey = requestKey
                return
            }

            if (currentState.isLoading && activeRequestKey == requestKey) {
                recordCache(caller, "in_flight")
                return
            }

            activeRequestKey = requestKey
            _uiState.value = MetaDetailsUiState(
                isLoading = true,
                meta = cachedBaseMeta,
            )

            scope.launch {
                val enrichedMeta = withContext(Dispatchers.Default) {
                    enrichForMetaScreen(
                        requestKey = requestKey,
                        meta = cachedBaseMeta,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        settings = mdbListSettings,
                        settingsFingerprint = metaScreenSettingsFingerprint,
                    )
                }
                _uiState.value = MetaDetailsUiState(meta = enrichedMeta.withUnreleasedFilter())
                activeRequestKey = requestKey
            }.reportLoadCancellation(caller)
            return
        }

        if (currentState.meta?.type == type && currentState.meta.id == id && !currentState.isLoading) {
            recordCache(caller, "hit")
            activeRequestKey = requestKey
            return
        }

        if (currentState.isLoading && activeRequestKey == requestKey) {
            recordCache(caller, "in_flight")
            return
        }

        activeRequestKey = requestKey
        _uiState.value = MetaDetailsUiState(isLoading = true)
        recordCache(caller, "miss")

        val selection = CalendarRuntimeRepository.selection.value
        val allowSeriesFallback = selection != null && CalendarRuntimeRepository.isReady(selection)
        val isCurrent = {
            activeRequestKey == requestKey &&
                (!allowSeriesFallback || (selection != null && CalendarRuntimeRepository.isReady(selection)))
        }
        scope.launch {
            val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
            val manifests = findReadyMetaManifests(type = type, id = metaLookupId)
            if (!isCurrent()) return@launch

            if (manifests.isEmpty()) {
                val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id, caller = caller)
                if (tmdbMeta != null) {
                    publishLoadedMeta(
                        requestKey = requestKey,
                        meta = tmdbMeta,
                        fallbackItemId = id,
                        fallbackItemType = type,
                        mdbListSettings = mdbListSettings,
                        metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                        isCurrent = isCurrent,
                    )
                    return@launch
                }
                if (!isCurrent()) return@launch

                log.w { "No addon provides metadata for the requested item" }
                _uiState.value = MetaDetailsUiState(
                    errorMessage = getString(Res.string.details_no_addon_meta),
                )
                activeRequestKey = null
                return@launch
            }

            val result = resolveMetaFromManifests(
                type, manifests, allowSeriesFallback, isCurrent,
                isOriginCurrent = { origin -> origin.selection == selection && isEmbeddedOriginCurrent(origin) },
            ) { manifest ->
                withContext(Dispatchers.Default) {
                    tryFetchMeta(manifest, type, metaLookupId, includeMdbList = false, caller = caller)
                }
            }
            if (result != null) {
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = result,
                    fallbackItemId = metaLookupId,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    isCurrent = isCurrent,
                )
                return@launch
            }

            if (!isCurrent()) return@launch
            val tmdbMeta = tryFetchTmdbFallbackMeta(type = type, id = id, caller = caller)
            if (tmdbMeta != null) {
                publishLoadedMeta(
                    requestKey = requestKey,
                    meta = tmdbMeta,
                    fallbackItemId = id,
                    fallbackItemType = type,
                    mdbListSettings = mdbListSettings,
                    metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
                    isCurrent = isCurrent,
                )
                return@launch
            }
            if (!isCurrent()) return@launch

            _uiState.value = MetaDetailsUiState(
                errorMessage = getString(Res.string.details_load_failed_all_addons),
            )
            activeRequestKey = null
        }.reportLoadCancellation(caller)
    }

    private fun Job.reportLoadCancellation(caller: MetadataCaller) {
        if (!InAppLogger.isEnabled) return
        invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                PerformanceLog.event("Metadata", caller.name, "load_request", "outcome=cancelled")
            }
        }
    }

    fun peek(type: String, id: String): MetaDetails? {
        val requestKey = "$type:$id"
        val currentMeta = _uiState.value.meta?.takeIf { it.type == type && it.id == id }
        if (currentMeta != null) return currentMeta

        val metaScreenSettingsFingerprint = buildMetaScreenSettingsFingerprint(MdbListSettingsRepository.snapshot())
        val cachedEntry = cachedMetaByRequestKey[requestKey] ?: return null
        val cachedMeta = cachedEntry.metaScreenMeta
            ?.takeIf { cachedEntry.metaScreenSettingsFingerprint == metaScreenSettingsFingerprint }
            ?: cachedEntry.baseMeta
        return cachedMeta.withUnreleasedFilter()
    }

    fun clear() {
        _episodeTextGeneration.value += 1L
        activeRequestKey = null
        cachedMetaByRequestKey.clear()
        _uiState.value = MetaDetailsUiState()
    }

    suspend fun fetch(
        type: String,
        id: String,
        cacheResult: Boolean = true,
        bypassCache: Boolean = false,
        caller: MetadataCaller = MetadataCaller.Other,
    ): MetaDetails? {
        val requestKey = "$type:$id"
        if (!bypassCache) cachedMetaByRequestKey[requestKey]?.let {
            recordCache(caller, "hit")
            return it.baseMeta
        }
        recordCache(caller, if (bypassCache) "bypass" else "miss")
        return try {
            fetchUncached(type, id, requestKey, cacheResult, caller)
        } catch (error: CancellationException) {
            if (InAppLogger.isEnabled) PerformanceLog.event("Metadata", caller.name, "fetch_request", "outcome=cancelled")
            throw error
        }
    }

    private fun recordCache(caller: MetadataCaller, result: String) {
        if (InAppLogger.isEnabled) PerformanceLog.event("Metadata", caller.name, "cache", "result=$result count=1")
    }

    private suspend fun fetchUncached(
        type: String,
        id: String,
        requestKey: String,
        cacheResult: Boolean,
        caller: MetadataCaller,
    ): MetaDetails? {
        ServerItemRef.parse(id)?.let { ref ->
            return runCatching {
                PerformanceLog.measure("Metadata", caller.name, "server_fetch") { ServerCatalog.details(ref).meta }
            }.onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.also { if (cacheResult) cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = it) }
        }

        val selection = CalendarRuntimeRepository.selection.value
        val allowSeriesFallback = selection != null && CalendarRuntimeRepository.isReady(selection)
        val isCurrent = {
            !allowSeriesFallback || (selection != null && CalendarRuntimeRepository.isReady(selection))
        }
        val metaLookupId = resolveMetaLookupId(itemId = id, itemType = type)
        val manifests = findReadyMetaManifests(type = type, id = metaLookupId)
        if (!isCurrent()) throw CancellationException("Metadata selection changed")

        val meta = resolveMetaFromManifests(
            type, manifests, allowSeriesFallback, isCurrent,
            isOriginCurrent = { origin -> origin.selection == selection && isEmbeddedOriginCurrent(origin) },
        ) { manifest ->
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                tryFetchMeta(manifest, type, metaLookupId, includeMdbList = false, caller = caller)
            }
        }
        if (!isCurrent()) throw CancellationException("Metadata selection changed")
        return (meta ?: tryFetchTmdbFallbackMeta(type = type, id = id, caller = caller))?.also { result ->
            if (!isCurrent()) throw CancellationException("Metadata selection changed")
            if (cacheResult) {
                cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = result)
            }
        }
    }

    private fun loadServerMeta(requestKey: String, ref: ServerItemRef, caller: MetadataCaller) {
        if (_uiState.value.isLoading && activeRequestKey == requestKey) return
        activeRequestKey = requestKey
        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = cachedMetaByRequestKey[requestKey]?.baseMeta,
        )
        scope.launch {
            val result = runCatching {
                PerformanceLog.measure("Metadata", caller.name, "server_fetch") { ServerCatalog.details(ref) }
            }
            if (activeRequestKey != requestKey) return@launch
            result.fold(
                onSuccess = { details ->
                    val meta = details.meta
                    ServerUserStateProjection.apply(details)
                    cachedMetaByRequestKey[requestKey] = CachedMetaEntry(baseMeta = meta)
                    _uiState.value = MetaDetailsUiState(meta = meta)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    log.w { "Server details failed: ${error.serverFailure()}" }
                    val cached = cachedMetaByRequestKey[requestKey]?.baseMeta
                    _uiState.value = MetaDetailsUiState(
                        meta = cached,
                        errorMessage = if (cached == null) getString(error.serverFailure().message()) else null,
                    )
                    if (cached == null) activeRequestKey = null
                },
            )
        }.reportLoadCancellation(caller)
    }

    private const val FETCH_TIMEOUT_MS = 5_000L
    private const val METADATA_PROVIDER_READY_TIMEOUT_MS = 10_000L
    private const val TMDB_ENRICH_TIMEOUT_MS = 5_000L
    private const val MDBLIST_ENRICH_TIMEOUT_MS = 5_000L

    private suspend fun tryFetchMeta(
        manifest: AddonManifest,
        type: String,
        id: String,
        includeMdbList: Boolean,
        caller: MetadataCaller,
    ): MetaDetails? {
        val embeddedSelection = CalendarRuntimeRepository.selection.value
        val url = buildAddonResourceUrl(
            manifestUrl = manifest.transportUrl,
            resource = "meta",
            type = type,
            id = id,
        )

        return try {
            TmdbSettingsRepository.ensureLoaded()
            val payload = PerformanceLog.measure("Metadata", caller.name, "addon_fetch") {
                fetchAddonResponseText(url)
            }
            val result = PerformanceLog.measure("Metadata", caller.name, "parse") {
                val parsed = MetaDetailsParser.parse(payload, embeddedSourceName = manifest.name)
                if (embeddedSelection != null && parsed.videos.any { it.streams.isNotEmpty() } &&
                    CalendarRuntimeRepository.isReady(embeddedSelection) &&
                    AddonRepository.uiState.value.addons.enabledAddons().any { it.manifest == manifest }
                ) parsed.copy(embeddedMetadataOrigin = EmbeddedMetadataOrigin(embeddedSelection, manifest, type, id))
                else parsed
            }
            val tmdbEnriched = withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                TmdbMetadataService.enrichMeta(
                    meta = result,
                    fallbackItemId = id,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            } ?: result
            val enriched = if (includeMdbList) {
                MdbListSettingsRepository.ensureLoaded()
                withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
                    MdbListMetadataService.enrichMeta(
                        meta = tmdbEnriched,
                        fallbackItemId = id,
                        settings = MdbListSettingsRepository.snapshot(),
                    )
                } ?: tmdbEnriched
            } else {
                tmdbEnriched
            }
            enriched
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.e { "Metadata fetch or parse failed" }
            null
        }
    }

    private suspend fun findReadyMetaManifests(type: String, id: String): List<AddonManifest> {
        AddonRepository.initialize()

        findMetaManifests(AddonRepository.uiState.value, type, id).takeIf { it.isNotEmpty() }?.let { return it }

        if (!AddonRepository.uiState.value.hasPendingEnabledAddonManifests()) {
            return emptyList()
        }

        val readyState = withTimeoutOrNull(METADATA_PROVIDER_READY_TIMEOUT_MS) {
            AddonRepository.uiState.first { state ->
                findMetaManifests(state, type, id).isNotEmpty() ||
                    !state.hasPendingEnabledAddonManifests()
            }
        } ?: AddonRepository.uiState.value

        return findMetaManifests(readyState, type, id)
    }

    private fun findMetaManifests(state: com.nuvio.app.features.addons.AddonsUiState, type: String, id: String): List<AddonManifest> =
        state.addons
            .enabledAddons()
            .mapNotNull { it.manifest }
            .filter { manifest -> manifest.supportsResource("meta", type, id) }

    private fun com.nuvio.app.features.addons.AddonsUiState.hasPendingEnabledAddonManifests(): Boolean =
        addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }

    private suspend fun resolveMetaLookupId(itemId: String, itemType: String): String {
        val tmdbId = itemId
            .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?: return itemId

        return withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = itemType)
        }
            ?.takeIf { it.isNotBlank() }
            ?: itemId
    }

    private suspend fun tryFetchTmdbFallbackMeta(type: String, id: String, caller: MetadataCaller): MetaDetails? =
        PerformanceLog.measure("Metadata", caller.name, "tmdb_fallback") {
            withTimeoutOrNull(TMDB_ENRICH_TIMEOUT_MS) {
                TmdbMetadataService.fetchStandaloneMeta(
                    type = type,
                    id = id,
                    settings = TmdbSettingsRepository.snapshot(),
                )
            }
        }

    private suspend fun publishLoadedMeta(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        mdbListSettings: com.nuvio.app.features.mdblist.MdbListSettings,
        metaScreenSettingsFingerprint: String,
        isCurrent: () -> Boolean = { true },
    ) {
        if (!isCurrent()) return
        val cachedEntry = CachedMetaEntry(baseMeta = meta)
        cachedMetaByRequestKey[requestKey] = cachedEntry

        if (!shouldEnrichForMetaScreen(meta, fallbackItemId, mdbListSettings)) {
            _uiState.value = MetaDetailsUiState(meta = meta.withUnreleasedFilter())
            activeRequestKey = requestKey
            return
        }

        _uiState.value = MetaDetailsUiState(
            isLoading = true,
            meta = meta,
        )
        val enrichedMeta = withContext(Dispatchers.Default) {
            enrichForMetaScreen(
                requestKey = requestKey,
                meta = meta,
                fallbackItemId = fallbackItemId,
                fallbackItemType = fallbackItemType,
                settings = mdbListSettings,
                settingsFingerprint = metaScreenSettingsFingerprint,
                cacheResult = false,
            )
        }
        if (!isCurrent()) return
        cachedMetaByRequestKey[requestKey] = cachedEntry.copy(
            metaScreenMeta = enrichedMeta,
            metaScreenSettingsFingerprint = metaScreenSettingsFingerprint,
        )
        _uiState.value = MetaDetailsUiState(meta = enrichedMeta.withUnreleasedFilter())
        activeRequestKey = requestKey
    }

    private suspend fun enrichForMetaScreen(
        requestKey: String,
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
        settingsFingerprint: String,
        cacheResult: Boolean = true,
    ): MetaDetails {
        val mdbListEnrichedMeta = withTimeoutOrNull(MDBLIST_ENRICH_TIMEOUT_MS) {
            MdbListMetadataService.enrichMeta(
                meta = meta,
                fallbackItemId = fallbackItemId,
                settings = settings,
            )
        } ?: meta
        val enrichedMeta = applyMoreLikeThisSource(
            meta = mdbListEnrichedMeta,
            fallbackItemId = fallbackItemId,
            fallbackItemType = fallbackItemType,
        )

        if (cacheResult) {
            cachedMetaByRequestKey[requestKey] = cachedMetaByRequestKey[requestKey]
                ?.copy(
                    metaScreenMeta = enrichedMeta,
                    metaScreenSettingsFingerprint = settingsFingerprint,
                )
                ?: CachedMetaEntry(
                    baseMeta = meta,
                    metaScreenMeta = enrichedMeta,
                    metaScreenSettingsFingerprint = settingsFingerprint,
                )
        }

        return enrichedMeta
    }

    private suspend fun applyMoreLikeThisSource(
        meta: MetaDetails,
        fallbackItemId: String,
        fallbackItemType: String,
    ): MetaDetails {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED

        // Simkl source
        if (shouldUseSimklMoreLikeThis(trackingSettings.moreLikeThisSource) &&
            supportsMoreLikeThis(meta, fallbackItemType)
        ) {
            val items = runCatching {
                com.nuvio.app.features.simkl.SimklRelatedRepository.getRelated(
                    meta = meta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Simkl related titles for ${meta.id}: ${error.message}" }
            }.getOrDefault(emptyList())

            return meta.copy(
                moreLikeThis = items,
                moreLikeThisSource = MoreLikeThisSource.SIMKL.takeIf { items.isNotEmpty() },
            )
        }

        // Trakt source
        val shouldUseTrakt = shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) && supportsMoreLikeThis(meta, fallbackItemType)

        if (shouldUseTrakt) {
            val items = runCatching {
                TraktRelatedRepository.getRelated(
                    meta = meta,
                    fallbackItemId = fallbackItemId,
                    fallbackItemType = fallbackItemType,
                )
            }.onFailure { error ->
                log.w { "Failed to load Trakt related titles for ${meta.id}: ${error.message}" }
            }.getOrDefault(emptyList())

            return meta.copy(
                moreLikeThis = items,
                moreLikeThisSource = MoreLikeThisSource.TRAKT.takeIf { items.isNotEmpty() },
            )
        }

        val tmdbSettings = TmdbSettingsRepository.snapshot()
        if (!tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis) {
            return meta.copy(moreLikeThis = emptyList(), moreLikeThisSource = null)
        }

        return meta.copy(
            moreLikeThisSource = MoreLikeThisSource.TMDB.takeIf { meta.moreLikeThis.isNotEmpty() },
        )
    }

    private fun shouldFetchMdbListOnMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean = MdbListMetadataService.shouldFetchForMeta(
        meta = meta,
        fallbackItemId = fallbackItemId,
        settings = settings,
    )

    private fun shouldEnrichForMetaScreen(
        meta: MetaDetails,
        fallbackItemId: String,
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): Boolean {
        if (shouldFetchMdbListOnMetaScreen(meta, fallbackItemId, settings)) return true
        return shouldApplyMoreLikeThisSource(meta)
    }

    private fun shouldApplyMoreLikeThisSource(meta: MetaDetails): Boolean {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()

        val trackingSettings = TrackingSettingsRepository.uiState.value
        val isTraktAuthenticated = TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return shouldUseTraktMoreLikeThis(
            isAuthenticated = isTraktAuthenticated,
            source = trackingSettings.moreLikeThisSource,
        ) || !tmdbSettings.enabled || !tmdbSettings.useMoreLikeThis || meta.moreLikeThisSource == null && meta.moreLikeThis.isNotEmpty()
    }

    private fun buildMetaScreenSettingsFingerprint(
        settings: com.nuvio.app.features.mdblist.MdbListSettings,
    ): String {
        TrackingSettingsRepository.ensureLoaded()
        TraktAuthRepository.ensureLoaded()
        TmdbSettingsRepository.ensureLoaded()
        val providers = settings.enabledProvidersInPriorityOrder().joinToString(",")
        val trackingSettings = TrackingSettingsRepository.uiState.value
        val traktAuthMode = TraktAuthRepository.uiState.value.mode
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        return buildString {
            append("${settings.enabled}:${settings.apiKey.trim()}:$providers")
            append("|mdblist_account=${settings.accountScope.takeUnless { settings.hasApiKey }}")
            append("|more_like=${trackingSettings.moreLikeThisSource}:$traktAuthMode")
            append("|tmdb=${tmdbSettings.enabled}:${tmdbSettings.useMoreLikeThis}:${tmdbSettings.language}")
        }
    }

    private fun supportsMoreLikeThis(meta: MetaDetails, fallbackItemType: String): Boolean =
        normalizeMoreLikeThisType(meta.type) != null || normalizeMoreLikeThisType(fallbackItemType) != null

    private fun shouldUseSimklMoreLikeThis(source: MoreLikeThisSourcePreference): Boolean {
        if (source != MoreLikeThisSourcePreference.SIMKL) return false
        com.nuvio.app.features.simkl.SimklAuthRepository.ensureLoaded()
        return com.nuvio.app.features.simkl.SimklAuthRepository.isAuthenticated.value
    }

    /**
     * Keep the preferred addon's metadata, but obtain displayable episodes from
     * a later provider when needed. Never mix different title identities or
     * attach an embedded-stream receipt to episodes from another provider.
     */
    internal suspend fun <T> resolveMetaFromManifests(
        requestedType: String,
        manifests: List<T>,
        allowSeriesFallback: Boolean = true,
        isCurrent: () -> Boolean = { true },
        isOriginCurrent: (EmbeddedMetadataOrigin) -> Boolean = { true },
        fetchMeta: suspend (T) -> MetaDetails?,
    ): MetaDetails? {
        val isSeries = normalizeMoreLikeThisType(requestedType) == "series"
        var preferred: MetaDetails? = null
        for (manifest in manifests) {
            if (!isCurrent()) throw CancellationException("Metadata selection changed")
            val meta = fetchMeta(manifest)
            if (!isCurrent()) throw CancellationException("Metadata selection changed")
            if (meta == null) continue
            if (!isSeries || !allowSeriesFallback) return meta
            val series = if (meta.type == "series") meta else meta.copy(type = "series")
            if (series.groupedEpisodesForDisplay().isEmpty()) {
                if (preferred == null) {
                    // Do not discard a working embedded-only response to fill a list.
                    if (meta.videos.any { it.streams.isNotEmpty() }) return meta
                    preferred = meta
                }
                continue
            }
            val first = preferred ?: return series
            if (first.id != series.id ||
                normalizeMoreLikeThisType(first.type) != "series" ||
                normalizeMoreLikeThisType(meta.type) != "series" ||
                (first.imdbId != null && series.imdbId != null && first.imdbId != series.imdbId)
            ) continue
            val hasEmbeddedStreams = series.videos.any { it.streams.isNotEmpty() }
            val origin = series.embeddedMetadataOrigin
            if (hasEmbeddedStreams && (origin == null || meta.type != series.type ||
                    origin.type != series.type || !isOriginCurrent(origin))
            ) continue
            return first.copy(
                type = "series",
                name = first.name.ifBlank { series.name },
                poster = first.poster?.takeIf { it.isNotBlank() } ?: series.poster,
                background = first.background?.takeIf { it.isNotBlank() } ?: series.background,
                logo = first.logo?.takeIf { it.isNotBlank() } ?: series.logo,
                description = first.description?.takeIf { it.isNotBlank() } ?: series.description,
                imdbId = first.imdbId?.takeIf { it.isNotBlank() } ?: series.imdbId,
                defaultVideoId = first.defaultVideoId?.takeIf { it.isNotBlank() } ?: series.defaultVideoId,
                videos = series.videos,
                seasonPosters = series.seasonPosters + first.seasonPosters,
                hasScheduledVideos = first.hasScheduledVideos || series.hasScheduledVideos,
                embeddedMetadataOrigin = origin.takeIf { hasEmbeddedStreams },
            )
        }
        return preferred
    }

    private fun isEmbeddedOriginCurrent(origin: EmbeddedMetadataOrigin): Boolean =
        CalendarRuntimeRepository.isReady(origin.selection) &&
            AddonRepository.uiState.value.addons.enabledAddons().any { it.manifest == origin.manifest }

    private fun normalizeMoreLikeThisType(value: String?): String? =
        when (value?.trim()?.lowercase()) {
            "movie", "film" -> "movie"
            "series", "show", "tv", "tvshow" -> "series"
            else -> null
        }

    private fun MetaDetails.withUnreleasedFilter(): MetaDetails {
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.DETAILS)
        }
        val base = withCustomPosterUrls(posterPattern)
        if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return base
        val todayIsoDate = CurrentDateProvider.todayIsoDate()
        val releasedMoreLikeThis = base.moreLikeThis.filterReleasedItems(todayIsoDate)
        return base.copy(
            moreLikeThis = releasedMoreLikeThis,
            moreLikeThisSource = base.moreLikeThisSource.takeIf { releasedMoreLikeThis.isNotEmpty() },
            collectionItems = base.collectionItems.filterReleasedItems(todayIsoDate),
        )
    }

   
    /** Refresh only the admitted originating metadata endpoint; never mutate the shared cache. */
    internal suspend fun refreshEmbeddedStreams(
        type: String,
        parentMetaId: String?,
        videoId: String,
        season: Int?,
        episode: Int?,
    ): List<StreamItem>? {
        val parentId = parentMetaId ?: videoId
        val previous = peek(type, parentId) ?: return null
        val origin = previous.embeddedMetadataOrigin ?: return null
        val target = selectEmbeddedRefreshVideo(previous, parentId, videoId, season, episode) ?: return null
        if (target.streams.isEmpty() || !target.available) return null
        fun current(): Boolean = origin.type == type && previous.type == type &&
            CalendarRuntimeRepository.isReady(origin.selection) &&
            AddonRepository.uiState.value.addons.enabledAddons().any { it.manifest == origin.manifest }
        if (!current()) return null
        val fresh = try {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                val url = buildAddonResourceUrl(origin.manifest.transportUrl, "meta", origin.type, origin.lookupId)
                val payload = fetchAddonResponseText(url, forceRefresh = true)
                MetaDetailsParser.parse(payload, embeddedSourceName = origin.manifest.name)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        if (!current() || fresh.id != previous.id || fresh.type != previous.type) return null
        return selectEmbeddedRefreshVideo(fresh, previous.id, target.id, target.season, target.episode)
            ?.takeIf { it.id == target.id && it.season == target.season && it.episode == target.episode && it.available }
            ?.streams
    }

    fun findEmbeddedStreams(videoId: String): List<com.nuvio.app.features.streams.StreamItem> {
        val meta = _uiState.value.meta ?: return emptyList()
        val videosWithStreams = meta.videos.filter { it.streams.isNotEmpty() }
        if (videosWithStreams.isEmpty()) return emptyList()

        val directMatch = videosWithStreams.firstOrNull { it.id == videoId }
        if (directMatch != null) return directMatch.streams

        val parts = videoId.split(":")
        if (parts.size >= 3) {
            val season = parts[parts.size - 2].toIntOrNull()
            val episode = parts[parts.size - 1].toIntOrNull()
            if (season != null && episode != null) {
                val episodeMatch = videosWithStreams.firstOrNull { it.season == season && it.episode == episode }
                if (episodeMatch != null) return episodeMatch.streams
            }
        }

        val prefixMatch = videosWithStreams.firstOrNull { it.id.startsWith("$videoId:") }
        if (prefixMatch != null) return prefixMatch.streams

        if (videoId == meta.id && videosWithStreams.size == 1) {
            return videosWithStreams.first().streams
        }

        if (videoId == meta.id && videosWithStreams.isNotEmpty()) {
            return videosWithStreams.flatMap { it.streams }
        }

        return emptyList()
    }
}

/** A scoped metadata snapshot has already been selected by the caller. Never flatten all episodes. */
internal fun selectEmbeddedRefreshVideo(
    meta: MetaDetails,
    parentId: String,
    videoId: String,
    season: Int?,
    episode: Int?,
): MetaVideo? {
    val exact = meta.videos.filter { it.id == videoId }
    if (exact.isNotEmpty()) return exact.singleOrNull()?.takeIf {
        (season == null || it.season == season) && (episode == null || it.episode == episode)
    }
    if (meta.id != parentId) return null
    if (meta.type == "movie" && videoId == meta.id) return meta.videos.singleOrNull()
    if (season == null || episode == null || !videoId.startsWith("$parentId:")) return null
    return meta.videos.filter { it.season == season && it.episode == episode }.singleOrNull()
}
