package net.honeyberries.stats.core

import android.annotation.SuppressLint
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.shareIn
import net.honeyberries.stats.modules.allModules
import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.settings.SettingsRepository
import net.honeyberries.stats.ui.ModuleUiState

/** Number of past values kept per module (and per extra key) for graphs. */
internal const val HISTORY_SIZE = 60

/**
 * Folds one new [sample] into a module's UI state: appends the value and extras to the
 * capped histories and replaces the current sample. Pure function, so it can be unit tested.
 * It does not store anything; the caller saves the result.
 *
 * @param state The module's state before this sample.
 * @param sample The newest sample from the module.
 * @param historySize Maximum number of history entries to keep per series.
 * @return The updated state. A null sample value leaves the value history unchanged.
 */
internal fun foldSample(state: ModuleUiState, sample: Sample, historySize: Int = HISTORY_SIZE): ModuleUiState {
    val v = sample.value
    val newHistory = if (v != null) (state.history + v).takeLast(historySize) else state.history
    val newExtras = state.extraHistory.toMutableMap()
    for ((key, extra) in sample.extras) {
        newExtras[key] = ((newExtras[key] ?: emptyList()) + extra).takeLast(historySize)
    }
    return state.copy(sample = sample, history = newHistory, extraHistory = newExtras)
}

/**
 * Process-wide history per module. It lives outside the flow so a restarted pipeline
 * (e.g. a widget refresh when nothing else is collecting) keeps the graph instead of starting empty.
 */
private val savedStates = java.util.concurrent.ConcurrentHashMap<String, ModuleUiState>()

/**
 * Which modules to run and how often. Changing a style must NOT restart sampling.
 *
 * @property ids Module ids to run, in display order.
 * @property intervalMs Time between samples, in milliseconds.
 */
private data class RunConfig(val ids: List<String>, val intervalMs: Long)

/**
 * One app-wide sampling pipeline. The dashboard, the notification service and the
 * home-screen widget all collect [states], so the sensor files are polled only once.
 * Sampling runs only while at least one collector is active.
 *
 * Use [get] to obtain the shared instance rather than creating one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SampleHub private constructor(context: Context) {

    // Only the application context is used, and it is not stored as a field of its own
    // (this class is held in a static, so a Context field would be flagged as a leak).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val repo = SettingsRepository(context.applicationContext)
    private val modules = allModules(context.applicationContext)

    /**
     * Builds the combined state stream for the chosen modules. Each module's samples are folded
     * into its UI state, which keeps a short history of values.
     *
     * @param config Which modules to run and the sampling interval.
     * @return A flow emitting the states of all chosen modules whenever any of them changes.
     *   Emits an empty list when no modules are chosen.
     */
    private fun sampleStates(config: RunConfig): Flow<List<ModuleUiState>> {
        val chosen = config.ids.mapNotNull { id -> modules.firstOrNull { it.id == id } }
        if (chosen.isEmpty()) return flowOf(emptyList())

        val perModule: List<Flow<ModuleUiState>> = chosen.map { module ->
            val start = savedStates[module.id]
                ?: ModuleUiState(module.id, module.title, null, emptyList(), DisplayStyle.TEXT)
            module.samples(config.intervalMs)
                .retryWhen { cause, _ ->
                    // Rethrow only when this collector itself was cancelled, so it stops cleanly.
                    // A CancellationException thrown by the module (e.g. a timeout) is handled
                    // like any other error, so it does not cancel the whole pipeline.
                    if (cause is CancellationException && !currentCoroutineContext().isActive) throw cause
                    // A failing module shows "unavailable", waits one interval and then retries,
                    // so it recovers without restarting the whole app.
                    emit(Sample(System.currentTimeMillis(), null, "", mapOf("status" to (cause.message ?: "Error"))))
                    delay(config.intervalMs)
                    true
                }
                .runningFold(start) { state, sample ->
                    foldSample(state, sample).also { savedStates[module.id] = it }
                }
        }
        return combine(perModule) { it.toList() }
    }

    /** Enabled modules in saved order, with the user's chosen style applied. */
    val states: SharedFlow<List<ModuleUiState>> = repo.settings
        .map { s -> Pair(RunConfig(s.enabledInOrder, s.intervalMs), s) }
        .distinctUntilChanged { a, b -> a.first == b.first && a.second.styles == b.second.styles }
        .flatMapLatest { (config, settings) ->
            sampleStates(config).map { list -> list.map { it.copy(style = settings.styleFor(it.id)) } }
        }
        .shareIn(scope, SharingStarted.WhileSubscribed(5000), replay = 1)

    companion object {
        // Safe: SampleHub holds only the application context, never an Activity.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: SampleHub? = null

        /**
         * Returns the single app-wide hub, creating it on first use.
         *
         * @param context Any Android context. Only its application context is kept.
         * @return The shared [SampleHub].
         */
        fun get(context: Context): SampleHub =
            instance ?: synchronized(this) {
                instance ?: SampleHub(context).also { instance = it }
            }
    }
}
