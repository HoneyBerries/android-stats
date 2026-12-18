package net.honeyberries.stats.widget

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.honeyberries.stats.core.SampleHub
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

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Wait briefly for the first real readings; fall back to an empty list.
        val snapshot: List<ModuleUiState> = withTimeoutOrNull(4000) {
            SampleHub.get(context).states.first { list ->
                list.isNotEmpty() && list.any { it.sample != null }
            }
        } ?: emptyList()

        provideContent {
            // Keep collecting so later readings replace the snapshot.
            val live by SampleHub.get(context).states.collectAsState(initial = snapshot)
            WidgetCard {
                if (live.isEmpty()) WidgetMessage("Open Stats to set up")
                else SummaryContent(live, LocalSize.current)
            }
        }
    }
}

/** Pushes fresh module states to every placed widget. Throttling is the caller's job. */
suspend fun updateStatsWidgets(context: Context) {
    StatsWidget().updateAll(context)
    CpuWidget().updateAll(context)
    RamWidget().updateAll(context)
    NetworkWidget().updateAll(context)
    StorageWidget().updateAll(context)
    BatteryWidget().updateAll(context)
}

@Composable
private fun SummaryContent(states: List<ModuleUiState>, size: DpSize) {
    val shown = states.take(5)
    // Height each row gets; with enough room, rows also get a sparkline.
    val rowHeight = (size.height - 24.dp) / shown.size
    val roomy = rowHeight >= 40.dp
    Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
        shown.forEachIndexed { index, state ->
            if (index > 0) Spacer(GlanceModifier.height(4.dp))
            ModuleRow(state, size.width - 24.dp, roomy, rowHeight - 4.dp)
        }
    }
}

@Composable
private fun ModuleRow(state: ModuleUiState, width: androidx.compose.ui.unit.Dp, roomy: Boolean, rowHeight: androidx.compose.ui.unit.Dp) {
    val value: Double? = state.sample?.value
    val isNetwork = state.id == "network"
    val valueText = when {
        value == null -> "n/a"
        isNetwork -> formatRate(value)
        else -> "${value.roundToInt()}%"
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
                text = labelFor(state),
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
        } else if (!isNetwork) {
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

private fun labelFor(state: ModuleUiState): String = when (state.id) {
    "cpu" -> "CPU"
    "ram" -> "Memory"
    "storage" -> "Storage"
    "battery" -> "Battery"
    "network" -> "Network"
    else -> state.title
}
