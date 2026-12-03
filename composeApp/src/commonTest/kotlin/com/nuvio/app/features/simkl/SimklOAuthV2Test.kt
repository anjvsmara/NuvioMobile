package com.nuvio.app.features.simkl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class SimklOAuthV2Test {
    @Test fun formAndExpiry() {
        val form = simklCodeForm("client", "code", "verifier", "nuvio://auth/simkl")
        assertTrue(form.contains("grant_type=authorization_code"))
        assertTrue(form.contains("redirect_uri=nuvio%3A%2F%2Fauth%2Fsimkl"))
        assertEquals("grant_type=refresh_token&client_id=client&refresh_token=refresh", simklRefreshForm("client", "refresh"))
        val token = SimklV2Token("access", "refresh", scope = "media:read media:write")
        assertTrue(token.hasWriteScope())
        assertFalse(token.copy(scope = "media:read").hasWriteScope())
        assertEquals(604800000L, token.expiresAt(0L))
        assertFalse(simklNeedsRefresh(token.expiresAt(0L), 0L))
        assertTrue(simklNeedsRefresh(token.expiresAt(0L), 6L * 86400000L))
        assertTrue(SimklV2OAuthException(400, "invalid_grant").requiresReconnect)
        assertFalse(SimklV2OAuthException(503, null).requiresReconnect)
    }
}
