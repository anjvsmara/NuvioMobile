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
        val origin = InAppLogger.redactUrl(request.url.toString())
        InAppLogger.info("Network/HTTP", "request=$id ${request.method} $origin")
        try {
            val response = chain.proceed(request)
            InAppLogger.emit(if (response.isSuccessful) InAppLogLevel.Info else InAppLogLevel.Warn, "Network/HTTP") {
                "request=$id ${request.method} $origin status=${response.code} elapsed=${start.elapsedNow().inWholeMilliseconds}ms cache=${response.cacheResponse != null}"
            }
            return response
        } catch (error: Exception) {
            InAppLogger.emit(InAppLogLevel.Warn, "Network/HTTP") { "request=$id ${request.method} $origin failed=${error::class.simpleName} elapsed=${start.elapsedNow().inWholeMilliseconds}ms" }
            throw error
        }
    }
}
