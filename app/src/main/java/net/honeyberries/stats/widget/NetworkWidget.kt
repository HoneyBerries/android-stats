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

/**
 * Home screen widget for the network. Shows the download speed as the big number and
 * a graph of download (purple) and upload (green) speeds on one shared scale.
 * Detail rows below the graph depend on the widget size.
 */
class NetworkWidget : ModuleWidget(moduleId = "network", displayName = "Network") {

    /**
     * Draws the network widget contents: the download speed header, the two-line speed
     * graph, and the speed and peak rows that fit the current size.
     *
     * @param state The latest sample and history for the network module, including upload history.
     * @param size The current size of the widget, used to pick the layout tier.
     */
    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        // Download speed is the sample value; upload is stored under the "upload" extra.
        val download: Double? = state.sample?.value
        val upload: Double? = state.sample?.extras?.get("upload")
        val tier = tierFor(size)

        // Histories: download comes from state.history, upload from the extra history.
        val downHistory: List<Double> = state.history
        val upHistory: List<Double> = state.extraHistory["upload"] ?: emptyList()

        // Both lines use one scale. Never below 1 KB/s so a quiet network does not look busy.
        val scaleMax: Double = maxOf(
            1024.0,
            downHistory.maxOrNull() ?: 0.0,
            upHistory.maxOrNull() ?: 0.0,
        )

        // Detail rows by size: none when small, two when medium, four (with peaks) when large.
        val rows: List<Pair<String, String>> = buildList {
            when (tier) {
                WidgetTier.SMALL -> Unit
                WidgetTier.MEDIUM -> {
                    add("↓ Download" to (download?.let { formatRate(it) } ?: "…"))
                    add("↑ Upload" to (upload?.let { formatRate(it) } ?: "…"))
                }
                WidgetTier.LARGE -> {
                    add("↓ Download" to (download?.let { formatRate(it) } ?: "…"))
                    add("↑ Upload" to (upload?.let { formatRate(it) } ?: "…"))
                    add("Peak ↓" to (downHistory.maxOrNull()?.let { formatRate(it) } ?: "…"))
                    add("Peak ↑" to (upHistory.maxOrNull()?.let { formatRate(it) } ?: "…"))
                }
            }
        }

        // Same sizing rule as CpuWidget: whatever height is left after the header and rows.
        val graphHeight = (size.height - 24.dp - 30.dp - (16.dp * rows.size) - 8.dp)
            .coerceAtLeast(30.dp)

        Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
            WidgetHeader(
                title = "Network",
                valueText = download?.let { formatRate(it) } ?: "…",
                valueColor = solid(PURPLE),
                valueSize = 18,
            )
            Spacer(GlanceModifier.height(4.dp))
            GraphImage(
                values = downHistory,
                color = PURPLE,
                width = size.width - 24.dp,
                height = graphHeight,
                maxValue = scaleMax,
                second = upHistory,
                secondColor = GREEN,
            )
            if (rows.isNotEmpty()) Spacer(GlanceModifier.height(4.dp))
            rows.forEach { (label, text) -> DetailRow(label, text) }
        }
    }
}

/**
 * Receiver that Android calls to add, update and remove network widgets on the home screen.
 */
class NetworkWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The widget instance this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = NetworkWidget()
}
