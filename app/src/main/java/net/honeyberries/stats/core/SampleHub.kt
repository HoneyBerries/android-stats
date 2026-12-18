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
import kotlinx.coroutines.launch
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
import java.io.File

/** Number of past values kept per module (and per extra key) for graphs. */
internal const val HISTORY_SIZE = 60

/** Name of the file in the app's private files directory that holds the saved graph history. */
private const val HISTORY_FILE_NAME = "history.txt"

/** Minimum time between two history writes, so sampling does not write to disk on every tick. */
private const val SAVE_INTERVAL_MS = 60_000L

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
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val repo = SettingsRepository(appContext)
    private val modules = allModules(appContext)

    /** File that holds the saved graph history across process death and reboot. */
    private val historyFile = File(appContext.filesDir, HISTORY_FILE_NAME)

    /** Time of the last history write started, in epoch ms. Zero means nothing saved yet. */
    @Volatile private var lastSaveMs = 0L

    init {
        // Restore the saved history so graphs are not empty right after a restart. This is a
        // quick synchronous read of one small file. Any failure just means starting with no history.
        try {
            val text = if (historyFile.exists()) historyFile.readText() else ""
            val loaded = decodeHistory(text, System.currentTimeMillis())
            for (module in modules) {
                val saved = loaded[module.id] ?: continue
                // Only fill in modules that have no live state yet, so nothing in memory is overwritten.
                if (!savedStates.containsKey(module.id)) {
                    savedStates[module.id] = ModuleUiState(
                        module.id, module.title, null, saved.first, DisplayStyle.TEXT, saved.second,
                    )
                }
            }
        } catch (e: Exception) {
            // Unreadable or corrupt file: ignore it and start with empty history.
        }
    }

    /**
     * Writes the history to disk if at least [SAVE_INTERVAL_MS] passed since the last write.
     * The snapshot is taken now, and the file write runs on the IO dispatcher. Marked synchronized
     * because several module flows can call it at the same time.
     */
    @Synchronized
    private fun maybeSave() {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < SAVE_INTERVAL_MS) return
        lastSaveMs = now
        // Copy the values into a plain map now, so the background write sees a consistent view.
        val snapshot: Map<String, Pair<List<Double>, Map<String, List<Double>>>> =
            savedStates.mapValues { (_, s) -> Pair(s.history, s.extraHistory) }
        scope.launch(Dispatchers.IO) { writeHistory(snapshot, now) }
    }

    /**
     * Writes the encoded history to a temp file, then renames it over [historyFile]. The rename
     * keeps the old file intact if the write fails part way. Failures are ignored.
     *
     * @param snapshot The histories to save, keyed by module id.
     * @param savedAtMs Time of the save, stored in the file header.
     */
    private fun writeHistory(
        snapshot: Map<String, Pair<List<Double>, Map<String, List<Double>>>>,
        savedAtMs: Long,
    ) {
        try {
            val tmp = File(appContext.filesDir, "$HISTORY_FILE_NAME.tmp")
            tmp.writeText(encodeHistory(snapshot, savedAtMs))
            tmp.renameTo(historyFile)
        } catch (e: Exception) {
            // Saving is best effort. A failed write just means the graph is restored from an older save.
        }
    }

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
                    foldSample(state, sample).also {
                        savedStates[module.id] = it
                        maybeSave()
                    }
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
