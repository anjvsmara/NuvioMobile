package com.nuvio.app.features.plugins.runtime.host

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.logging.InAppLogLevel
import com.nuvio.app.features.plugins.runtime.PluginDebugTrace
import co.touchlab.kermit.Logger
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.delay

private const val MAX_PLUGIN_TIMER_DELAY_MS = 60_000L

internal class HostFunctions(
    private val scraperId: String,
    private val scraperSettingsJson: String,
    private val callArgsJson: String = "{}",
    private val onResult: (String) -> Unit,
    private val trace: PluginDebugTrace? = null,
) : HostModule {
    private val log = Logger.withTag("PluginRuntime")

    override fun register(runtime: QuickJs) {
        runtime.asyncFunction("__plugin_sleep") { args: Array<Any?> ->
            val durationMs = (args.getOrNull(0) as? Number)
                ?.toLong()
                ?.coerceIn(0L, MAX_PLUGIN_TIMER_DELAY_MS)
                ?: 0L
            delay(durationMs)
            null
        }

        runtime.define("console") {
            function("log") { args ->
                trace?.write(InAppLogLevel.Debug, "Console") { args.joinToString(" ") { it?.toString() ?: "null" } }
                log.d { "Plugin:$scraperId ${args.joinToString(" ") { it?.toString() ?: "null" }}" }
                null
            }
            function("error") { args ->
                trace?.write(InAppLogLevel.Error, "Console") { args.joinToString(" ") { it?.toString() ?: "null" } }
                log.e { "Plugin:$scraperId ${args.joinToString(" ") { it?.toString() ?: "null" }}" }
                null
            }
            function("warn") { args ->
                trace?.write(InAppLogLevel.Warn, "Console") { args.joinToString(" ") { it?.toString() ?: "null" } }
                log.w { "Plugin:$scraperId ${args.joinToString(" ") { it?.toString() ?: "null" }}" }
                null
            }
            function("info") { args ->
                trace?.write(InAppLogLevel.Info, "Console") { args.joinToString(" ") { it?.toString() ?: "null" } }
                log.i { "Plugin:$scraperId ${args.joinToString(" ") { it?.toString() ?: "null" }}" }
                null
            }
            function("debug") { args ->
                trace?.write(InAppLogLevel.Debug, "Console") { args.joinToString(" ") { it?.toString() ?: "null" } }
                log.d { "Plugin:$scraperId ${args.joinToString(" ") { it?.toString() ?: "null" }}" }
                null
            }
        }

        runtime.function("__in_app_debug_failed") { args ->
            trace?.markFailed()
            trace?.write(InAppLogLevel.Error, "Runtime") { args.joinToString(" ") { it?.toString() ?: "null" } }
            null
        }
        runtime.function("__in_app_debug_enabled") { InAppLogger.isEnabled }
        runtime.function("__get_scraper_id") { scraperId }
        runtime.function("__get_scraper_settings") { scraperSettingsJson }
        runtime.function("__get_tmdb_api_key") { TmdbSettingsRepository.effectiveApiKey() }
        runtime.function("__get_call_args") { callArgsJson }
        runtime.function("__capture_result") { args ->
            onResult(args.getOrNull(0)?.toString() ?: "[]")
            null
        }
    }
}
