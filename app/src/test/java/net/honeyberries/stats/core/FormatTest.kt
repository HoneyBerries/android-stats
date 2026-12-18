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
    fun rate_justBelowKibibyteRoundsUpToThousandAndTwentyFour() {
        // Current behaviour: 1023.9 rounds to "1024 B/s" rather than switching to KB/s.
        assertEquals("1024 B/s", formatRate(1023.9))
    }

    @Test
    fun rate_exactlyOneKibibyteSwitchesToKb() {
        assertEquals("1.0 KB/s", formatRate(1024.0))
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

    // ---- formatGb ----

    @Test
    fun gb_belowThresholdShowsOneDecimal() {
        val threeAndAHalfGb = 3L * 1024 * 1024 * 1024 + 512L * 1024 * 1024
        assertEquals("3.5 GB", formatGb(threeAndAHalfGb, wholeFrom = 10.0))
        assertEquals("0.0 GB", formatGb(0L, wholeFrom = 10.0))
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
}
