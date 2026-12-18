package net.honeyberries.stats.widget

import androidx.glance.appwidget.updateAll
import androidx.glance.appwidget.provideContent
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.background
import androidx.glance.appwidget.cornerRadius
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.honeyberries.stats.MainActivity
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.ui.ModuleUiState
import java.util.Locale
import kotlin.math.roundToInt

/** Home-screen widget showing up to four enabled stats, in the saved module order. */
class StatsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Single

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
            WidgetContent(live)
        }
    }
}

/** Pushes fresh module states to every placed widget. Throttling is the caller's job. */
suspend fun updateStatsWidgets(context: Context) {
    StatsWidget().updateAll(context)
}

// ---- Colors (own palette; widget package does not depend on ui/Colors.kt) ----

private val SURFACE_DAY = Color(0xFFF2F2F7)
private val SURFACE_NIGHT = Color(0xFF1C1C1E)
private val TEXT_PRIMARY_DAY = Color(0xFF1C1C1E)
private val TEXT_PRIMARY_NIGHT = Color(0xFFFFFFFF)
private val TEXT_SECONDARY_DAY = Color(0xFF6E6E73)
private val TEXT_SECONDARY_NIGHT = Color(0xFFAEAEB2)
private val TRACK_DAY = Color(0x33000000)
private val TRACK_NIGHT = Color(0x40FFFFFF)

private val GREEN = Color(0xFF34C759)
private val AMBER = Color(0xFFFFB000)
private val ORANGE = Color(0xFFFF7A1A)
private val RED = Color(0xFFFF3B30)
private val PURPLE = Color(0xFFAF52DE)
private val NEUTRAL = Color(0xFF8E8E93)

private fun solid(color: Color): ColorProvider = ColorProvider(color, color)

// ---- Content ----

@Composable
private fun WidgetContent(states: List<ModuleUiState>) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(day = SURFACE_DAY, night = SURFACE_NIGHT)
            .cornerRadius(20.dp)
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.Center,
    ) {
        if (states.isEmpty()) {
            Text(
                text = "Open Stats to set up",
                style = TextStyle(
                    color = ColorProvider(TEXT_PRIMARY_DAY, TEXT_PRIMARY_NIGHT),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                ),
            )
        } else {
            Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
                states.take(5).forEachIndexed { index, state ->
                    if (index > 0) Spacer(modifier = GlanceModifier.height(3.dp))
                    ModuleRow(state)
                }
            }
        }
    }
}

@Composable
private fun ModuleRow(state: ModuleUiState) {
    val value: Double? = state.sample?.value
    val isNetwork = state.id == "network"
    val valueText = when {
        value == null -> "n/a"
        isNetwork -> formatRate(value)
        else -> "${value.roundToInt()}%"
    }
    val valueColor = if (isNetwork && value != null) {
        solid(PURPLE)
    } else {
        ColorProvider(TEXT_PRIMARY_DAY, TEXT_PRIMARY_NIGHT)
    }

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = labelFor(state),
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = ColorProvider(TEXT_SECONDARY_DAY, TEXT_SECONDARY_NIGHT),
                    fontSize = 12.sp,
                ),
            )
            Text(
                text = valueText,
                style = TextStyle(
                    color = valueColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        if (!isNetwork) {
            val fraction = ((value ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
            LinearProgressIndicator(
                progress = fraction,
                modifier = GlanceModifier.fillMaxWidth().height(3.dp),
                color = if (value == null) solid(NEUTRAL) else severityColor(state.id, value),
                backgroundColor = ColorProvider(TRACK_DAY, TRACK_NIGHT),
            )
        }
    }
}

// ---- Helpers ----

private fun labelFor(state: ModuleUiState): String = when (state.id) {
    "cpu" -> "CPU"
    "ram" -> "Memory"
    "storage" -> "Storage"
    "battery" -> "Battery"
    "network" -> "Network"
    else -> state.title
}

/** Severity colour for a percent value. Battery is inverted: low is bad. */
private fun severityColor(id: String, percent: Double): ColorProvider {
    val color = if (id == "battery") {
        when {
            percent <= 20.0 -> RED
            percent <= 40.0 -> ORANGE
            else -> GREEN
        }
    } else {
        when {
            percent < 50.0 -> GREEN
            percent <= 75.0 -> AMBER
            percent <= 90.0 -> ORANGE
            else -> RED
        }
    }
    return solid(color)
}

/** Formats a bytes-per-second rate with auto units (B/s, KB/s, MB/s). */
private fun formatRate(bytesPerSecond: Double): String = when {
    bytesPerSecond >= 1024.0 * 1024.0 ->
        String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024.0 * 1024.0))
    bytesPerSecond >= 1024.0 ->
        String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024.0)
    else -> "${bytesPerSecond.roundToInt()} B/s"
}
