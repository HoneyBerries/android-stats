package net.honeyberries.stats.modules

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for the pure thermal helpers in [ThermalModule.kt]. No Android runtime is needed. */
class ThermalHelpersTest {

    // ---- thermalStatusName ----

    @Test
    fun thermalStatusName_mapsEveryKnownStatus() {
        assertEquals("None", thermalStatusName(PowerManager.THERMAL_STATUS_NONE))
        assertEquals("Light", thermalStatusName(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals("Moderate", thermalStatusName(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals("Severe", thermalStatusName(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals("Critical", thermalStatusName(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals("Emergency", thermalStatusName(PowerManager.THERMAL_STATUS_EMERGENCY))
        assertEquals("Shutdown", thermalStatusName(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }

    @Test
    fun thermalStatusName_unknownValuesAreUnknown() {
        // Values above SHUTDOWN can come from newer Android releases.
        assertEquals("Unknown", thermalStatusName(PowerManager.THERMAL_STATUS_SHUTDOWN + 1))
        assertEquals("Unknown", thermalStatusName(-1))
        assertEquals("Unknown", thermalStatusName(Int.MAX_VALUE))
    }

    // ---- millidegreesToCelsius ----

    @Test
    fun millidegreesToCelsius_convertsTypicalValues() {
        assertEquals(38.5, millidegreesToCelsius(38500L)!!, 1e-9)
        assertEquals(0.0, millidegreesToCelsius(0L)!!, 1e-9)
        assertEquals(-5.25, millidegreesToCelsius(-5250L)!!, 1e-9)
    }

    @Test
    fun millidegreesToCelsius_wholeDegreeKernelsAreNotDividedAgain() {
        // Some kernels write whole degrees: values under 1000 in absolute value are already °C.
        assertEquals(38.0, millidegreesToCelsius(38000L)!!, 1e-9)
        assertEquals(38.0, millidegreesToCelsius(38L)!!, 1e-9)
        assertEquals(-5.0, millidegreesToCelsius(-5L)!!, 1e-9)
        assertEquals(0.0, millidegreesToCelsius(0L)!!, 1e-9)
    }

    @Test
    fun millidegreesToCelsius_wholeDegreeRangeStillChecked() {
        // Whole-degree values are still limited to -20..150 °C.
        assertNull(millidegreesToCelsius(999L))
        assertEquals(150.0, millidegreesToCelsius(150L)!!, 1e-9)
        assertEquals(-20.0, millidegreesToCelsius(-20L)!!, 1e-9)
        assertNull(millidegreesToCelsius(-999L))
    }

    @Test
    fun millidegreesToCelsius_acceptsBothLimitsInclusive() {
        assertEquals(MIN_PLAUSIBLE_CELSIUS, millidegreesToCelsius(-20_000L)!!, 1e-9)
        assertEquals(MAX_PLAUSIBLE_CELSIUS, millidegreesToCelsius(150_000L)!!, 1e-9)
    }

    @Test
    fun millidegreesToCelsius_rejectsJustOutsideLimits() {
        assertNull(millidegreesToCelsius(-20_001L))
        assertNull(millidegreesToCelsius(150_001L))
    }

    @Test
    fun millidegreesToCelsius_rejectsAbsurdSensorValues() {
        // Absolute zero in millidegrees, a sensor that reports nonsense, and a huge number.
        assertNull(millidegreesToCelsius(-273_000L))
        assertNull(millidegreesToCelsius(Long.MAX_VALUE))
        assertNull(millidegreesToCelsius(Long.MIN_VALUE))
    }

    @Test
    fun millidegreesToCelsius_unreadableFileChainGivesNull() {
        // ThermalModule parses the file with toLongOrNull() and only converts when that succeeds.
        // Mirror that chain here so a garbage file is shown as "no reading".
        fun parse(text: String): Double? = text.trim().toLongOrNull()?.let { millidegreesToCelsius(it) }
        assertNull(parse("not a number"))
        assertNull(parse(""))
        assertEquals(41.0, parse(" 41000\n")!!, 1e-9)
    }

    // ---- validHeadroom ----

    @Test
    fun validHeadroom_nanBecomesNull() {
        assertNull(validHeadroom(Float.NaN))
    }

    @Test
    fun validHeadroom_passesNumbersThrough() {
        assertEquals(0.0f, validHeadroom(0.0f)!!, 0f)
        assertEquals(0.75f, validHeadroom(0.75f)!!, 0f)
        assertEquals(1.0f, validHeadroom(1.0f)!!, 0f)
        // The API does not clamp, so values above 1 are kept as they are.
        assertEquals(1.5f, validHeadroom(1.5f)!!, 0f)
    }

    @Test
    fun validHeadroom_infinityIsNotNan() {
        assertEquals(Float.POSITIVE_INFINITY, validHeadroom(Float.POSITIVE_INFINITY)!!, 0f)
        assertEquals(Float.NEGATIVE_INFINITY, validHeadroom(Float.NEGATIVE_INFINITY)!!, 0f)
    }
}
