package net.honeyberries.stats.modules

import android.app.ActivityManager
import android.content.Context
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import net.honeyberries.stats.core.formatGb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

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
                        "Memory" to "${formatGb(usedBytes, 10.0)} used of ${formatGb(info.totalMem, 10.0)}",
                        "Available" to formatGb(info.availMem, 10.0),
                        "Low memory" to info.lowMemory.toString(),
                    ),
                )
            )
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

}
