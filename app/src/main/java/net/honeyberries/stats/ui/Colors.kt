package net.honeyberries.stats.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// Status colours used for good / warning / bad readings.
val GoodGreen = Color(0xFF34C759)
val WarnAmber = Color(0xFFFFC107)
val WarnOrange = Color(0xFFFF9800)
val BadRed = Color(0xFFF44336)
val NeutralGrey = Color(0xFF9E9E9E)

// One accent colour per module (chart lines, bars, icon bubbles).
val CpuAccent = Color(0xFF2196F3)      // blue
val MemoryAccent = Color(0xFF4CAF50)   // green
val StorageAccent = Color(0xFFFF9800)  // orange
val BatteryAccent = Color(0xFFCDDC39)  // lime
val NetworkAccent = Color(0xFF9C27B0)  // purple
val ThermalAccent = Color(0xFFFF5722)  // red-orange

/** Top of the fixed thermal scale in °C. Gauges and charts for thermal use 0..this value. */
internal const val THERMAL_SCALE_MAX_C = 60.0

/**
 * Maps a temperature to a severity band for thermal readings: 0 green (under 35 °C),
 * 1 amber (35 to under 40), 2 orange (40 to 45 inclusive), 3 red (over 45).
 * Pure so the widget palette and the app palette can share the same thresholds.
 * NaN is not a temperature, so it returns the neutral band 0 instead of falling through to red.
 *
 * @param celsius the temperature in °C, or NaN when there is no reading.
 * @return the band index, from 0 (cool or unknown) to 3 (hot).
 */
internal fun thermalLevel(celsius: Double): Int = when {
    celsius.isNaN() -> 0
    celsius < 35.0 -> 0
    celsius < 40.0 -> 1
    celsius <= 45.0 -> 2
    else -> 3
}

/**
 * Returns the accent colour for a module.
 *
 * @param moduleId the module id, such as "cpu" or "ram".
 * @return the module's accent colour, or the CPU blue if the id is unknown.
 */
fun accentColor(moduleId: String): Color = when (moduleId) {
    "cpu" -> CpuAccent
    "ram" -> MemoryAccent
    "storage" -> StorageAccent
    "battery" -> BatteryAccent
    "network" -> NetworkAccent
    "thermal" -> ThermalAccent
    else -> CpuAccent
}

/**
 * Returns the icon for a module, used on its card, tab and settings row.
 *
 * @param moduleId the module id, such as "cpu" or "battery".
 * @return the module's icon, or a home icon if the id is unknown.
 */
fun moduleIcon(moduleId: String): ImageVector = when (moduleId) {
    "cpu" -> Icons.Filled.Memory
    "ram" -> Icons.Filled.DeveloperBoard
    "storage" -> Icons.Filled.Storage
    "battery" -> Icons.Filled.BatteryFull
    "network" -> Icons.Filled.NetworkCheck
    "thermal" -> Icons.Filled.Thermostat
    else -> Icons.Filled.Home
}

/**
 * Returns the icon for one row on a detail page, based on its details key.
 * Per-core CPU keys such as "cpu3" get the CPU icon.
 *
 * @param key the details key of the row, such as "temperature" or "upload".
 * @return the matching icon, or null when the row has no icon.
 */
fun iconForDetail(key: String): ImageVector? {
    // Compare case-insensitively: NetworkModule writes "Download" and "Upload".
    val k = key.lowercase()
    return when {
        k == "temperature" -> Icons.Filled.Thermostat
        k == "voltage" -> Icons.Filled.Bolt
        k == "download" -> Icons.Filled.ArrowDownward
        k == "upload" -> Icons.Filled.ArrowUpward
        CORE_KEY.matches(k) -> Icons.Filled.Memory
        else -> null
    }
}

// Per-core CPU detail keys such as "cpu3". Compiled once, not on every row.
private val CORE_KEY = Regex("cpu\\d+")

/**
 * Returns a colour that shows how good or bad a reading is.
 * - Network: always the module accent, since it has no good or bad range.
 * - Battery: red at 20% or below, orange up to 40%, green above. Charging is always green.
 * - Percent modules (CPU, RAM, storage): green below 50, amber around 75, orange around 90,
 *   red above 90. Values between these points blend smoothly.
 *
 * @param moduleId the module id, such as "battery" or "cpu".
 * @param value the current reading, or null when there is none (shown in grey).
 * @param charging true when the battery is charging. Only used for battery.
 * @return the colour for this reading.
 */
fun severityColor(moduleId: String, value: Double?, charging: Boolean = false): Color {
    if (moduleId == "network") return accentColor(moduleId)
    if (value == null) return NeutralGrey
    if (moduleId == "thermal") {
        // Temperatures use fixed bands (see thermalLevel), not the percent blend below.
        return when (thermalLevel(value)) {
            0 -> GoodGreen
            1 -> WarnAmber
            2 -> WarnOrange
            else -> BadRed
        }
    }
    if (moduleId == "battery") {
        if (charging) return GoodGreen
        return when {
            value <= 20.0 -> BadRed
            value <= 40.0 -> WarnOrange
            else -> GoodGreen
        }
    }
    val v = value.coerceIn(0.0, 100.0)
    return when {
        v < 50.0 -> GoodGreen
        v < 75.0 -> lerp(GoodGreen, WarnAmber, ((v - 50.0) / 25.0).toFloat())
        v < 90.0 -> lerp(WarnAmber, WarnOrange, ((v - 75.0) / 15.0).toFloat())
        else -> lerp(WarnOrange, BadRed, ((v - 90.0) / 10.0).toFloat())
    }
}

/**
 * Returns the colours for the sweep gradient on ring and tachometer arcs.
 *
 * @param moduleId the module id, such as "battery" or "network".
 * @return the gradient colours, in order around the arc.
 */
fun gaugeGradient(moduleId: String): List<Color> = when (moduleId) {
    "battery" -> listOf(BadRed, WarnOrange, GoodGreen)
    "network" -> listOf(accentColor(moduleId), accentColor(moduleId))
    "thermal" -> listOf(GoodGreen, WarnAmber, WarnOrange, BadRed)
    else -> listOf(GoodGreen, WarnAmber, WarnOrange, BadRed)
}
