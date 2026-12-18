package net.honeyberries.stats.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Shared, pure formatters for byte counts, rates and sizes. No android imports, so unit tests can use them.

/** Bytes per kibibyte, mebibyte and gibibyte, as doubles for division. */
private const val KIB = 1024.0
private const val MIB = 1024.0 * 1024.0
private const val GIB = 1024.0 * 1024.0 * 1024.0

/*
 * Unit choice is made AFTER rounding to the displayed precision. Otherwise a value such as
 * 1023.9 B/s would be shown as "1024 B/s" instead of "1.0 KB/s". Each formatter rounds to one
 * decimal (or to a whole number for B/s), and if the rounded text reaches the next unit's
 * threshold (1024), it moves on to that unit.
 */

/**
 * Formats a byte count with the largest sensible unit, e.g. "512 B", "38.4 KB", "2.1 MB" or "1.25 GB".
 * A value just below a unit boundary is promoted: 1048575 bytes gives "1.0 MB", not "1024.0 KB".
 *
 * @param bytes The size in bytes.
 * @return The human-readable size.
 */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    // Round to one decimal first; if that reaches 1024 KB, the value belongs to MB.
    val kbText = String.format(Locale.US, "%.1f", bytes / KIB)
    if (kbText.toDouble() < 1024.0) return "$kbText KB"
    val mbText = String.format(Locale.US, "%.1f", bytes / MIB)
    if (mbText.toDouble() < 1024.0) return "$mbText MB"
    return String.format(Locale.US, "%.2f GB", bytes / GIB)
}

/**
 * Formats a data rate, picking the unit that fits best.
 * Examples: "0 B/s", "512 B/s", "12.3 KB/s", "4.5 MB/s". Negative input is shown as its magnitude.
 * A value that rounds up to 1024 in one unit is promoted: 1023.9 gives "1.0 KB/s".
 *
 * @param bytesPerSec The rate in bytes per second.
 * @return The rate as text with its unit.
 */
fun formatRate(bytesPerSec: Double): String {
    val b = abs(bytesPerSec)
    if (b < 1.0) return "0 B/s"
    // Whole bytes; if that rounds to 1024 B/s or more, fall through to KB/s.
    val whole = b.roundToInt()
    if (whole < 1024) return "$whole B/s"
    val kbText = String.format(Locale.US, "%.1f", b / KIB)
    if (kbText.toDouble() < 1024.0) return "$kbText KB/s"
    val mbText = String.format(Locale.US, "%.1f", b / MIB)
    if (mbText.toDouble() < 1024.0) return "$mbText MB/s"
    return String.format(Locale.US, "%.1f GB/s", b / GIB)
}

/**
 * Formats a byte count in binary gigabytes: one decimal below [wholeFrom] GB, whole numbers from it up.
 * The check uses the one-decimal rounded value, so 9.96 GB with a threshold of 10 shows "10 GB",
 * not "10.0 GB".
 *
 * @param bytes The size in bytes.
 * @param wholeFrom The size in GB from which the number is shown without decimals.
 * @return The size as text, e.g. "3.5 GB" or "12 GB".
 */
fun formatGb(bytes: Long, wholeFrom: Double): String {
    val gb = bytes / GIB
    val oneDecimal = String.format(Locale.US, "%.1f", gb)
    return if (oneDecimal.toDouble() >= wholeFrom) String.format(Locale.US, "%.0f GB", gb)
    else "$oneDecimal GB"
}

/**
 * Formats a duration in milliseconds as hours and minutes, e.g. "1 h 20 min" or "35 min".
 * Seconds are dropped (the value is rounded down to whole minutes). Hours are shown only when
 * there is at least one. Negative input is clamped to "0 min".
 *
 * @param ms The duration in milliseconds.
 * @return The duration as short text.
 */
fun formatDuration(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "$hours h $minutes min" else "$minutes min"
}
