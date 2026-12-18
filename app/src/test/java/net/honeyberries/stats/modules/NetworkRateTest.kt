package net.honeyberries.stats.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for [bytesPerSecond] in [NetworkModule.kt]: counter deltas turned into rates. */
class NetworkRateTest {

    @Test
    fun rate_normalDelta() {
        // 2000 bytes over 2 seconds.
        assertEquals(1000.0, bytesPerSecond(prev = 1000L, cur = 3000L, seconds = 2.0)!!, 1e-9)
    }

    @Test
    fun rate_unchangedCounterIsZero() {
        assertEquals(0.0, bytesPerSecond(prev = 500L, cur = 500L, seconds = 1.0)!!, 1e-9)
    }

    @Test
    fun rate_counterResetGivesZero() {
        assertEquals(0.0, bytesPerSecond(prev = 5000L, cur = 100L, seconds = 1.0)!!, 1e-9)
    }

    @Test
    fun rate_zeroSecondsIsNull() {
        assertNull(bytesPerSecond(prev = 0L, cur = 100L, seconds = 0.0))
    }

    @Test
    fun rate_negativeSecondsIsNull() {
        assertNull(bytesPerSecond(prev = 0L, cur = 100L, seconds = -1.0))
    }

    @Test
    fun rate_negativePrevIsNull() {
        // -1 is the "unsupported" marker from TrafficStats.
        assertNull(bytesPerSecond(prev = -1L, cur = 100L, seconds = 1.0))
    }

    @Test
    fun rate_negativeCurIsNull() {
        assertNull(bytesPerSecond(prev = 100L, cur = -1L, seconds = 1.0))
    }

    @Test
    fun rate_overflowingResultIsNull() {
        // A tiny but positive interval makes the quotient infinite, which is rejected.
        assertNull(bytesPerSecond(prev = 0L, cur = 1000L, seconds = 1e-320))
    }
}
