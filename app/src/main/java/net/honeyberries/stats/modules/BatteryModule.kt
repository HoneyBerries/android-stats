package net.honeyberries.stats.modules

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import net.honeyberries.stats.core.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

/**
 * Reports battery percent, with temperature, voltage, current and health as details.
 *
 * @property context Context used to reach the battery services.
 */
class BatteryModule(private val context: Context) : StatModule {
    override val id = "battery"
    override val title = "Battery"

    // Static readings never change, so they are read once and cached.
    /** Rated capacity in mAh from the hidden PowerProfile class. Read once. */
    private val designCapacity: Double? by lazy { designCapacityMah() }
    /** Design charge in µAh from sysfs. Read once. */
    private val designChargeUah: Long? by lazy { sysfsLong("charge_full_design") }
    /** Manufacturing date (Unix seconds) from sysfs. Read once. */
    private val manufacturingDate: Long? by lazy { sysfsLong("manufacturing_date") }
    /** First usage date (Unix seconds) from sysfs. Read once. */
    private val firstUsageDate: Long? by lazy { sysfsLong("first_usage_date") }

    /**
     * Emits a battery sample every [intervalMs] milliseconds while collected.
     * A failing read is turned into an "unavailable" sample, so the flow keeps running.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples with the charge percentage as the value.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        while (true) {
            // readBattery does not suspend, so catching Exception cannot swallow a cancellation.
            val sample = try {
                readBattery(bm)
            } catch (e: Exception) {
                Sample(System.currentTimeMillis(), null, "%", mapOf("status" to "Battery info not available"))
            }
            emit(sample)
            delay(intervalMs.milliseconds)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Reads the current battery state and fills in the detail readings.
     *
     * @param bm The battery manager service, used for live properties such as current.
     * @return A sample with the charge percentage as its value. The value is null (with a status
     *   message) when the battery information is not available.
     */
    private fun readBattery(bm: BatteryManager): Sample {
        val now = System.currentTimeMillis()
        // A "sticky" broadcast: registerReceiver with a null receiver just returns the last value.
        val intent: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) {
            return Sample(now, null, "%", mapOf("status" to "Battery info not available"))
        }

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) 100.0 * level / scale else null

        val details = linkedMapOf<String, String>()

        // Temperature is already formatted as "31.5 °C" below.
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (tempTenths != Int.MIN_VALUE) {
            details["temperature"] = String.format(Locale.US, "%.1f °C", tempTenths / 10.0)
        }
        val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (voltage > 0) details["voltage"] = String.format(Locale.US, "%.2f V", voltage / 1000.0)

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        details["State"] = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        // Estimated time to full, only while charging. Returns -1 when unknown, so the row is left out then.
        if (charging) {
            val toFullMs = bm.computeChargeTimeRemaining()
            if (toFullMs >= 0) details["time to full"] = formatDuration(toFullMs)
        }
        val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        details["health"] = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }

        // CURRENT_NOW should be microamps, but some phones report milliamps.
        // Integer.MIN_VALUE means "not supported".
        val currentUa: Int = try {
            normalizeCurrentUa(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
        } catch (e: Exception) {
            Int.MIN_VALUE
        }
        details["current"] = if (currentUa != Int.MIN_VALUE) "${currentUa / 1000} mA" else "Not supported"

        // Power = |voltage (V) x current (A)|. Only shown when both readings are valid.
        if (voltage > 0 && currentUa != Int.MIN_VALUE) {
            val watts = (voltage / 1000.0) * (abs(currentUa) / 1_000_000.0)
            details["power"] = String.format(Locale.US, "%.1f W", watts)
        }
        try {
            val counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            if (counter != Int.MIN_VALUE && counter > 0) {
                details["charge counter"] = "${counter / 1000} mAh"
            }
        } catch (e: Exception) {
            // Ignore: not all devices support this.
        }

        addLongTermHealth(bm, intent, percent, details)

        // Machine-readable charging flag (1.0 = charging or full, 0.0 = not). Read via sample.extras, not details.
        val extras = mapOf("charging" to if (charging) 1.0 else 0.0)

        return Sample(now, percent, "%", details, extras = extras)
    }

    /**
     * Wear, cycle count, age and other long-term health readings.
     * Most of these need Android 14 (API 34) and a battery fuel gauge that reports them,
     * so each one is optional and simply omitted when the device does not provide it.
     *
     * @param bm The battery manager service, used for live properties.
     * @param intent The sticky battery broadcast, used for cycle count and technology.
     * @param percent The current charge percentage, or null if unknown.
     * @param details The detail map to fill in. Entries are added in place.
     */
    private fun addLongTermHealth(
        bm: BatteryManager,
        intent: Intent,
        percent: Double?,
        details: MutableMap<String, String>,
    ) {
        if (Build.VERSION.SDK_INT >= 34) {
            // Charge cycles, from the sticky broadcast (-1 or missing = unknown).
            val cycles = intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
            if (cycles >= 0) details["cycle count"] = cycles.toString()
        }

        // Optional sysfs readings (often blocked by SELinux for normal apps, so every read may be null).
        val fullUah = sysfsLong("charge_full")
        val designUah = designChargeUah
        if (fullUah != null && designUah != null && fullUah > 0 && designUah > 0) {
            val wear = (100.0 * fullUah / designUah).coerceAtMost(100.0)
            details["capacity health"] = String.format(Locale.US, "%.0f %%", wear)
            details["design capacity"] = String.format(Locale.US, "%.0f mAh", designUah / 1000.0)
        }
        if ("cycle count" !in details) sysfsLong("cycle_count")?.takeIf { it >= 0 }
            ?.let { details["cycle count"] = it.toString() }
        // Dates are usually seconds since the epoch.
        manufacturingDate?.takeIf { it > 1_000_000_000 }?.let {
            details["manufactured"] = formatDate(it)
            details["age"] = formatAge(it * 1000)
        }
        firstUsageDate?.takeIf { it > 1_000_000_000 }?.let {
            details["first used"] = formatDate(it)
            if ("age" !in details) details["age"] = formatAge(it * 1000)
        }

        // Estimated full capacity: charge counter (µAh) divided by the current charge fraction.
        // Only trustworthy when the level is well above 0, so ignore very low levels.
        val counterUah = prop(bm, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val estMah = if (counterUah != null && counterUah > 0 && percent != null && percent >= 10.0) {
            counterUah / 1000.0 / (percent / 100.0)
        } else null
        if (estMah != null) details["estimated capacity"] = String.format(Locale.US, "%.0f mAh", estMah)

        // Rated capacity from the framework's PowerProfile (hidden API, cached: it never changes).
        val design = designCapacity
        if (design != null && "design capacity" !in details) {
            details["design capacity"] = String.format(Locale.US, "%.0f mAh", design)
        }
        // "capacity health" is absent only when the sysfs wear reading was not valid, so the
        // rated capacity used here is always the PowerProfile value (no string parsing).
        if (estMah != null && design != null && "capacity health" !in details) {
            val health = (100.0 * estMah / design).coerceAtMost(100.0)
            details["estimated health"] = String.format(Locale.US, "%.0f %%", health)
        }

        // Energy still in the battery, in nWh (Long.MIN_VALUE = unsupported).
        try {
            val nwh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
            if (nwh != Long.MIN_VALUE && nwh > 0) {
                details["energy"] = String.format(Locale.US, "%.2f Wh", nwh / 1e9)
            }
        } catch (e: Exception) { /* not supported */ }

        // Chemistry (e.g. "Li-ion") and what the device is plugged into.
        intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() }
            ?.let { details["technology"] = it }
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val source = when {
            plugged and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "AC"
            plugged and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "USB"
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "Wireless"
            else -> null
        }
        if (source != null) details["power source"] = source
    }

    /**
     * Reads an integer battery property.
     *
     * @param bm The battery manager service.
     * @param id The property to read, such as [BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER].
     * @return The value, or null when the device does not support it or the read fails.
     */
    private fun prop(bm: BatteryManager, id: Int): Int? = try {
        bm.getIntProperty(id).takeIf { it != Int.MIN_VALUE }
    } catch (e: Exception) {
        null
    }

    /**
     * Formats a Unix timestamp as a localized medium-length date.
     *
     * @param epochSeconds Seconds since 1970-01-01 UTC.
     * @return The formatted date, e.g. "Mar 4, 2024".
     */
    private fun formatDate(epochSeconds: Long): String =
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * 1000))

    /**
     * Reads a number from /sys/class/power_supply/battery/, which is often blocked for normal apps.
     *
     * @param name The file name inside the battery folder, such as "charge_full".
     * @return The number, or null if the file is missing or unreadable.
     */
    private fun sysfsLong(name: String): Long? = try {
        java.io.File("/sys/class/power_supply/battery/$name").readText().trim().toLongOrNull()
    } catch (e: Exception) {
        null
    }

    /**
     * Formats how long ago something started, e.g. "1 y 3 mo", "4 mo" or "12 d".
     *
     * @param startMs The start time, in milliseconds since the epoch.
     * @return The age as short text. Never negative.
     */
    private fun formatAge(startMs: Long): String {
        val days = ((System.currentTimeMillis() - startMs) / 86_400_000L).coerceAtLeast(0)
        val years = days / 365
        val months = (days % 365) / 30
        return when {
            years > 0 -> "$years y $months mo"
            months > 0 -> "$months mo"
            else -> "$days d"
        }
    }

    /**
     * Rated battery capacity in mAh from the hidden PowerProfile class.
     * Returns null if the reflection fails or the value looks bogus (some devices report 0 or 1000).
     *
     * @return The rated capacity in mAh, or null if it cannot be read.
     */
    @SuppressLint("PrivateApi")
    private fun designCapacityMah(): Double? = try {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val profile = cls.getConstructor(Context::class.java).newInstance(context)
        val mah = cls.getMethod("getBatteryCapacity").invoke(profile) as Double
        mah.takeIf { it > 500 }
    } catch (e: Throwable) {
        null
    }
}

/**
 * Converts a raw CURRENT_NOW reading to microamps. The API says microamps, but some devices
 * report milliamps. A real microamp reading below 10 000 would be under 10 mA, which is
 * implausible for a phone that is on, so such small magnitudes are treated as milliamps.
 *
 * @param raw The raw reading; [Int.MIN_VALUE] means "not supported" and is returned unchanged.
 * @return The reading in microamps.
 */
internal fun normalizeCurrentUa(raw: Int): Int =
    if (raw == Int.MIN_VALUE || raw == 0 || kotlin.math.abs(raw) >= 10_000) raw else raw * 1000
