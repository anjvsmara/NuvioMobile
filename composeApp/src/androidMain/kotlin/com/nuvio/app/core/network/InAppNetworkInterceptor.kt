package com.nuvio.app.core.network

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.InAppLogLevel
import okhttp3.Interceptor
import okhttp3.Response
import kotlin.time.TimeSource

/** Observe existing requests, never read response bodies or credential/header values. */
internal class InAppNetworkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!InAppLogger.isEnabled) return chain.proceed(request)
        val start = TimeSource.Monotonic.markNow()
        val id = InAppLogger.nextExecutionId()
        InAppLogger.info("Network/HTTP", "request=$id stage=start")
        try {
            val response = chain.proceed(request)
            InAppLogger.emit(if (response.isSuccessful) InAppLogLevel.Info else InAppLogLevel.Warn, "Network/HTTP") {
                val source = httpCacheSource(response.cacheResponse != null, response.networkResponse?.code)
                "request=$id stage=finish status=${response.code} elapsed_ms=${start.elapsedNow().inWholeMilliseconds} cache=$source"
            }
            return response
        } catch (error: Exception) {
            InAppLogger.emit(InAppLogLevel.Warn, "Network/HTTP") {
                val outcome = if (chain.call().isCanceled()) "cancelled" else "failed"
                "request=$id stage=finish outcome=$outcome elapsed_ms=${start.elapsedNow().inWholeMilliseconds}"
            }
            throw error
        }
    }
}
