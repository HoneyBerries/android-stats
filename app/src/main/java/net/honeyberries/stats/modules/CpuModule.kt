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
import kotlin.time.Duration.Companion.milliseconds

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
     * Core numbers to scan. availableProcessors() counts only online cores, so a hot-plugged core
     * that is switched off would disappear and shift the cluster labels. The kernel lists every
     * possible core in /sys/devices/system/cpu/possible, so that is read first. The list never
     * changes while the app runs, so it is read once.
     */
    private val coreIndices: List<Int> by lazy {
        listOf("possible", "present")
            .firstNotNullOfOrNull { readCpuList("$CPU_ROOT/$it") }
            ?: (0 until Runtime.getRuntime().availableProcessors()).toList()
    }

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
            delay(intervalMs.milliseconds)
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

        val cores = coreIndices.map { readCore(it) }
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

        val positions = cores.mapNotNull { clockPosition(it.curKhz, it.minKhz, it.maxKhz) }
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
     * @return The core's readings. Fields that cannot be read are null. An offline core has no
     *   cpufreq files, so its current clock is null and it is skipped as unreadable.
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
}

/**
 * Reads a kernel CPU list file such as /sys/devices/system/cpu/possible.
 *
 * @param path Full path of the sysfs file.
 * @return The core numbers, or null when the file is missing or holds no cores.
 */
private fun readCpuList(path: String): List<Int>? = try {
    parseCpuList(File(path).readText()).takeIf { it.isNotEmpty() }
} catch (e: Exception) {
    null
}

/**
 * Parses the kernel's CPU list format, such as "0-3,5,7-8", into core numbers.
 * Whitespace is ignored. Any malformed token makes the whole input invalid.
 *
 * @param text The list as read from sysfs.
 * @return The sorted core numbers without duplicates, or an empty list if the text is garbage.
 */
internal fun parseCpuList(text: String): List<Int> {
    val result = sortedSetOf<Int>()
    for (token in text.filterNot { it.isWhitespace() }.split(',')) {
        if (token.isEmpty()) continue
        val bounds = token.split('-').map { it.toIntOrNull() ?: return emptyList() }
        when (bounds.size) {
            1 -> result.add(bounds[0])
            2 -> {
                if (bounds[0] > bounds[1]) return emptyList()
                result.addAll(bounds[0]..bounds[1])
            }
            else -> return emptyList()
        }
    }
    return result.toList()
}

/**
 * Where a core sits between its min and max clock, 0.0 to 1.0. The min defaults to 0 when it is
 * unknown. When max is not above min, the position is the current clock divided by the max.
 *
 * @param curKhz Current clock speed in kHz, or null if unknown.
 * @param minKhz Lowest clock speed in kHz, or null if unknown.
 * @param maxKhz Highest clock speed in kHz, or null if unknown.
 * @return The clock position from 0.0 to 1.0, or null if the current or max clock is unknown.
 */
internal fun clockPosition(curKhz: Double?, minKhz: Double?, maxKhz: Double?): Double? {
    val cur = curKhz ?: return null
    val max = maxKhz ?: return null
    if (max <= 0.0) return null
    val min = minKhz ?: 0.0
    val fraction = if (max > min) (cur - min) / (max - min) else cur / max
    return fraction.coerceIn(0.0, 1.0)
}

/**
 * Formats a clock speed, in GHz from 1000 MHz up and in MHz below that.
 *
 * @param mhz The clock speed in megahertz.
 * @return The formatted speed, e.g. "2.40 GHz" or "780 MHz".
 */
internal fun formatMhz(mhz: Double): String {
    // Decide on the rounded whole MHz, so 999.6 shows as "1.00 GHz" rather than "1000 MHz".
    val whole = mhz.roundToInt()
    return if (whole >= 1000) String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
    else "$whole MHz"
}

/**
 * Describes a group of cores in plain words.
 *
 * @param indices The core numbers in the group.
 * @return "core 5" for one core, "cores 0-3" for a contiguous run, or an explicit list such as
 *   "cores 0, 2, 5" otherwise.
 */
internal fun coreRange(indices: List<Int>): String {
    val sorted = indices.sorted()
    if (sorted.size == 1) return "core ${sorted[0]}"
    val contiguous = sorted.last() - sorted.first() + 1 == sorted.size
    return if (contiguous) "cores ${sorted.first()}-${sorted.last()}"
    else "cores " + sorted.joinToString(", ")
}
