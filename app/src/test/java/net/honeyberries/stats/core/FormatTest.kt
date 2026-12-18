package net.honeyberries.stats.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests for the pure byte, rate and size formatters in [Format.kt]. */
class FormatTest {

    // ---- formatRate ----

    @Test
    fun rate_zeroAndSubByteShowZero() {
        assertEquals("0 B/s", formatRate(0.0))
        assertEquals("0 B/s", formatRate(0.4))
    }

    @Test
    fun rate_bytesRangeRoundsToWholeNumber() {
        assertEquals("1 B/s", formatRate(1.0))
        assertEquals("512 B/s", formatRate(512.0))
    }

    @Test
    fun rate_justBelowKibibyteIsPromotedToKb() {
        // 1023.9 would round to 1024 B/s, so it moves up to KB/s instead.
        assertEquals("1.0 KB/s", formatRate(1023.9))
        assertEquals("1.0 KB/s", formatRate(1023.5))
        // 1023.4 still rounds to 1023 and stays in bytes.
        assertEquals("1023 B/s", formatRate(1023.4))
    }

    @Test
    fun rate_exactlyOneKibibyteSwitchesToKb() {
        assertEquals("1.0 KB/s", formatRate(1024.0))
    }

    @Test
    fun rate_justBelowMebibyteIsPromotedToMb() {
        // 1023.96 KB/s rounds to 1024.0 KB/s, so it shows as 1.0 MB/s.
        assertEquals("1.0 MB/s", formatRate(1023.96 * 1024))
        assertEquals("1.0 MB/s", formatRate(1048575.0))
    }

    @Test
    fun rate_mebibyteAndGibibyteRanges() {
        assertEquals("1.5 MB/s", formatRate(1.5 * 1024 * 1024))
        assertEquals("2.0 GB/s", formatRate(2.0 * 1024 * 1024 * 1024))
    }

    @Test
    fun rate_negativeIsShownAsMagnitude() {
        assertEquals("2.0 KB/s", formatRate(-2048.0))
    }

    // ---- formatBytes ----

    @Test
    fun bytes_unitBoundaries() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("1023 B", formatBytes(1023L))
        assertEquals("1.0 KB", formatBytes(1024L))
        assertEquals("1.5 KB", formatBytes(1536L))
        assertEquals("1.0 MB", formatBytes(1024L * 1024))
        assertEquals("5.0 MB", formatBytes(5L * 1024 * 1024))
        assertEquals("1.00 GB", formatBytes(1024L * 1024 * 1024))
        assertEquals("1.25 GB", formatBytes(1_342_177_280L))
    }

    @Test
    fun bytes_justBelowBoundaryIsPromoted() {
        // 1023.96 KB rounds to 1024.0 KB, so it is shown as 1.0 MB, not "1024.0 KB".
        assertEquals("1.0 MB", formatBytes(1048575L))
        // 1023.96 MB rounds to 1024.0 MB, so it is shown as 1.00 GB, not "1024.0 MB".
        assertEquals("1.00 GB", formatBytes(1073741823L))
        // 1023.4 KB still rounds to 1023.4 and stays in KB.
        assertEquals("1023.4 KB", formatBytes(1047961L))
    }

    // ---- formatGb ----

    @Test
    fun gb_belowThresholdShowsOneDecimal() {
        val threeAndAHalfGb = 3L * 1024 * 1024 * 1024 + 512L * 1024 * 1024
        assertEquals("3.5 GB", formatGb(threeAndAHalfGb, wholeFrom = 10.0))
        assertEquals("0.0 GB", formatGb(0L, wholeFrom = 10.0))
    }

    @Test
    fun gb_justBelowThresholdIsPromotedToWhole() {
        // 9.96 GB rounds to 10.0, so it shows as "10 GB", not "10.0 GB".
        val nearTenGb = (9.96 * 1024 * 1024 * 1024).toLong()
        assertEquals("10 GB", formatGb(nearTenGb, wholeFrom = 10.0))
        // 9.9 GB stays on one decimal.
        val nineNinePoint = (9.94 * 1024 * 1024 * 1024).toLong()
        assertEquals("9.9 GB", formatGb(nineNinePoint, wholeFrom = 10.0))
    }

    @Test
    fun gb_atOrAboveThresholdShowsWholeNumber() {
        val twelveGb = 12L * 1024 * 1024 * 1024
        assertEquals("12 GB", formatGb(twelveGb, wholeFrom = 10.0))
        // Exactly on the threshold counts as "from": whole number.
        val tenGb = 10L * 1024 * 1024 * 1024
        assertEquals("10 GB", formatGb(tenGb, wholeFrom = 10.0))
    }

    @Test
    fun gb_thresholdIsRespectedForOtherValues() {
        val fourGb = 4L * 1024 * 1024 * 1024
        val threeAndAHalfGb = 3L * 1024 * 1024 * 1024 + 512L * 1024 * 1024
        assertEquals("4 GB", formatGb(fourGb, wholeFrom = 4.0))
        assertEquals("3.5 GB", formatGb(threeAndAHalfGb, wholeFrom = 4.0))
    }

    // ---- formatDuration ----

    @Test
    fun duration_zeroAndNegativeShowZeroMinutes() {
        assertEquals("0 min", formatDuration(0L))
        assertEquals("0 min", formatDuration(-5_000L))
    }

    @Test
    fun duration_secondsAreDroppedBelowAMinute() {
        assertEquals("0 min", formatDuration(59_999L))
        assertEquals("1 min", formatDuration(60_000L))
    }

    @Test
    fun duration_minutesOnlyBelowAnHour() {
        assertEquals("35 min", formatDuration(35L * 60_000))
        assertEquals("59 min", formatDuration(59L * 60_000 + 59_999))
    }

    @Test
    fun duration_hoursAndMinutes() {
        assertEquals("1 h 0 min", formatDuration(60L * 60_000))
        assertEquals("1 h 20 min", formatDuration(80L * 60_000))
        assertEquals("25 h 0 min", formatDuration(25L * 60 * 60_000))
    }
}
