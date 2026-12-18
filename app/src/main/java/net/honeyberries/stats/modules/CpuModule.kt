package net.honeyberries.stats.modules

import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** Debug switch: when true, the module behaves as if no CPU clock can be read. Keep it false when committing. */
private const val FORCE_UNAVAILABLE = false

private const val CPU_ROOT = "/sys/devices/system/cpu"
private const val UNIT = "%"
private const val STATUS_UNAVAILABLE = "CPU clock is not readable on this device"
private const val STATUS_NO_MAX = "CPU max clock is not readable on this device"

/**
 * Reports how close the cores are to their own maximum clock, as a percentage (0-100).
 *
 * Without root, Android blocks /proc/stat, so this is a clock position, not CPU usage. Each core
 * is scaled against its own min/max frequency, so clusters with different max clocks (for example
 * the big, mid and little cores on a Pixel) are never averaged as raw MHz.
 */
class CpuModule : StatModule {
    override val id = "cpu"
    override val title = "CPU"

    /**
     * Emits a CPU clock-position sample every [intervalMs] milliseconds while collected.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples. The value is null when the clock speeds cannot be read.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        while (true) {
            val sample = try {
                readCpu()
            } catch (e: Exception) {
                unavailable()
            }
            emit(sample)
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * One core's clock readings, in kHz. Any frequency is null when it cannot be read.
     *
     * @property index The core number.
     * @property curKhz Current clock speed.
     * @property minKhz Lowest clock speed the core supports.
     * @property maxKhz Highest clock speed the core supports.
     */
    private class CoreReading(
        val index: Int,
        val curKhz: Double?,
        val minKhz: Double?,
        val maxKhz: Double?,
    )

    /**
     * Reads every core and builds the full CPU sample with per-cluster and per-core details.
     *
     * @return The sample. Its value is the average clock position across cores (0-100 %),
     *   or null with a status message when the clocks cannot be read.
     */
    private fun readCpu(): Sample {
        val now = System.currentTimeMillis()
        if (FORCE_UNAVAILABLE) return unavailable(now)

        val cores = (0 until Runtime.getRuntime().availableProcessors()).map { readCore(it) }
        val readable = cores.filter { it.curKhz != null }
        if (readable.isEmpty()) return unavailable(now)

        val details = linkedMapOf<String, String>()

        val averageMhz = readable.map { it.curKhz!! / 1000.0 }.average()
        details["Average clock"] = formatMhz(averageMhz)

        // Group cores by identical max frequency, lowest cluster first.
        val clusters = cores
            .filter { it.maxKhz != null }
            .groupBy { it.maxKhz!! }
            .toSortedMap()
        clusters.entries.forEachIndexed { i, (maxKhz, members) ->
            val liveMhz = members.mapNotNull { m -> m.curKhz?.let { it / 1000.0 } }
            if (liveMhz.isEmpty()) return@forEachIndexed
            val clusterAverage = liveMhz.average()
            val label = "Cluster ${i + 1} (${coreRange(members.map { it.index })})"
            details[label] = "${formatMhz(clusterAverage)} / ${formatMhz(maxKhz / 1000.0)} max"
        }

        for (core in readable) {
            details["cpu${core.index}"] = formatMhz(core.curKhz!! / 1000.0)
        }

        val positions = cores.mapNotNull { positionOf(it) }
        if (positions.isEmpty()) {
            // Current clocks are readable, but no core has a usable max frequency to scale against.
            details["status"] = STATUS_NO_MAX
            return Sample(now, null, UNIT, details)
        }
        return Sample(now, positions.average() * 100.0, UNIT, details)
    }

    /**
     * Reads the current, min and max clock speeds of one core from sysfs.
     *
     * @param index The core number, such as 0 for "cpu0".
     * @return The core's readings. Fields that cannot be read are null.
     */
    private fun readCore(index: Int): CoreReading {
        val base = "$CPU_ROOT/cpu$index/cpufreq"
        return CoreReading(
            index = index,
            curKhz = readKhz("$base/scaling_cur_freq") ?: readKhz("$base/cpuinfo_cur_freq"),
            minKhz = readKhz("$base/cpuinfo_min_freq") ?: readKhz("$base/scaling_min_freq"),
            maxKhz = readKhz("$base/cpuinfo_max_freq") ?: readKhz("$base/scaling_max_freq"),
        )
    }

    /**
     * Where the core sits between its min and max clock, 0.0 to 1.0. Returns null when the
     * current or max frequency is unknown.
     *
     * @param core The core's clock readings.
     * @return The clock position as a fraction from 0.0 to 1.0, or null if it cannot be computed.
     */
    private fun positionOf(core: CoreReading): Double? {
        val cur = core.curKhz ?: return null
        val max = core.maxKhz ?: return null
        val min = core.minKhz ?: 0.0
        val fraction = if (max > min) (cur - min) / (max - min) else cur / max
        return fraction.coerceIn(0.0, 1.0)
    }

    /**
     * Reads a sysfs file holding one number (kHz). Returns null when the file is missing, blank,
     * non-numeric, or zero or negative, which all count as unreadable.
     *
     * @param path Full path of the sysfs file.
     * @return The value in kHz, or null if it cannot be read.
     */
    private fun readKhz(path: String): Double? = try {
        File(path).readText().trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    } catch (e: Exception) {
        null
    }

    /**
     * Builds a sample that reports the CPU clock as not readable.
     *
     * @param now Timestamp for the sample, in milliseconds since the epoch.
     * @return A sample with a null value and an explanatory status message.
     */
    private fun unavailable(now: Long = System.currentTimeMillis()): Sample =
        Sample(now, null, UNIT, mapOf("status" to STATUS_UNAVAILABLE))

    /**
     * Formats a clock speed, in GHz from 1000 MHz up and in MHz below that.
     *
     * @param mhz The clock speed in megahertz.
     * @return The formatted speed, e.g. "2.40 GHz" or "780 MHz".
     */
    private fun formatMhz(mhz: Double): String =
        if (mhz >= 1000.0) String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
        else "${mhz.roundToInt()} MHz"

    /**
     * Describes a group of cores in plain words.
     *
     * @param indices The core numbers in the group.
     * @return "core 5" for one core, "cores 0-3" for a contiguous run, or an explicit list such as
     *   "cores 0, 2, 5" otherwise.
     */
    private fun coreRange(indices: List<Int>): String {
        val sorted = indices.sorted()
        if (sorted.size == 1) return "core ${sorted[0]}"
        val contiguous = sorted.last() - sorted.first() + 1 == sorted.size
        return if (contiguous) "cores ${sorted.first()}-${sorted.last()}"
        else "cores " + sorted.joinToString(", ")
    }
}
