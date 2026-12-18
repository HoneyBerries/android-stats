package net.honeyberries.stats.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.settings.SettingsRepository
import net.honeyberries.stats.settings.moduleTitle
import net.honeyberries.stats.ui.ModuleUiState
import kotlin.math.roundToInt

/**
 * Summary widget: every enabled module on one card, in the saved order.
 * Each row shows a label, a value and, when the widget is tall enough, a small history
 * sparkline (CPU, Memory, Network) or a progress bar (Storage, Battery).
 * Keeps the original receiver, so widgets placed before the per-module ones still work.
 */
class StatsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    /**
     * Prepares the summary card. Waits up to 4 seconds for the first readings, then keeps
     * the card updated as new readings arrive.
     *
     * @param context The Android context used to reach the sample pipeline.
     * @param id The id of this widget instance.
     */
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Wait briefly for the first real readings; fall back to an empty list.
        val snapshot: List<ModuleUiState> = withTimeoutOrNull(4000) {
            SampleHub.get(context).states.first { list ->
                list.isNotEmpty() && list.any { it.sample != null }
            }
        } ?: emptyList()

        // One repository for the widget; its settings flow emits again when the user changes them.
        val repo = SettingsRepository(context.applicationContext)
        val hiddenFlow = repo.settings.map { it.summaryHidden }

        provideContent {
            // Keep collecting so later readings replace the snapshot.
            val live by SampleHub.get(context).states.collectAsState(initial = snapshot)
            // Module ids the user chose to hide from this widget (see SettingsScreen).
            val hidden by hiddenFlow.collectAsState(initial = emptySet())
            // Only the modules the user left visible; the rest are skipped here.
            val shown = live.filter { it.id !in hidden }
            WidgetCard {
                if (shown.isEmpty()) WidgetMessage("Open Stats to set up")
                else SummaryContent(shown, LocalSize.current)
            }
        }
    }
}

/** Log tag for widget update failures. */
private const val TAG = "StatsWidget"

/**
 * Runs one widget update and logs any failure, so a broken update does not stop the caller.
 * [CancellationException] is rethrown, not swallowed, so cancelling the caller still stops the work
 * (unlike runCatching, which would hide the cancellation).
 *
 * @param kind A short name of the widget kind, used in the log message.
 * @param block The update to run, e.g. `{ CpuWidget().updateAll(context) }`.
 */
private suspend fun safeUpdate(kind: String, block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Failed to update $kind widgets", e)
    }
}

/**
 * Asks every placed widget, of every kind, to redraw with the latest readings.
 * Each kind is updated on its own, so one failure does not stop the others.
 * The caller is responsible for not calling this too often.
 *
 * @param context The Android context used to find the placed widgets.
 */
suspend fun updateStatsWidgets(context: Context) {
    // safeUpdate per widget kind: a failing updateAll must not skip the rest.
    safeUpdate("Summary") { StatsWidget().updateAll(context) }
    safeUpdate("CPU") { CpuWidget().updateAll(context) }
    safeUpdate("RAM") { RamWidget().updateAll(context) }
    safeUpdate("Network") { NetworkWidget().updateAll(context) }
    safeUpdate("Storage") { StorageWidget().updateAll(context) }
    safeUpdate("Battery") { BatteryWidget().updateAll(context) }
    safeUpdate("Thermal") { ThermalWidget().updateAll(context) }
}

/**
 * Shows up to six modules as rows, each with a label and value. The row count is capped by the
 * widget's height (about 18 dp per row, after 24 dp of padding), so small widgets do not clip.
 * Rows get a small graph when the widget is tall enough (see [ModuleRow]).
 *
 * @param states The module states to show, in display order. Only the first rows that fit are used.
 * @param size The widget's size in dp.
 */
@Composable
private fun SummaryContent(states: List<ModuleUiState>, size: DpSize) {
    // Rows that fit the height, at least 1 and at most 6 (CPU, memory, storage, battery, network, thermal).
    val fit = ((size.height - 24.dp) / 18.dp).toInt().coerceIn(1, 6)
    // If some modules do not fit, give the last slot to a "+N more" hint instead of hiding them silently.
    val hidden = if (states.size > fit && fit > 1) states.size - (fit - 1) else 0
    val shown = if (hidden > 0) states.take(fit - 1) else states.take(fit)
    // Height each row gets; with enough room, rows also get a sparkline.
    val rowHeight = (size.height - 24.dp - (if (hidden > 0) 16.dp else 0.dp)) / shown.size
    val roomy = rowHeight >= 40.dp
    Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
        shown.forEachIndexed { index, state ->
            if (index > 0) Spacer(GlanceModifier.height(4.dp))
            ModuleRow(state, size.width - 24.dp, roomy, rowHeight - 4.dp)
        }
        if (hidden > 0) {
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = "+$hidden more",
                style = TextStyle(color = secondaryText(), fontSize = 11.sp),
            )
        }
    }
}

/**
 * Shows one module in the summary: its label and value, with a small graph (CPU, memory,
 * network) when there is room, otherwise a progress bar (never for network).
 *
 * @param state The module's current state.
 * @param width The width available for the row, in dp.
 * @param roomy True if there is enough height for a graph.
 * @param rowHeight The height available for the row, in dp.
 */
@Composable
private fun ModuleRow(state: ModuleUiState, width: androidx.compose.ui.unit.Dp, roomy: Boolean, rowHeight: androidx.compose.ui.unit.Dp) {
    val value: Double? = state.sample?.value
    val unit: String? = state.sample?.unit
    val isNetwork = state.id == "network"
    // No value and no status means "still measuring" (network needs two readings);
    // a status means the module is really unavailable.
    val hasStatus = state.sample?.details?.containsKey("status") == true
    val valueText = when {
        value == null -> if (hasStatus) "n/a" else "…"
        unit == "B/s" -> formatRate(value)
        unit == "%" -> "${value.roundToInt()}%"
        else -> "${value.roundToInt()} ${unit.orEmpty()}".trimEnd()
    }
    val color = when {
        value == null -> NEUTRAL
        isNetwork -> PURPLE
        else -> severity(state.id, value)
    }
    // Storage and battery barely move, so they get a bar; the rest get a sparkline.
    val graphed = state.id == "cpu" || state.id == "ram" || isNetwork

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = moduleTitle(state.id),
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = secondaryText(), fontSize = 12.sp),
            )
            Text(
                text = valueText,
                style = TextStyle(color = solid(color), fontSize = 13.sp, fontWeight = FontWeight.Bold),
            )
        }
        if (roomy && graphed) {
            GraphImage(
                values = state.history,
                color = color,
                width = width,
                height = (rowHeight - 18.dp).coerceAtLeast(14.dp),
                maxValue = if (isNetwork) null else 100.0,
            )
        } else if (unit == "%") {
            val fraction = ((value ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
            LinearProgressIndicator(
                progress = fraction,
                modifier = GlanceModifier.fillMaxWidth().height(3.dp),
                color = solid(color),
                backgroundColor = trackColor(),
            )
        }
    }
}
