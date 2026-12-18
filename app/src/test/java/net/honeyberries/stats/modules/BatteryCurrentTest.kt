package net.honeyberries.stats.modules

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryCurrentTest {
    @Test fun microampsUnchanged() {
        assertEquals(450_000, normalizeCurrentUa(450_000))
        assertEquals(-1_200_000, normalizeCurrentUa(-1_200_000))
    }

    @Test fun milliampsScaledUp() {
        assertEquals(450_000, normalizeCurrentUa(450))
        assertEquals(-800_000, normalizeCurrentUa(-800))
    }

    @Test fun zeroAndUnsupportedUnchanged() {
        assertEquals(0, normalizeCurrentUa(0))
        assertEquals(Int.MIN_VALUE, normalizeCurrentUa(Int.MIN_VALUE))
    }
}
