package net.honeyberries.stats.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import net.honeyberries.stats.ui.ModuleUiState
import kotlin.math.roundToInt

/**
 * Battery widget: a ring gauge with the charge percent in the middle.
 * Battery changes slowly, so there is no history graph here (unlike the CPU widget).
 * Bigger sizes add the battery details next to the ring.
 */
class BatteryWidget : ModuleWidget(moduleId = "battery", displayName = "Battery") {

    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        val value = state.sample?.value
        val details = state.sample?.details ?: emptyMap()
        val tier = tierFor(size)

        // Ring colour: low battery is red (severity is inverted for battery in WidgetCommon.kt).
        val color = if (value == null) NEUTRAL else severity("battery", value)
        val percentText = value?.let { "${it.roundToInt()}%" } ?: "n/a"
        // "true" when the phone is charging or full on the charger (set by BatteryModule.kt).
        val charging = details["charging"] == "true"
        val fraction = (value ?: 0.0) / 100.0

        // Small: just the ring, filling the widget. Percent gets a bolt when charging.
        if (tier == WidgetTier.SMALL) {
            val ringSize = minOf(size.width, size.height) - 24.dp
            RingGauge(
                fraction = fraction,
                color = color,
                centerText = if (charging) "$percentText⚡" else percentText,
                diameter = ringSize.coerceAtLeast(40.dp),
            )
            return
        }

        // Medium and large: ring on the left, details on the right.
        // Ring grows with the widget height, up to 90 dp (medium) or 110 dp (large).
        val maxRing = if (tier == WidgetTier.LARGE) 110.dp else 90.dp
        val ringSize = minOf(size.height - 24.dp, maxRing).coerceAtLeast(40.dp)

        // Detail rows. Only rows whose key exists are shown.
        val rows = mutableListOf<Pair<String, String>>()
        details["State"]?.let { rows.add("State" to it) }
        details["temperature"]?.let { rows.add("Temperature" to it) }
        if (tier == WidgetTier.LARGE) {
            details["voltage"]?.let { rows.add("Voltage" to it) }
            details["current"]?.let { rows.add("Current" to it) }
            details["health"]?.let { rows.add("Health" to it) }
        }

        Row(
            modifier = GlanceModifier.fillMaxSize().padding(12.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            RingGauge(
                fraction = fraction,
                color = color,
                centerText = percentText,
                diameter = ringSize,
            )
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "Battery",
                    style = TextStyle(color = secondaryText(), fontSize = 12.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(GlanceModifier.height(4.dp))
                rows.forEach { (label, text) -> DetailRow(label, text) }
            }
        }
    }
}

class BatteryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BatteryWidget()
}
