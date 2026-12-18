package net.honeyberries.stats.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Shared, pure formatters for byte counts, rates and sizes. No android imports, so unit tests can use them.

/** Bytes per kibibyte, mebibyte and gibibyte, as doubles for division. */
private const val KIB = 1024.0
private const val MIB = 1024.0 * 1024.0
private const val GIB = 1024.0 * 1024.0 * 1024.0

/**
 * Formats a byte count with the largest sensible unit, e.g. "512 B", "38.4 KB", "2.1 MB" or "1.25 GB".
 *
 * @param bytes The size in bytes.
 * @return The human-readable size.
 */
fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / KIB)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / MIB)
    else -> String.format(Locale.US, "%.2f GB", bytes / GIB)
}

/**
 * Formats a data rate, picking the unit that fits best.
 * Examples: "0 B/s", "512 B/s", "12.3 KB/s", "4.5 MB/s". Negative input is shown as its magnitude.
 *
 * @param bytesPerSec The rate in bytes per second.
 * @return The rate as text with its unit.
 */
fun formatRate(bytesPerSec: Double): String {
    val b = abs(bytesPerSec)
    return when {
        b < 1.0 -> "0 B/s"
        b < KIB -> "${b.roundToInt()} B/s"
        b < MIB -> String.format(Locale.US, "%.1f KB/s", b / KIB)
        b < GIB -> String.format(Locale.US, "%.1f MB/s", b / MIB)
        else -> String.format(Locale.US, "%.1f GB/s", b / GIB)
    }
}

/**
 * Formats a byte count in binary gigabytes: one decimal below [wholeFrom] GB, whole numbers from it up.
 *
 * @param bytes The size in bytes.
 * @param wholeFrom The size in GB from which the number is shown without decimals.
 * @return The size as text, e.g. "3.5 GB" or "12 GB".
 */
fun formatGb(bytes: Long, wholeFrom: Double): String {
    val gb = bytes / GIB
    return if (gb >= wholeFrom) String.format(Locale.US, "%.0f GB", gb)
    else String.format(Locale.US, "%.1f GB", gb)
}
