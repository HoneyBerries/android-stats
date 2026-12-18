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
 * Home screen widget for memory. Shows the used percentage as a big number and a
 * history graph. Used, available and low-memory details appear as the widget grows.
 */
class RamWidget : ModuleWidget(moduleId = "ram", displayName = "Memory") {

    /**
     * Draws the memory widget contents: the header with the used percentage, the
     * history graph, and the detail rows that fit the current size.
     *
     * @param state The latest sample and history for the memory module.
     * @param size The current size of the widget, used to pick the layout tier.
     */
    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        val value = state.sample?.value
        val details = state.sample?.details ?: emptyMap()
        val tier = tierFor(size)

        // Detail rows by size: none when small, used + available when medium,
        // and the low-memory flag too when large.
        val rows: List<Pair<String, String>> = buildList {
            when (tier) {
                WidgetTier.SMALL -> Unit
                WidgetTier.MEDIUM -> {
                    add("Used" to (details["Memory"] ?: "n/a"))
                    add("Available" to (details["Available"] ?: "n/a"))
                }
                WidgetTier.LARGE -> {
                    add("Used" to (details["Memory"] ?: "n/a"))
                    add("Available" to (details["Available"] ?: "n/a"))
                    // The sample stores "true" or "false" as text; show it as Yes or No.
                    val low = details["Low memory"]
                    add("Low memory" to when (low) {
                        "true" -> "Yes"
                        "false" -> "No"
                        else -> "n/a"
                    })
                }
            }
        }

        // No reading yet means grey, otherwise colour by how full memory is.
        val color = if (value == null) NEUTRAL else severity("ram", value)

        // Same layout maths as CpuWidget: header, spacer, graph, spacer, then one line per row.
        val graphHeight = (size.height - 24.dp - 30.dp - (16.dp * rows.size) - 8.dp)
            .coerceAtLeast(30.dp)

        Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
            WidgetHeader(
                title = "Memory",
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
 * Receiver that Android calls to add, update and remove memory widgets on the home screen.
 */
class RamWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The widget instance this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = RamWidget()
}
