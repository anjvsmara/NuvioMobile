package com.nuvio.app.features.simkl

import com.nuvio.app.features.addons.httpRequestRaw
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val SIMKL_V2_ACCESS_LIFETIME_SECONDS = 7L * 24 * 60 * 60
internal const val SIMKL_V2_REFRESH_LIFETIME_MS = 180L * 24 * 60 * 60 * 1000
internal const val SIMKL_V2_REFRESH_AHEAD_MS = 24L * 60 * 60 * 1000

internal fun simklOAuthForm(vararg values: Pair<String, String>): String =
    values.joinToString("&") { (key, value) -> key.encodeURLParameter() + "=" + value.encodeURLParameter() }

internal fun simklCodeForm(clientId: String, code: String, verifier: String, redirectUri: String): String =
    simklOAuthForm("grant_type" to "authorization_code", "client_id" to clientId,
        "code" to code, "code_verifier" to verifier, "redirect_uri" to redirectUri)

internal fun simklRefreshForm(clientId: String, refreshToken: String): String =
    simklOAuthForm("grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refreshToken)

internal fun simklNeedsRefresh(expiresAt: Long?, now: Long): Boolean =
    expiresAt == null || expiresAt - now <= SIMKL_V2_REFRESH_AHEAD_MS

@Serializable
internal data class SimklV2Token(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = SIMKL_V2_ACCESS_LIFETIME_SECONDS,
    val scope: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
) {
    fun hasWriteScope(): Boolean = scope.orEmpty().split(' ').contains("media:write")
    fun expiresAt(now: Long): Long = now + expiresIn.coerceIn(1L, SIMKL_V2_ACCESS_LIFETIME_SECONDS) * 1000L
}

@Serializable
private data class SimklV2OAuthError(val error: String? = null)

internal class SimklV2OAuthException(val status: Int, val code: String?) : Exception("SIMKL OAuth HTTP $status") {
    val requiresReconnect: Boolean get() = code == "invalid_grant" || code == "invalid_token"
}

/** Separate from the serialized media API: never recursively acquire its request mutex. */
internal object SimklOAuthV2 {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun post(path: String, form: String) = httpRequestRaw(
        method = "POST",
        url = SIMKL_API_BASE_URL + path,
        headers = simklRequestHeaders() + ("Content-Type" to "application/x-www-form-urlencoded"),
        body = form,
        maxResponseBodyBytes = 64 * 1024,
    )

    suspend fun token(form: String): SimklV2Token {
        val response = post("/oauth2/token", form)
        if (response.status !in 200..299) {
            val code = runCatching { json.decodeFromString<SimklV2OAuthError>(response.body).error }.getOrNull()
            throw SimklV2OAuthException(response.status, code)
        }
        return json.decodeFromString<SimklV2Token>(response.body).also {
            require(it.accessToken.isNotBlank() && it.expiresIn > 0) { "Invalid SIMKL token response" }
        }
    }

    suspend fun revoke(token: String) {
        post("/oauth2/revoke", simklOAuthForm("client_id" to SimklConfig.CLIENT_ID, "token" to token))
    }
}
