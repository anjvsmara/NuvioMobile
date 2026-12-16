package com.nuvio.app.features.simkl

import co.touchlab.kermit.Logger
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object SimklAuthRepository : TrackingAuthProvider {
    private val log = Logger.withTag("SimklAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val authorizationMutex = Mutex()

    private val _uiState = MutableStateFlow(SimklAuthUiState())
    val uiState: StateFlow<SimklAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.SIMKL,
        displayName = "Simkl",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.RATINGS,
        ),
    )

    private var hasLoaded = false
    private var storedState = SimklStoredAuthState()
    private var accessToken: String? = null
    private var refreshToken: String? = null
    private var sessionGeneration = 0L
    // Presentation-only identity; no credentials exposed or persisted.
    private val _bookmarkSession = MutableStateFlow<SimklBookmarkSession?>(null)
    internal val bookmarkSession = _bookmarkSession.asStateFlow()

    internal fun isBookmarkSessionCurrent(session: SimklBookmarkSession, accountId: Long? = null): Boolean =
        _bookmarkSession.value === session && sameSession(session.generation, session.profileId) &&
            !accessToken.isNullOrBlank() && !storedState.hasPendingAuthorization &&
            (accountId == null || storedState.accountId == null || storedState.accountId == accountId)

    internal suspend fun verifyBookmarkAccount(session: SimklBookmarkSession): Long? {
        if (!isBookmarkSessionCurrent(session)) return null
        val response = SimklApi.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.POST,
                path = "/users/settings",
                retryPolicy = SimklRetryPolicy.NEVER,
            ),
        )
        if (!isBookmarkSessionCurrent(session)) return null
        val account = json.decodeFromString<SimklUserSettingsResponse>(response.body).account?.id
            ?.takeIf { it > 0L } ?: return null
        return account.takeIf { isBookmarkSessionCurrent(session, it) }
    }
    private var refreshRetryAt = 0L

    init {
        TrackingProviderRegistry.register(this)
    }

    override fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    override fun onProfileChanged() {
        loadFromDisk()
    }

    override fun clearLocalState() {
        SimklRewatchConsentRepository.clear()
        _bookmarkSession.value = null
        sessionGeneration++
        hasLoaded = false
        storedState = SimklStoredAuthState()
        accessToken = null
        refreshToken = null
        refreshRetryAt = 0L
        publish()
    }

    override fun removeStoredProfile(profileId: Int) {
        SimklAuthStorage.removeProfile(profileId)
    }

    fun snapshot(): SimklAuthUiState {
        ensureLoaded()
        return uiState.value
    }

    fun hasRequiredCredentials(): Boolean = SimklConfig.CLIENT_ID.isNotBlank()

    fun onConnectRequested(): String? {
        ensureLoaded()
        if (!hasRequiredCredentials()) {
            publish(error = SimklAuthError.MISSING_CLIENT_ID)
            return null
        }

        _bookmarkSession.value = null
        sessionGeneration++
        val material = generateSimklPkceMaterial()
        SimklAuthStorage.saveCodeVerifier(material.verifier)
        storedState = storedState.copy(
            pendingAuthorizationState = material.state,
            pendingAuthorizationStartedAtEpochMs = SimklPlatformClock.nowEpochMs(),
        )
        persistMetadata()
        publish(error = null)
        return authorizationUrl(material)
    }

    fun pendingAuthorizationUrl(): String? {
        ensureLoaded()
        val state = storedState.pendingAuthorizationState?.takeIf(String::isNotBlank) ?: return null
        val verifier = SimklAuthStorage.loadCodeVerifier()?.takeIf(String::isNotBlank) ?: run {
            clearPendingAuthorization()
            persistMetadata()
            publish(error = SimklAuthError.AUTHORIZATION_EXPIRED)
            return null
        }
        if (isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
        ) {
            clearPendingAuthorization()
            persistMetadata()
            publish(error = SimklAuthError.AUTHORIZATION_EXPIRED)
            return null
        }
        return authorizationUrl(
            SimklPkceMaterial(
                verifier = verifier,
                challenge = SimklPkceCrypto.sha256(verifier.encodeToByteArray()).base64UrlWithoutPadding(),
                state = state,
            ),
        )
    }

    fun onCancelAuthorization() {
        ensureLoaded()
        _bookmarkSession.value = null
        sessionGeneration++
        clearPendingAuthorization()
        persistMetadata()
        publish(error = null)
    }

    override fun handleAuthCallback(url: String): Boolean {
        ensureLoaded()
        return when (val callback = parseSimklAuthCallback(url, SimklConfig.REDIRECT_URI)) {
            SimklAuthCallback.NotSimkl -> false
            SimklAuthCallback.Invalid -> {
                clearPendingAuthorization()
                persistMetadata()
                publish(error = SimklAuthError.INVALID_CALLBACK)
                true
            }
            is SimklAuthCallback.AuthorizationCode -> {
                scope.launch { completeAuthorization(callback) }
                true
            }
        }
    }

    fun onDisconnectRequested() {
        ensureLoaded()
        val revokeToken = refreshToken ?: accessToken
        invalidateCredentials(null)
        if (revokeToken != null) scope.launch {
            try { SimklOAuthV2.revoke(revokeToken) }
            catch (error: CancellationException) { throw error }
            catch (_: Throwable) { log.w { "SIMKL revocation unavailable" } }
        }
    }

    private fun sameSession(generation: Long, profile: Int): Boolean =
        generation == sessionGeneration && profile == ProfileRepository.activeProfileId

    internal fun quotaRequestIdentity(): Pair<Int, Long> {
        ensureLoaded()
        return ProfileRepository.activeProfileId to sessionGeneration
    }

    internal suspend fun authorizedAccessToken(): String? = refreshAccessTokenIfNeeded(null)

    internal suspend fun refreshAfterUnauthorized(rejected: String): String? =
        refreshAccessTokenIfNeeded(rejected)

    private suspend fun refreshAccessTokenIfNeeded(rejected: String?): String? = authorizationMutex.withLock {
        ensureLoaded()
        val current = accessToken ?: return@withLock null
        val now = SimklPlatformClock.nowEpochMs()
        // Never retry a request using credentials belonging to a newly selected profile.
        if (rejected != null && current != rejected) return@withLock null
        if (rejected == null && !simklNeedsRefresh(storedState.tokenExpiresAtEpochMs, now)) return@withLock current
        val validAccess = storedState.tokenExpiresAtEpochMs?.let { now < it } == true
        val refresh = refreshToken
        if (refresh.isNullOrBlank() || storedState.refreshExpiresAtEpochMs?.let { now >= it } == true) {
            if (validAccess && rejected == null) return@withLock current
            invalidateCredentials(SimklAuthError.AUTHORIZATION_EXPIRED)
            return@withLock null
        }
        if (now < refreshRetryAt) {
            if (validAccess && rejected == null) return@withLock current
            throw SimklApiException(null, "refresh_temporarily_unavailable", "SIMKL session refresh temporarily unavailable")
        }
        val generation = sessionGeneration
        val profile = ProfileRepository.activeProfileId
        try {
            val token = SimklOAuthV2.token(simklRefreshForm(SimklConfig.CLIENT_ID, refresh))
            if (!sameSession(generation, profile)) return@withLock null
            storeV2Token(token, refresh)
            publish(error = null)
            accessToken
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (!sameSession(generation, profile)) return@withLock null
            if (error is SimklV2OAuthException && error.requiresReconnect) {
                invalidateCredentials(SimklAuthError.AUTHORIZATION_REVOKED)
                return@withLock null
            }
            refreshRetryAt = SimklPlatformClock.nowEpochMs() + 60_000L
            if (validAccess && rejected == null && storedState.tokenExpiresAtEpochMs?.let { SimklPlatformClock.nowEpochMs() < it } == true) {
                return@withLock current
            }
            throw SimklApiException(null, "refresh_temporarily_unavailable", "SIMKL session refresh temporarily unavailable")
        }
    }

    private fun storeV2Token(token: SimklV2Token, existingRefresh: String? = null) {
        val refresh = token.refreshToken?.takeIf(String::isNotBlank) ?: existingRefresh
        require(!refresh.isNullOrBlank()) { "Missing SIMKL refresh token" }
        require((token.scope == null && existingRefresh != null) || token.hasWriteScope()) { "SIMKL write permission required" }
        val now = SimklPlatformClock.nowEpochMs()
        SimklAuthStorage.saveRefreshToken(refresh)
        SimklAuthStorage.saveAccessToken(token.accessToken)
        refreshToken = refresh
        accessToken = token.accessToken
        refreshRetryAt = 0L
        storedState = storedState.copy(
            tokenExpiresAtEpochMs = token.expiresAt(now),
            refreshExpiresAtEpochMs = now + SIMKL_V2_REFRESH_LIFETIME_MS,
        )
        persistMetadata()
    }

    suspend fun refreshUserSettings(): String? {
        authorizedAccessToken() ?: return null
        return if (fetchAndStoreUserSettings()) storedState.username else null
    }

    suspend fun ensurePlanLoaded(expectedIdentity: Pair<Int, Long> = quotaRequestIdentity()): String? {
        val (profile, generation) = expectedIdentity
        if (quotaRequestIdentity() != expectedIdentity) return null
        authorizedAccessToken() ?: return null
        if (!sameSession(generation, profile)) return null
        if (!isSimklRewatchPlanEligible(storedState.accountType)) {
            fetchAndStoreUserSettings(expectedIdentity = expectedIdentity)
        }
        return storedState.accountType.takeIf { sameSession(generation, profile) }
    }

    internal fun markPlanAsFree(expectedIdentity: Pair<Int, Long>): Boolean {
        val (profile, generation) = expectedIdentity
        if (quotaRequestIdentity() != expectedIdentity || accessToken.isNullOrBlank()) return false
        if (!sameSession(generation, profile)) return false
        val current = storedState
        if (!isSimklRewatchPlanEligible(current.accountType)) return false
        storedState = current.copy(accountType = SIMKL_FREE_PLAN)
        persistMetadata()
        publish(error = null)
        return true
    }

    internal suspend fun synchronizeUserSettings(
        activityWatermark: String?,
        expectedIdentity: Pair<Int, Long> = quotaRequestIdentity(),
    ) {
        if (quotaRequestIdentity() != expectedIdentity) return
        authorizedAccessToken() ?: return
        if (quotaRequestIdentity() != expectedIdentity) return
        when (simklSettingsRefreshAction(storedState, activityWatermark)) {
            SimklSettingsRefreshAction.NONE -> Unit
            SimklSettingsRefreshAction.RECORD_WATERMARK -> {
                storedState = storedState.copy(settingsActivityWatermark = activityWatermark)
                persistMetadata()
            }
            SimklSettingsRefreshAction.FETCH -> {
                fetchAndStoreUserSettings(activityWatermark, expectedIdentity)
            }
        }
    }

    private suspend fun completeAuthorization(callback: SimklAuthCallback.AuthorizationCode) {
        val connected = authorizationMutex.withLock {
            publish(isLoading = true, error = null)
            val expectedState = storedState.pendingAuthorizationState
            val verifier = SimklAuthStorage.loadCodeVerifier()
            val isExpired = isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
            if (expectedState.isNullOrBlank() || verifier.isNullOrBlank() || isExpired) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.AUTHORIZATION_EXPIRED)
                return@withLock false
            }
            if (!constantTimeEquals(callback.state, expectedState)) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.INVALID_CALLBACK_STATE)
                return@withLock false
            }

            val generation = sessionGeneration
            val profile = ProfileRepository.activeProfileId
            val token = try {
                SimklOAuthV2.token(simklCodeForm(SimklConfig.CLIENT_ID, callback.code, verifier, SimklConfig.REDIRECT_URI))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                if (sameSession(generation, profile)) {
                    clearPendingAuthorization()
                    persistMetadata()
                    publish(isLoading = false, error = SimklAuthError.TOKEN_EXCHANGE_FAILED)
                }
                return@withLock false
            }
            if (!sameSession(generation, profile)) return@withLock false
            if (token.refreshToken.isNullOrBlank() || !token.hasWriteScope()) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.INVALID_TOKEN_RESPONSE)
                return@withLock false
            }
            _bookmarkSession.value = null
            storeV2Token(token)
            clearPendingAuthorization()
            persistMetadata()
            publish(isLoading = false, error = null)
            true
        }
        // Media requests may themselves need refresh; do not hold the auth mutex here.
        if (connected) {
            fetchAndStoreUserSettings()
            SimklSyncRepository.refreshAsync(
                intent = TrackingRefreshIntent.INVALIDATED,
                origin = SimklRefreshOrigin.AUTHORIZATION,
            )
        }
    }

    private suspend fun fetchAndStoreUserSettings(
        activityWatermark: String? = null,
        expectedIdentity: Pair<Int, Long> = quotaRequestIdentity(),
    ): Boolean {
        val (profile, generation) = expectedIdentity
        if (quotaRequestIdentity() != expectedIdentity) return false
        val response = try {
            SimklApi.client.execute(
                SimklApiRequest(
                    method = SimklHttpMethod.POST,
                    path = "/users/settings",
                    expectedIdentity = expectedIdentity,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w { "Failed to fetch Simkl user settings: ${error.message}" }
            return false
        }
        if (!sameSession(generation, profile)) return false
        val settings = runCatching { json.decodeFromString<SimklUserSettingsResponse>(response.body) }
            .getOrNull() ?: return false
        storedState = storedState.copy(
            username = settings.user?.name,
            accountId = settings.account?.id,
            accountType = settings.account?.type?.takeIf(String::isNotBlank)
                ?: storedState.accountType.takeIf { settings.account?.id == storedState.accountId },
            hasFetchedUserSettings = true,
            settingsActivityWatermark = activityWatermark ?: storedState.settingsActivityWatermark,
        )
        persistMetadata()
        publish(error = null)
        return true
    }

    private fun loadFromDisk() {
        SimklRewatchConsentRepository.clear()
        _bookmarkSession.value = null
        sessionGeneration++
        refreshRetryAt = 0L
        hasLoaded = true
        storedState = SimklAuthStorage.loadMetadataPayload()
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let { payload ->
                runCatching { json.decodeFromString<SimklStoredAuthState>(payload) }
                    .onFailure { error -> log.w { "Failed to parse Simkl auth metadata: ${error.message}" } }
                    .getOrNull()
            }
            ?: SimklStoredAuthState()
        accessToken = SimklAuthStorage.loadAccessToken()?.takeIf(String::isNotBlank)
        refreshToken = SimklAuthStorage.loadRefreshToken()?.takeIf(String::isNotBlank)
        // Old V1 grants cannot be upgraded. Retain expired V2 access tokens for refresh.
        if (accessToken != null && (!accessToken.orEmpty().startsWith("simkl_at_") || refreshToken.isNullOrBlank())) {
            invalidateCredentials(SimklAuthError.AUTHORIZATION_EXPIRED)
            return
        }
        if (storedState.hasPendingAuthorization && isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
        ) {
            clearPendingAuthorization()
            persistMetadata()
        }
        publish(error = null)
    }

    private fun invalidateCredentials(error: SimklAuthError?) {
        _bookmarkSession.value = null
        sessionGeneration++
        accessToken = null
        refreshToken = null
        refreshRetryAt = 0L
        SimklAuthStorage.saveAccessToken(null)
        SimklAuthStorage.saveRefreshToken(null)
        clearPendingAuthorization()
        storedState = SimklStoredAuthState()
        persistMetadata()
        SimklSyncRepository.clearLocalState()
        SimklRewatchConsentRepository.clear()
        publish(isLoading = false, error = error)
    }

    private fun clearPendingAuthorization() {
        SimklAuthStorage.saveCodeVerifier(null)
        storedState = storedState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtEpochMs = null,
        )
    }

    private fun persistMetadata() {
        SimklAuthStorage.saveMetadataPayload(json.encodeToString(storedState))
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        error: SimklAuthError? = _uiState.value.error,
    ) {
        val authenticated = !accessToken.isNullOrBlank()
        _isAuthenticated.value = authenticated
        _uiState.value = SimklAuthUiState(
            mode = when {
                authenticated -> SimklConnectionMode.CONNECTED
                storedState.hasPendingAuthorization -> SimklConnectionMode.AWAITING_APPROVAL
                else -> SimklConnectionMode.DISCONNECTED
            },
            credentialsConfigured = hasRequiredCredentials(),
            isLoading = isLoading,
            username = storedState.username,
            accountId = storedState.accountId,
            accountType = storedState.accountType,
            tokenExpiresAtEpochMs = storedState.tokenExpiresAtEpochMs,
            pendingAuthorizationStartedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
            error = error,
        )
        if (!authenticated || storedState.hasPendingAuthorization || isLoading) {
            _bookmarkSession.value = null
        } else {
            val current = _bookmarkSession.value
            if (current == null || !sameSession(current.generation, current.profileId)) {
                _bookmarkSession.value = SimklBookmarkSession(ProfileRepository.activeProfileId, sessionGeneration)
            }
        }
    }

    private fun authorizationUrl(material: SimklPkceMaterial): String =
        buildSimklAuthorizationUrl(
            clientId = SimklConfig.CLIENT_ID,
            redirectUri = SimklConfig.REDIRECT_URI,
            appName = SimklConfig.APP_NAME,
            appVersion = simklAppVersion,
            material = material,
        )

}

@Serializable
private data class SimklUserSettingsResponse(
    val user: SimklUser? = null,
    val account: SimklAccount? = null,
)

@Serializable
private data class SimklUser(
    val name: String? = null,
)

@Serializable
private data class SimklAccount(
    val id: Long? = null,
    val type: String? = null,
)
