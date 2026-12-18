package net.honeyberries.stats.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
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
 * Home screen widget for storage. Shows a ring gauge of how full the disk is.
 * There is no history graph, because storage changes slowly. The layout depends on the size:
 * - Small: just the ring, centred.
 * - Medium: the ring on the left, with the title and free and total space on the right.
 * - Large: the same as medium, plus the used and free percentages.
 */
class StorageWidget : ModuleWidget(moduleId = "storage", displayName = "Storage") {

    /**
     * Draws the storage widget contents: a ring gauge of used space, with the free and
     * total space beside it when the widget is big enough.
     *
     * @param state The latest sample for the storage module.
     * @param size The current size of the widget, used to pick the layout tier.
     */
    @Composable
    override fun Content(state: ModuleUiState, size: DpSize) {
        // value is the used-space percent (0..100), or null when storage cannot be read.
        val value = state.sample?.value
        val details = state.sample?.details ?: emptyMap()
        val tier = tierFor(size)

        val color = if (value == null) NEUTRAL else severity("storage", value)
        val fraction = (value ?: 0.0) / 100.0
        val percentText = value?.let { "${it.roundToInt()}%" } ?: "n/a"
        val freePercentText = value?.let { "${(100.0 - it).roundToInt()}%" } ?: "n/a"

        // SMALL: just the ring, as big as the widget allows (with a margin), centred.
        if (tier == WidgetTier.SMALL) {
            val diameter = (minOf(size.width, size.height) - 24.dp).coerceAtLeast(40.dp)
            Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RingGauge(fraction = fraction, color = color, centerText = percentText, diameter = diameter)
            }
            return
        }

        // MEDIUM and LARGE: the ring on the left. LARGE gets a bigger ring.
        val isLarge = tier == WidgetTier.LARGE
        val maxDiameter = if (isLarge) 110.dp else 90.dp
        val diameter = (size.height - 24.dp).coerceAtMost(maxDiameter).coerceAtLeast(40.dp)

        // The space text looks like "42.1 GB free of 128 GB". Split it into two rows
        // when it matches; otherwise show the whole string on one row.
        val spaceText = details["Space"]?.trim()
        val spaceRows: List<Pair<String, String>> = if (spaceText == null) {
            emptyList()
        } else {
            val match = Regex("(.+) free of (.+)").matchEntire(spaceText)
            if (match != null) {
                listOf("Free space" to match.groupValues[1], "Capacity" to match.groupValues[2])
            } else {
                listOf("Space" to spaceText)
            }
        }

        Row(
            modifier = GlanceModifier.fillMaxSize().padding(12.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            RingGauge(fraction = fraction, color = color, centerText = percentText, diameter = diameter)
            Spacer(GlanceModifier.width(12.dp))
            Column {
                Text(
                    text = "Storage",
                    style = TextStyle(color = secondaryText(), fontSize = 12.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(GlanceModifier.height(4.dp))
                if (isLarge) {
                    // Used and free as percentages, then the space rows.
                    DetailRow("Used", percentText)
                    DetailRow("Free", freePercentText)
                }
                spaceRows.forEach { (label, text) -> DetailRow(label, text) }
            }
        }
    }
}

/**
 * Receiver that Android calls to add, update and remove storage widgets on the home screen.
 */
class StorageWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The widget instance this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = StorageWidget()
}
