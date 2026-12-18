package net.honeyberries.stats.modules

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Calendar
import java.util.Locale

/**
 * Checks whether the user has granted "Usage access", which the network history queries need.
 *
 * @param context Any Android context, used to reach the system services.
 * @return `true` if usage access is granted, `false` otherwise.
 */
fun hasUsageAccess(context: Context): Boolean {
    val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
    ) == AppOpsManager.MODE_ALLOWED
}

/**
 * Converts two cumulative byte counters into a transfer rate.
 *
 * A counter that went backwards (reset, for example after a reboot) gives 0 instead of a negative
 * rate. A previous reading of -1 (the "unsupported" marker) is rejected, because subtracting it
 * would produce a false spike.
 *
 * @param prev The counter value from the earlier reading.
 * @param cur The counter value from the current reading.
 * @param seconds Time between the two readings, in seconds.
 * @return The rate in bytes per second, or null if it cannot be computed (no time elapsed,
 *   a negative input, or a non-finite result).
 */
internal fun bytesPerSecond(prev: Long, cur: Long, seconds: Double): Double? {
    if (seconds <= 0.0 || prev < 0L || cur < 0L) return null
    if (cur < prev) return 0.0 // Counter reset.
    val rate = (cur - prev) / seconds
    return if (rate.isFinite()) rate else null
}

/**
 * Reports network speed in bytes per second: download as the main value, upload in the details
 * and in [Sample.extras] under "upload" so widgets can graph it.
 *
 * @property context Application context, used for the network statistics services.
 */
class NetworkModule(private val context: Context) : StatModule {
    override val id = "network"
    override val title = "Network"

    /**
     * Emits a network speed sample every [intervalMs] milliseconds while collected.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples. The value is null on the first sample (no earlier reading to
     *   compare against) and when the device does not support traffic counters.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        var lastRx = TrafficStats.getTotalRxBytes()
        var lastTx = TrafficStats.getTotalTxBytes()
        var lastTime = SystemClock.elapsedRealtime()
        var first = true
        var usage: Map<String, String> = emptyMap()
        var usageAt = 0L
        while (true) {
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val time = SystemClock.elapsedRealtime()
            // Usage-access queries are slower than TrafficStats, so refresh them at most every 15 s.
            if (time - usageAt >= 15_000L) {
                usage = usageToday()
                usageAt = time
            }
            val seconds = (time - lastTime) / 1000.0
            val unsupported = rx == TrafficStats.UNSUPPORTED.toLong() ||
                tx == TrafficStats.UNSUPPORTED.toLong()

            val sample = if (first || unsupported) {
                // First sample has no previous reading to compare against.
                val details = if (unsupported) mapOf("status" to "Traffic stats unsupported") else emptyMap()
                Sample(System.currentTimeMillis(), null, "B/s", details)
            } else {
                // Null when no time elapsed or a reading is invalid; counter resets give 0.
                val down = bytesPerSecond(lastRx, rx, seconds)
                val up = bytesPerSecond(lastTx, tx, seconds)
                if (down == null || up == null) {
                    Sample(System.currentTimeMillis(), null, "B/s")
                } else {
                    Sample(
                        System.currentTimeMillis(), down, "B/s",
                        mapOf(
                            "Download" to formatRate(down),
                            "Upload" to formatRate(up),
                        ) + totals(rx, tx) + usage,
                        extras = mapOf("upload" to up),
                    )
                }
            }
            first = false
            lastRx = rx
            lastTx = tx
            lastTime = time
            emit(sample)
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Builds the "since boot" totals shown in the details, summed over every interface
     * (Wi-Fi, mobile, tethering and so on).
     *
     * @param rx Total bytes received since boot.
     * @param tx Total bytes sent since boot.
     * @return Formatted download and upload totals, keyed by label.
     */
    private fun totals(rx: Long, tx: Long): Map<String, String> = linkedMapOf(
        "Downloaded (since boot)" to formatBytes(rx),
        "Uploaded (since boot)" to formatBytes(tx),
    )

    /**
     * Today's Wi-Fi and mobile data from NetworkStatsManager (real per-transport counters).
     * Empty when usage access has not been granted; the detail page then shows a grant button.
     *
     * @return Formatted "today" totals for Wi-Fi and mobile, or an empty map if unavailable.
     */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // The networkType overload is the only one that works on API 30.
    private fun usageToday(): Map<String, String> {
        if (!hasUsageAccess(context)) return emptyMap()
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = System.currentTimeMillis()

        fun read(type: Int): String? = try {
            val b = manager.querySummaryForDevice(type, null, start, end)
            "${formatBytes(b.rxBytes)} down / ${formatBytes(b.txBytes)} up"
        } catch (e: Exception) {
            null // e.g. no SIM, or the platform refused the query
        }

        return buildMap {
            read(ConnectivityManager.TYPE_WIFI)?.let { put("Wi-Fi today", it) }
            read(ConnectivityManager.TYPE_MOBILE)?.let { put("Mobile today", it) }
        }
    }

    /**
     * Formats a byte count with the largest sensible unit, e.g. "512 B", "38.4 KB", "2.1 MB" or "1.25 GB".
     *
     * @param bytes The size in bytes.
     * @return The human-readable size.
     */
    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    /**
     * Formats a transfer speed with the largest sensible unit, e.g. "512 B/s", "38.4 KB/s" or "2.1 MB/s".
     *
     * @param bytesPerSec The speed in bytes per second.
     * @return The human-readable speed.
     */
    private fun formatRate(bytesPerSec: Double): String = when {
        bytesPerSec < 1024.0 -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
        bytesPerSec < 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
        else -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
    }
}
