package net.honeyberries.stats.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for the pure helpers in [CpuModule.kt]: list parsing, clock position and formatting. */
class CpuMathTest {

    // ---- parseCpuList ----

    @Test
    fun parse_contiguousRange() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), parseCpuList("0-7"))
    }

    @Test
    fun parse_mixedRangesAndSingles() {
        assertEquals(listOf(0, 1, 2, 3, 6, 7), parseCpuList("0-3,6-7"))
        assertEquals(listOf(0, 2, 5), parseCpuList("0,2,5"))
    }

    @Test
    fun parse_ignoresWhitespaceIncludingTrailingNewline() {
        assertEquals(listOf(0, 1, 2, 3), parseCpuList(" 0-3\n"))
    }

    @Test
    fun parse_emptyStringGivesEmptyList() {
        assertEquals(emptyList<Int>(), parseCpuList(""))
    }

    @Test
    fun parse_garbageGivesEmptyList() {
        assertEquals(emptyList<Int>(), parseCpuList("garbage"))
    }

    @Test
    fun parse_anyMalformedTokenInvalidatesWholeInput() {
        // A valid prefix does not rescue the list: the whole input is rejected.
        assertEquals(emptyList<Int>(), parseCpuList("0-3,x"))
    }

    @Test
    fun parse_reversedRangeGivesEmptyList() {
        assertEquals(emptyList<Int>(), parseCpuList("3-1"))
    }

    @Test
    fun parse_tooManyDashesGivesEmptyList() {
        assertEquals(emptyList<Int>(), parseCpuList("1-2-3"))
    }

    @Test
    fun parse_overlapsAreDeduplicatedAndSorted() {
        assertEquals(listOf(0, 1, 2), parseCpuList("0-2,1"))
        assertEquals(listOf(0, 2, 5), parseCpuList("5,0,2"))
    }

    @Test
    fun parse_emptyTokensBetweenCommasAreSkipped() {
        assertEquals(listOf(0, 2), parseCpuList("0,,2"))
    }

    // ---- clockPosition ----

    @Test
    fun position_midRange() {
        assertEquals(0.5, clockPosition(1500.0, 500.0, 2500.0)!!, 1e-9)
    }

    @Test
    fun position_currentBelowMinClampsToZero() {
        assertEquals(0.0, clockPosition(400.0, 500.0, 2500.0)!!, 1e-9)
    }

    @Test
    fun position_currentAboveMaxClampsToOne() {
        assertEquals(1.0, clockPosition(3000.0, 500.0, 2500.0)!!, 1e-9)
    }

    @Test
    fun position_minEqualsMaxUsesCurrentOverMax() {
        assertEquals(1.0, clockPosition(2000.0, 2000.0, 2000.0)!!, 1e-9)
        assertEquals(0.5, clockPosition(1000.0, 2000.0, 2000.0)!!, 1e-9)
    }

    @Test
    fun position_nullCurrentIsNull() {
        assertNull(clockPosition(null, 500.0, 2500.0))
    }

    @Test
    fun position_nullMaxIsNull() {
        assertNull(clockPosition(1500.0, 500.0, null))
    }

    @Test
    fun position_nullMinTreatedAsZero() {
        assertEquals(0.5, clockPosition(1000.0, null, 2000.0)!!, 1e-9)
    }

    @Test
    fun position_nonPositiveMaxIsNull() {
        assertNull(clockPosition(1000.0, 0.0, 0.0))
    }

    // ---- coreRange ----

    @Test
    fun range_singleCore() {
        assertEquals("core 5", coreRange(listOf(5)))
    }

    @Test
    fun range_contiguousRun() {
        assertEquals("cores 0-3", coreRange(listOf(0, 1, 2, 3)))
    }

    @Test
    fun range_unsortedContiguousIsStillARange() {
        assertEquals("cores 0-3", coreRange(listOf(3, 1, 0, 2)))
    }

    @Test
    fun range_gappedListsEveryCore() {
        assertEquals("cores 0, 2, 5", coreRange(listOf(0, 2, 5)))
        assertEquals("cores 0, 1, 2, 3, 6, 7", coreRange(listOf(0, 1, 2, 3, 6, 7)))
    }

    // ---- formatMhz ----

    @Test
    fun mhz_belowThousandShowsWholeMhz() {
        assertEquals("780 MHz", formatMhz(780.0))
        assertEquals("999 MHz", formatMhz(999.4))
        assertEquals("0 MHz", formatMhz(0.0))
    }

    @Test
    fun mhz_nearThousandIsPromotedToGhz() {
        // 999.6 rounds to 1000 MHz, so it is shown as 1.00 GHz rather than "1000 MHz".
        assertEquals("1.00 GHz", formatMhz(999.6))
        // 999.4 rounds to 999 and stays in MHz.
        assertEquals("999 MHz", formatMhz(999.4))
    }

    @Test
    fun mhz_thousandAndAboveShowsGhzWithTwoDecimals() {
        assertEquals("1.00 GHz", formatMhz(1000.0))
        assertEquals("2.40 GHz", formatMhz(2400.0))
    }
}
