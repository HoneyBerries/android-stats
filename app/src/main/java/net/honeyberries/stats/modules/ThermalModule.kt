package net.honeyberries.stats.modules

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/** Lowest temperature (°C) we accept from a thermal zone. Anything below is treated as a bad reading. */
internal const val MIN_PLAUSIBLE_CELSIUS = -20.0

/** Highest temperature (°C) we accept from a thermal zone. Anything above is treated as a bad reading. */
internal const val MAX_PLAUSIBLE_CELSIUS = 150.0

/**
 * Maps a `PowerManager.THERMAL_STATUS_*` value to the name shown to the user.
 * Unknown values (for example from a newer Android release) map to "Unknown".
 *
 * @param status The thermal status integer from `PowerManager.getCurrentThermalStatus()`.
 * @return One of "None", "Light", "Moderate", "Severe", "Critical", "Emergency", "Shutdown" or "Unknown".
 */
internal fun thermalStatusName(status: Int): String = when (status) {
    PowerManager.THERMAL_STATUS_NONE -> "None"
    PowerManager.THERMAL_STATUS_LIGHT -> "Light"
    PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
    PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
    PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
    PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
    PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
    else -> "Unknown"
}

/**
 * Converts a thermal zone reading to degrees Celsius.
 * Most kernels write millidegrees (38500 for 38.5 °C), but some write whole degrees (38 for 38 °C).
 * Values with an absolute value under 1000 are taken as whole °C; anything else is divided by 1000.
 * Returns null when the result is outside [MIN_PLAUSIBLE_CELSIUS]..[MAX_PLAUSIBLE_CELSIUS],
 * which filters out sensors that report garbage (such as -273000 or a huge number).
 *
 * @param millidegrees The raw value from a `temp` file, such as 38500 or 38.
 * @return The temperature in °C, or null if it is implausible.
 */
internal fun millidegreesToCelsius(millidegrees: Long): Double? {
    // Written as a range check rather than abs(), because abs(Long.MIN_VALUE) overflows.
    val celsius = if (millidegrees > -1000L && millidegrees < 1000L) {
        millidegrees.toDouble()
    } else {
        millidegrees / 1000.0
    }
    return celsius.takeIf { it >= MIN_PLAUSIBLE_CELSIUS && it <= MAX_PLAUSIBLE_CELSIUS }
}

/**
 * Turns a raw thermal headroom value into a usable fraction.
 * `PowerManager.getThermalHeadroom()` returns NaN when the feature is unsupported or when it is
 * called too often; NaN is mapped to null so the caller can keep its last good value.
 *
 * @param raw The value returned by `getThermalHeadroom()`. 1.0 means throttling is expected.
 * @return The same value, or null if it is NaN.
 */
internal fun validHeadroom(raw: Float): Float? = raw.takeUnless { it.isNaN() }

/**
 * Reports the battery temperature in °C as the main value, with the device thermal status,
 * thermal headroom and every readable `/sys/class/thermal` zone as details.
 *
 * @property context Context used to reach the battery and power services.
 */
class ThermalModule(private val context: Context) : StatModule {
    override val id = "thermal"
    override val title = "Thermal"

    /** Last thermal headroom that was not NaN, kept because the API returns NaN when called too often. */
    @Volatile
    private var lastHeadroom: Float? = null

    /** Power service, looked up once. */
    private val powerManager: PowerManager? by lazy {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }

    /**
     * Thermal zones that were readable when first scanned, as (label, temp file) pairs.
     * The directory is scanned once; each sample then re-reads only these files.
     */
    private val readableZones: List<Pair<String, File>> by lazy { scanThermalZones() }

    /**
     * Emits a thermal sample every [intervalMs] milliseconds while collected.
     * A failing read is turned into an "unavailable" sample, so the flow keeps running.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples with the battery temperature in °C as the value.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        while (true) {
            val sample = try {
                readThermal()
            } catch (e: Exception) {
                Sample(System.currentTimeMillis(), null, "°C", mapOf("status" to "Thermal info not available"))
            }
            emit(sample)
            delay(intervalMs.milliseconds)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Reads the battery temperature, thermal status, headroom and thermal zones.
     *
     * @return A sample with the battery temperature as its value. The value is null (with a
     *   status message) only when the battery broadcast is missing.
     */
    private fun readThermal(): Sample {
        val now = System.currentTimeMillis()
        // Sticky broadcast: registerReceiver with a null receiver returns the last value.
        val intent: Intent? = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }
        if (intent == null) {
            return Sample(now, null, "°C", mapOf("status" to "Thermal info not available"))
        }

        val details = linkedMapOf<String, String>()
        val extras = mutableMapOf<String, Double>()

        // Battery temperature arrives in tenths of a degree Celsius.
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val batteryCelsius = if (tempTenths != Int.MIN_VALUE) tempTenths / 10.0 else null

        // Thermal status (API 29+; minSdk is 30 so this is always available).
        try {
            powerManager?.let { pm ->
                details["Thermal status"] = thermalStatusName(pm.currentThermalStatus)
            }
        } catch (e: Exception) {
            // Ignore: the status is optional.
        }

        // Headroom: 100 % means throttling is expected. Keep the last good value if this read is NaN.
        try {
            powerManager?.let { pm ->
                validHeadroom(pm.getThermalHeadroom(10))?.let { lastHeadroom = it }
            }
        } catch (e: Exception) {
            // Ignore: headroom is optional.
        }
        lastHeadroom?.let { headroom ->
            // The API value is "fraction of the throttling limit used", so the label says load, not headroom.
            details["Throttle load"] = String.format(Locale.US, "%.0f %%", headroom * 100.0)
            extras["headroom"] = headroom.toDouble()
        }

        // One row per readable thermal zone.
        for ((label, file) in readableZones) {
            try {
                val celsius = file.readText().trim().toLongOrNull()?.let { millidegreesToCelsius(it) }
                if (celsius != null) details[label] = String.format(Locale.US, "%.1f °C", celsius)
            } catch (e: Exception) {
                // Skip zones that fail to read this time.
            }
        }

        return Sample(now, batteryCelsius, "°C", details, extras = extras)
    }

    /**
     * Finds the thermal zones whose `temp` file is readable right now.
     * Each zone is labelled by its `type` file, with a numeric suffix if two zones share a type.
     *
     * @return The readable zones as (label, temp file) pairs, ordered by zone number.
     */
    private fun scanThermalZones(): List<Pair<String, File>> = try {
        File("/sys/class/thermal").listFiles()
            .orEmpty()
            .filter { it.name.matches(ZONE_DIR_PATTERN) }
            .sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { dir ->
                val temp = File(dir, "temp")
                if (!temp.canRead()) return@mapNotNull null
                val type = try {
                    File(dir, "type").readText().trim().ifBlank { null }
                } catch (e: Exception) {
                    null
                } ?: dir.name
                type to temp
            }
            .let { zones ->
                // Make duplicate type names unique so each zone keeps its own row.
                val counts = zones.groupingBy { it.first }.eachCount()
                val seen = mutableMapOf<String, Int>()
                zones.map { (type, file) ->
                    if ((counts[type] ?: 0) > 1) {
                        val n = (seen[type] ?: 0) + 1
                        seen[type] = n
                        "$type ($n)" to file
                    } else {
                        type to file
                    }
                }
            }
    } catch (e: Exception) {
        emptyList()
    }

    private companion object {
        /** Matches the directory names of thermal zones, such as "thermal_zone3". */
        val ZONE_DIR_PATTERN = Regex("thermal_zone\\d+")
    }
}
