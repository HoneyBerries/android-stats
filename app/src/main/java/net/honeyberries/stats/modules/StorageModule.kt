package net.honeyberries.stats.modules

import android.os.Environment
import android.os.StatFs
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import net.honeyberries.stats.core.formatGb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Reports how full the internal (data) storage is, as a percentage of total space. */
class StorageModule : StatModule {
    override val id = "storage"
    override val title = "Storage"

    /**
     * Emits a storage usage sample every [intervalMs] milliseconds while collected.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow of samples with used percentage and free/total space details.
     */
    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        while (true) {
            val sample = try {
                val stat = StatFs(Environment.getDataDirectory().path)
                val total = stat.totalBytes
                val free = stat.availableBytes
                val used = if (total > 0) 100.0 * (total - free) / total else null
                Sample(
                    timestampMs = System.currentTimeMillis(),
                    value = used,
                    unit = "%",
                    details = mapOf(
                        "Space" to "${formatGb(free, 100.0)} free of ${formatGb(total, 100.0)}",
                    ),
                    // Numeric readings for widgets, so they do not have to parse the "Space" string.
                    extras = mapOf("freeBytes" to free.toDouble(), "totalBytes" to total.toDouble()),
                )
            } catch (e: Exception) {
                Sample(System.currentTimeMillis(), null, "%", mapOf("status" to "Storage not readable"))
            }
            emit(sample)
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

}
