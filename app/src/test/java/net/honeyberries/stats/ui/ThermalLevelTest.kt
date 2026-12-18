package net.honeyberries.stats.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Boundary tests for [thermalLevel] in ui/Colors.kt: 0 under 35 °C, 1 under 40, 2 up to 45 inclusive, 3 above. */
class ThermalLevelTest {

    @Test
    fun thermalLevel_coolBandBelow35() {
        assertEquals(0, thermalLevel(-10.0))
        assertEquals(0, thermalLevel(0.0))
        assertEquals(0, thermalLevel(34.9))
        assertEquals(0, thermalLevel(34.999))
    }

    @Test
    fun thermalLevel_exactly35StartsAmber() {
        assertEquals(1, thermalLevel(35.0))
        assertEquals(1, thermalLevel(35.1))
        assertEquals(1, thermalLevel(39.9))
    }

    @Test
    fun thermalLevel_exactly40StartsOrange() {
        assertEquals(2, thermalLevel(40.0))
        assertEquals(2, thermalLevel(42.0))
    }

    @Test
    fun thermalLevel_exactly45IsStillOrange() {
        // 45 is inclusive in the orange band; only values above it are red.
        assertEquals(2, thermalLevel(45.0))
        assertEquals(2, thermalLevel(44.999))
    }

    @Test
    fun thermalLevel_nanIsNeutralNotRed() {
        // NaN fails every comparison, so without a guard it fell through to red (3).
        assertEquals(0, thermalLevel(Double.NaN))
    }

    @Test
    fun thermalLevel_justAbove45IsRed() {
        assertEquals(3, thermalLevel(45.001))
        assertEquals(3, thermalLevel(60.0))
        assertEquals(3, thermalLevel(150.0))
    }
}
