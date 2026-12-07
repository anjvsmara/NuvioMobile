package com.nuvio.app.core.network

import kotlin.test.Test
import kotlin.test.assertEquals

class HttpCacheSourceTest {
    @Test
    fun distinguishesCacheValidationFromNetworkReplacement() {
        assertEquals("cache_only", httpCacheSource(hasCacheResponse = true, networkStatus = null))
        assertEquals("network_only", httpCacheSource(hasCacheResponse = false, networkStatus = 200))
        assertEquals("conditional", httpCacheSource(hasCacheResponse = true, networkStatus = 304))
        assertEquals("network_only", httpCacheSource(hasCacheResponse = true, networkStatus = 200))
        assertEquals("unknown", httpCacheSource(hasCacheResponse = false, networkStatus = null))
    }
}
