package net.honeyberries.stats.core

import kotlinx.coroutines.flow.Flow

/**
 * One reading from a module.
 *
 * @property timestampMs When the reading was taken, in milliseconds since the epoch.
 * @property value The main number, or null when the metric is unavailable on this device.
 * @property unit The unit of [value], such as "%" or "B/s".
 * @property details Extra text readings shown on the detail page. The "status" key is reserved
 *   for the reason the metric is unavailable; don't use it for ordinary data.
 * @property extras Extra numeric readings (e.g. "upload" in bytes/s) so widgets can graph them
 *   without parsing text.
 */
data class Sample(
    val timestampMs: Long,
    val value: Double?,
    val unit: String,
    val details: Map<String, String> = emptyMap(),
    val extras: Map<String, Double> = emptyMap(),
)

/**
 * A metric source (CPU, RAM, battery and so on) that the app can sample.
 *
 * @property id Short unique key for the module, such as "cpu" or "ram".
 * @property title Name shown to the user.
 */
interface StatModule {
    val id: String
    val title: String

    /**
     * Starts sampling this metric.
     *
     * @param intervalMs Time between samples, in milliseconds.
     * @return A flow that emits a [Sample] every [intervalMs] while collected. It stops when the
     *   collector cancels.
     */
    fun samples(intervalMs: Long): Flow<Sample>
}
