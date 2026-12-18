package net.honeyberries.stats.modules

import android.net.TrafficStats
import android.os.SystemClock
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/** Reports download speed (value) and upload speed (details) in bytes per second. */
class NetworkModule : StatModule {
    override val id = "network"
    override val title = "Network"

    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        var lastRx = TrafficStats.getTotalRxBytes()
        var lastTx = TrafficStats.getTotalTxBytes()
        var lastTime = SystemClock.elapsedRealtime()
        var first = true
        while (true) {
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val time = SystemClock.elapsedRealtime()
            val seconds = (time - lastTime) / 1000.0
            val unsupported = rx == TrafficStats.UNSUPPORTED.toLong() ||
                tx == TrafficStats.UNSUPPORTED.toLong()

            val sample = if (first || unsupported || seconds <= 0.0) {
                // First sample has no previous reading to compare against.
                val details = if (unsupported) mapOf("status" to "Traffic stats unsupported") else emptyMap()
                Sample(System.currentTimeMillis(), null, "B/s", details)
            } else {
                // Guard against counters resetting (negative delta).
                val down = maxOf(0L, rx - lastRx) / seconds
                val up = maxOf(0L, tx - lastTx) / seconds
                Sample(
                    System.currentTimeMillis(), down, "B/s",
                    mapOf(
                        "Download" to formatRate(down),
                        "Upload" to formatRate(up),
                    ) + totals(rx, tx),
                    extras = mapOf("upload" to up),
                )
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
     * Data moved since boot: overall, plus the mobile / Wi-Fi split.
     * Mobile counters can be unsupported; Wi-Fi is "everything that wasn't mobile".
     */
    private fun totals(rx: Long, tx: Long): Map<String, String> {
        val out = linkedMapOf(
            "Downloaded (since boot)" to formatBytes(rx),
            "Uploaded (since boot)" to formatBytes(tx),
        )
        val mobileRx = TrafficStats.getMobileRxBytes()
        val mobileTx = TrafficStats.getMobileTxBytes()
        val unsupported = TrafficStats.UNSUPPORTED.toLong()
        if (mobileRx != unsupported && mobileTx != unsupported) {
            out["Mobile data"] = "${formatBytes(mobileRx)} down / ${formatBytes(mobileTx)} up"
            out["Wi-Fi and other"] =
                "${formatBytes(maxOf(0L, rx - mobileRx))} down / ${formatBytes(maxOf(0L, tx - mobileTx))} up"
        }
        return out
    }

    /** Auto-scaled size: "512 B", "38.4 KB", "2.1 MB" or "1.3 GB". */
    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    /** Auto-scaled rate: "512 B/s", "38.4 KB/s" or "2.1 MB/s". */
    private fun formatRate(bytesPerSec: Double): String = when {
        bytesPerSec < 1024.0 -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
        bytesPerSec < 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
        else -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
    }
}
