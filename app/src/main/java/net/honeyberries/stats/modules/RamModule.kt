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

/** Reports how much RAM is in use, as a percentage. */
class RamModule(private val context: Context) : StatModule {
    override val id = "ram"
    override val title = "Memory"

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

    /** Binary GB with one decimal below 10 GB, whole numbers from 10 GB up. */
    private fun formatGb(bytes: Long): String {
        val gb = bytes / GB
        return if (gb >= 10.0) String.format(Locale.US, "%.0f GB", gb)
        else String.format(Locale.US, "%.1f GB", gb)
    }

    private companion object {
        const val GB = 1024.0 * 1024.0 * 1024.0
    }
}
