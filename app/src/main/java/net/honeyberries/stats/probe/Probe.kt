package net.honeyberries.stats.probe

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.HardwarePropertiesManager
import android.os.PowerManager
import java.io.File

/** One line of the probe report. */
data class ProbeResult(
    val path: String,    // file path or API name
    val ok: Boolean,     // true if we could read it
    val detail: String   // first 200 chars of content, or the error message
)

/**
 * Tries to read one file and records whether it worked, along with its contents or the error.
 *
 * @param path the file to read, such as a /proc or /sys path.
 * @return the outcome as a [ProbeResult].
 */
private fun readFile(path: String): ProbeResult = try {
    // File.readText on /proc and /sys files works (they report size 0, but readText reads the stream).
    val text = File(path).readText().trim()
    ProbeResult(path, true, text.take(200))
} catch (e: Exception) {
    // Typically FileNotFoundException with "(Permission denied)" i.e. EACCES, or ENOENT.
    ProbeResult(path, false, e.message ?: e.javaClass.simpleName)
}

/**
 * Runs one API call and records either its value or the error it threw.
 *
 * @param name the label to show for this check.
 * @param block the code that makes the call and returns its value as text.
 * @return the outcome as a [ProbeResult].
 */
private fun api(name: String, block: () -> String): ProbeResult = try {
    ProbeResult(name, true, block().take(200))
} catch (e: Exception) {
    ProbeResult(name, false, "${e.javaClass.simpleName}: ${e.message}")
}

/**
 * Checks every sensor and API this app might use, and reports which ones a normal app can read.
 * Call this off the main thread, because it does file reads.
 *
 * @param context used to reach system services such as the battery and power managers.
 * @return one [ProbeResult] per check, in the order they were run.
 */
fun runProbe(context: Context): List<ProbeResult> {
    val results = mutableListOf<ProbeResult>()

    // Global system files
    listOf(
        "/proc/stat",
        "/proc/meminfo",
        "/proc/loadavg",
        "/sys/devices/system/cpu/present"
    ).forEach { results += readFile(it) }

    // Per-core cpufreq files
    val cores = Runtime.getRuntime().availableProcessors()
    val cpuFiles = listOf(
        "cpufreq/scaling_cur_freq",
        "cpufreq/cpuinfo_cur_freq",
        "cpufreq/scaling_max_freq",
        "cpufreq/cpuinfo_max_freq",
        "cpufreq/scaling_governor"
    )
    for (i in 0 until cores) {
        for (f in cpuFiles) {
            results += readFile("/sys/devices/system/cpu/cpu$i/$f")
        }
    }

    // Thermal zone 0
    results += readFile("/sys/class/thermal/thermal_zone0/temp")
    results += readFile("/sys/class/thermal/thermal_zone0/type")

    // PowerManager thermal headroom (NaN means unsupported)
    results += api("PowerManager.getThermalHeadroom(10)") {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val h = pm.getThermalHeadroom(10)
        if (h.isNaN()) throw IllegalStateException("NaN (unsupported)") else h.toString()
    }

    // Battery temperature from the sticky broadcast (tenths of a degree C)
    results += api("Battery EXTRA_TEMPERATURE") {
        val intent: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: throw IllegalStateException("no sticky battery intent")
        val t = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (t == Int.MIN_VALUE) throw IllegalStateException("extra missing") else "$t (tenths of C)"
    }

    // BatteryManager properties (Int.MIN_VALUE means unsupported)
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    results += api("BATTERY_PROPERTY_CURRENT_NOW") {
        val v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (v == Int.MIN_VALUE) throw IllegalStateException("unsupported (MIN_VALUE)") else "$v uA"
    }
    results += api("BATTERY_PROPERTY_CHARGE_COUNTER") {
        val v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        if (v == Int.MIN_VALUE) throw IllegalStateException("unsupported (MIN_VALUE)") else "$v uAh"
    }

    // Battery health: the sources BatteryModule uses for cycles, wear and age.
    results += api("Battery EXTRA_CYCLE_COUNT (API 34+)") {
        if (Build.VERSION.SDK_INT < 34) throw IllegalStateException("needs Android 14")
        val intent: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: throw IllegalStateException("no sticky battery intent")
        val c = intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
        if (c < 0) throw IllegalStateException("extra missing") else "$c cycles"
    }
    results += api("BATTERY_PROPERTY_ENERGY_COUNTER") {
        val v = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        if (v == Long.MIN_VALUE) throw IllegalStateException("unsupported (MIN_VALUE)") else "$v nWh"
    }
    results += api("PowerProfile.getBatteryCapacity (design capacity, reflection)") {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val profile = cls.getConstructor(Context::class.java).newInstance(context)
        "${cls.getMethod("getBatteryCapacity").invoke(profile)} mAh"
    }
    listOf(
        "charge_full", "charge_full_design", "cycle_count", "manufacturing_date", "first_usage_date"
    ).forEach { results += readFile("/sys/class/power_supply/battery/$it") }

    // HardwarePropertiesManager: expected to throw SecurityException for normal apps
    val hpm = context.getSystemService(Context.HARDWARE_PROPERTIES_SERVICE) as? HardwarePropertiesManager
    results += api("HardwarePropertiesManager.getCpuUsages()") {
        if (hpm == null) throw IllegalStateException("service unavailable")
        "returned ${hpm.cpuUsages?.size} entries"
    }
    results += api("HardwarePropertiesManager.getDeviceTemperatures(CPU)") {
        if (hpm == null) throw IllegalStateException("service unavailable")
        val t = hpm.getDeviceTemperatures(
            HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU,
            HardwarePropertiesManager.TEMPERATURE_CURRENT
        )
        t.joinToString()
    }

    return results
}
