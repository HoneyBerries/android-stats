package net.honeyberries.stats.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import net.honeyberries.stats.ui.ModuleUiState
import kotlin.math.roundToInt

/**
 * Home screen widget for the CPU. Shows the clock position as a big percentage,
 * a history graph, and per-cluster clock speeds when there is room.
 * This file is the template for the other module widgets: extend [ModuleWidget],
 * draw [Content], and size things from [tierFor].
 */
class CpuWidget : ModuleWidget(moduleId = "cpu", displayName = "CPU") {

    /**
     * Draws the CPU widget contents: the header with the percentage, the history graph,
     * and as many detail rows (cluster and core clocks) as the widget size allows.
     *
     * @param state The latest sample and history for the CPU module.
     * @param size The current size of the widget, used to pick the layout tier.
     */
    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        val value = state.sample?.value
        val details = state.sample?.details ?: emptyMap()
        val tier = tierFor(size)

        // Detail rows: cluster lines first, then the average. Per-core clocks only when large.
        val clusterRows = details.filterKeys { it.startsWith("Cluster") }.toList()
        val coreRows = details.filterKeys { Regex("cpu\\d+").matches(it) }.toList()
        val rows: List<Pair<String, String>> = buildList {
            details["Average clock"]?.let { add("Average clock" to it) }
            when (tier) {
                WidgetTier.SMALL -> Unit
                WidgetTier.MEDIUM -> addAll(clusterRows.take(2))
                WidgetTier.LARGE -> {
                    addAll(clusterRows)
                    addAll(coreRows.map { (k, v) -> "Core ${k.removePrefix("cpu")}" to v })
                }
            }
        }.take(
            when (tier) {
                WidgetTier.SMALL -> 0
                WidgetTier.MEDIUM -> 2
                WidgetTier.LARGE -> ((size.height.value - 130f) / 16f).toInt().coerceIn(2, 12)
            },
        )

        val color = if (value == null) NEUTRAL else severity("cpu", value)
        val graphHeight = (size.height - 24.dp - 30.dp - (16.dp * rows.size) - 8.dp)
            .coerceAtLeast(30.dp)

        Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
            WidgetHeader(
                title = "CPU",
                valueText = value?.let { "${it.roundToInt()}%" } ?: "n/a",
                valueColor = solid(color),
            )
            Spacer(GlanceModifier.height(4.dp))
            GraphImage(
                values = state.history,
                color = color,
                width = size.width - 24.dp,
                height = graphHeight,
                maxValue = 100.0,
            )
            if (rows.isNotEmpty()) Spacer(GlanceModifier.height(4.dp))
            rows.forEach { (label, text) -> DetailRow(label, text) }
        }
    }
}

/**
 * Receiver that Android calls to add, update and remove CPU widgets on the home screen.
 */
class CpuWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The widget instance this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = CpuWidget()
}
