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
import net.honeyberries.stats.ui.THERMAL_SCALE_MAX_C
import net.honeyberries.stats.ui.ModuleUiState
import kotlin.math.roundToInt

/**
 * Home screen widget for temperature. Shows the battery temperature in degrees Celsius with a
 * history graph on a fixed 0 to 60 degree scale. Status and throttle details appear as it grows.
 */
class ThermalWidget : ModuleWidget(moduleId = "thermal", displayName = "Thermal") {

    /**
     * Draws the thermal widget contents: header, graph and the detail rows that fit.
     *
     * @param state The latest sample and history for the thermal module.
     * @param size The current size of the widget, used to pick the layout tier.
     */
    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        val value = state.sample?.value
        val details = state.sample?.details ?: emptyMap()
        val tier = tierFor(size)

        // Show every detail the module reports, as many as the tier allows.
        val all = details.entries.filter { it.key != "status" }.map { it.key to it.value }
        val rows = when (tier) {
            WidgetTier.SMALL -> emptyList()
            WidgetTier.MEDIUM -> all.take(2)
            WidgetTier.LARGE -> all.take(4)
        }

        val color = if (value == null) NEUTRAL else severity("thermal", value)
        val graphHeight = (size.height - 24.dp - 30.dp - (16.dp * rows.size) - 8.dp)
            .coerceAtLeast(30.dp)

        Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
            WidgetHeader(
                title = "Thermal",
                valueText = value?.let { "${it.roundToInt()}\u00B0C" } ?: "n/a",
                valueColor = solid(color),
            )
            Spacer(GlanceModifier.height(4.dp))
            GraphImage(
                values = state.history,
                color = color,
                width = size.width - 24.dp,
                height = graphHeight,
                maxValue = THERMAL_SCALE_MAX_C,
            )
            if (rows.isNotEmpty()) Spacer(GlanceModifier.height(4.dp))
            rows.forEach { (label, text) -> DetailRow(label, text) }
        }
    }
}

/** Receiver that Android calls to add, update and remove thermal widgets on the home screen. */
class ThermalWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The widget instance this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = ThermalWidget()
}
