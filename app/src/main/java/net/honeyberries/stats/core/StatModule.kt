package net.honeyberries.stats.core

import kotlinx.coroutines.flow.Flow

/** One reading from a module. [value] is null when the metric is unavailable on this device. */
data class Sample(
    val timestampMs: Long,
    val value: Double?,
    val unit: String,
    val details: Map<String, String> = emptyMap(),
    /** Extra numeric readings (e.g. "upload" in bytes/s) so widgets can graph them without parsing text. */
    val extras: Map<String, Double> = emptyMap(),
)

/** A metric (CPU, RAM, battery...), mirroring a MacStats module. */
interface StatModule {
    val id: String
    val title: String
    /** Emits a Sample every [intervalMs] while collected; stops when the collector cancels. */
    fun samples(intervalMs: Long): Flow<Sample>
}
