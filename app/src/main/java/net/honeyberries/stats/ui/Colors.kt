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

/** The accent colour of a module. */
fun accentColor(moduleId: String): Color = when (moduleId) {
    "cpu" -> CpuAccent
    "ram" -> MemoryAccent
    "storage" -> StorageAccent
    "battery" -> BatteryAccent
    "network" -> NetworkAccent
    else -> CpuAccent
}

/** The icon shown for a module on its card, tab and settings row. */
fun moduleIcon(moduleId: String): ImageVector = when (moduleId) {
    "cpu" -> Icons.Filled.Memory
    "ram" -> Icons.Filled.DeveloperBoard
    "storage" -> Icons.Filled.Storage
    "battery" -> Icons.Filled.BatteryFull
    "network" -> Icons.Filled.NetworkCheck
    else -> Icons.Filled.Home
}

/** Icon for one row of a detail page, looked up from its details key. Null means no icon. */
fun iconForDetail(key: String): ImageVector? = when {
    key == "temperature" -> Icons.Filled.Thermostat
    key == "voltage" -> Icons.Filled.Bolt
    key == "download" -> Icons.Filled.ArrowDownward
    key == "upload" -> Icons.Filled.ArrowUpward
    Regex("cpu\\d+").matches(key) -> Icons.Filled.Memory
    else -> null
}

/**
 * Colour that says how good or bad a reading is.
 * - Network: always the module accent (no good or bad range).
 * - Battery: red at 20% or below, orange up to 40%, green above; charging is always green.
 * - Percent modules (CPU, RAM, storage): green below 50, amber around 75, orange around 90,
 *   red above 90. Values between the stops blend smoothly.
 */
fun severityColor(moduleId: String, value: Double?, charging: Boolean = false): Color {
    if (moduleId == "network") return accentColor(moduleId)
    if (value == null) return NeutralGrey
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

/** Colours for the sweep gradient on ring and tachometer arcs. */
fun gaugeGradient(moduleId: String): List<Color> = when (moduleId) {
    "battery" -> listOf(BadRed, WarnOrange, GoodGreen)
    "network" -> listOf(accentColor(moduleId), accentColor(moduleId))
    else -> listOf(GoodGreen, WarnAmber, WarnOrange, BadRed)
}
