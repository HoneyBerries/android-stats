package net.honeyberries.stats.modules

import android.app.ActivityManager
import android.content.Context
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/**
 * Reports how much RAM is in use, as a percentage of total memory.
 *
 * @property context Context used to reach the activity manager.
 */
class RamModule(private val context: Context) : StatModule {
    override val id = "ram"
    override val title = "Memory"

    /**
     * Emits a memory usage sample every [intervalMs] milliseconds while collected.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples with used percentage and memory details.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        while (true) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val usedBytes = info.totalMem - info.availMem
            val used = if (info.totalMem > 0) {
                100.0 * usedBytes / info.totalMem
            } else null
            emit(
                Sample(
                    timestampMs = System.currentTimeMillis(),
                    value = used,
                    unit = "%",
                    details = mapOf(
                        "Memory" to "${formatGb(usedBytes)} used of ${formatGb(info.totalMem)}",
                        "Available" to formatGb(info.availMem),
                        "Low memory" to info.lowMemory.toString(),
                    ),
                )
            )
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Formats a byte count in binary gigabytes: one decimal below 10 GB, whole numbers from 10 GB up.
     *
     * @param bytes The size in bytes.
     * @return The size as text, e.g. "3.5 GB" or "12 GB".
     */
    private fun formatGb(bytes: Long): String {
        val gb = bytes / GB
        return if (gb >= 10.0) String.format(Locale.US, "%.0f GB", gb)
        else String.format(Locale.US, "%.1f GB", gb)
    }

    private companion object {
        const val GB = 1024.0 * 1024.0 * 1024.0
    }
}
