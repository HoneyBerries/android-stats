package net.honeyberries.stats.modules

import android.os.Environment
import android.os.StatFs
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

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
        val gb = 1024.0 * 1024.0 * 1024.0
        while (true) {
            val sample = try {
                val stat = StatFs(Environment.getDataDirectory().path)
                val total = stat.totalBytes
                val free = stat.availableBytes
                val used = if (total > 0) 100.0 * (total - free) / total else null
                Sample(
                    System.currentTimeMillis(), used, "%",
                    mapOf(
                        "Space" to "${formatGb(free / gb)} free of ${formatGb(total / gb)}",
                    ),
                )
            } catch (e: Exception) {
                Sample(System.currentTimeMillis(), null, "%", mapOf("status" to "Storage not readable"))
            }
            emit(sample)
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Formats a size in gigabytes: one decimal for small sizes, whole numbers from 100 GB up.
     *
     * @param gb The size in gigabytes.
     * @return The size as text, e.g. "56.2 GB" or "128 GB".
     */
    private fun formatGb(gb: Double): String =
        if (gb >= 100.0) String.format(Locale.US, "%.0f GB", gb)
        else String.format(Locale.US, "%.1f GB", gb)
}
