package net.honeyberries.stats.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the pure settings helpers: id-list parsing, allowed styles, style fallback and alert options. */
class SettingsParseTest {

    // ---- parseIdList ----

    @Test
    fun parseIdList_nullMeansUseDefault() {
        assertNull(parseIdList(null))
    }

    @Test
    fun parseIdList_emptyStringMeansNoneSelected() {
        // An empty string is not "use the default": it is a saved empty list.
        assertEquals(emptyList<String>(), parseIdList(""))
    }

    @Test
    fun parseIdList_dropsBlankEntries() {
        assertEquals(listOf("cpu", "ram"), parseIdList("cpu,,ram"))
        assertEquals(emptyList<String>(), parseIdList(",,,"))
        assertEquals(emptyList<String>(), parseIdList("   "))
    }

    @Test
    fun parseIdList_trimsSurroundingSpaces() {
        assertEquals(listOf("cpu"), parseIdList(" cpu "))
        assertEquals(listOf("cpu", "ram", "storage"), parseIdList("cpu , ram,storage "))
    }

    @Test
    fun parseIdList_keepsOrderAndDuplicates() {
        // Duplicates are not removed here; the repository's order logic calls distinct() itself.
        assertEquals(listOf("ram", "cpu", "ram"), parseIdList("ram,cpu,ram"))
    }

    // ---- allowedStyles ----

    @Test
    fun allowedStyles_networkMayUseEveryStyleIncludingSpeed() {
        assertEquals(DisplayStyle.entries.toList(), allowedStyles("network"))
        assertTrue(allowedStyles("network").contains(DisplayStyle.SPEED))
    }

    @Test
    fun allowedStyles_otherModulesLeaveOutSpeed() {
        val expected = listOf(
            DisplayStyle.TEXT,
            DisplayStyle.BAR,
            DisplayStyle.LINE,
            DisplayStyle.PIE,
            DisplayStyle.TACHOMETER,
        )
        assertEquals(expected, allowedStyles("cpu"))
        assertEquals(expected, allowedStyles("ram"))
        assertEquals(expected, allowedStyles("thermal"))
        assertFalse(allowedStyles("battery").contains(DisplayStyle.SPEED))
    }

    @Test
    fun allowedStyles_unknownIdGetsTheNonNetworkList() {
        assertFalse(allowedStyles("gpu").contains(DisplayStyle.SPEED))
    }

    // ---- AppSettings.styleFor ----

    @Test
    fun styleFor_disallowedSavedStyleFallsBackToDefault() {
        // SPEED is not allowed on CPU, so the CPU default (LINE) is used instead.
        val settings = AppSettings(styles = mapOf("cpu" to DisplayStyle.SPEED))
        assertEquals(DisplayStyle.LINE, settings.styleFor("cpu"))
    }

    @Test
    fun styleFor_disallowedSavedStyleOnBarModuleFallsBackToBar() {
        val settings = AppSettings(styles = mapOf("ram" to DisplayStyle.SPEED))
        assertEquals(DisplayStyle.BAR, settings.styleFor("ram"))
    }

    @Test
    fun styleFor_allowedSavedStyleIsUsed() {
        val settings = AppSettings(
            styles = mapOf(
                "ram" to DisplayStyle.TACHOMETER,
                "network" to DisplayStyle.SPEED,
            ),
        )
        assertEquals(DisplayStyle.TACHOMETER, settings.styleFor("ram"))
        assertEquals(DisplayStyle.SPEED, settings.styleFor("network"))
    }

    @Test
    fun styleFor_missingEntryUsesPerModuleDefault() {
        val settings = AppSettings(styles = emptyMap())
        assertEquals(DisplayStyle.LINE, settings.styleFor("cpu"))
        assertEquals(DisplayStyle.LINE, settings.styleFor("network"))
        assertEquals(DisplayStyle.LINE, settings.styleFor("thermal"))
        assertEquals(DisplayStyle.BAR, settings.styleFor("ram"))
        assertEquals(DisplayStyle.BAR, settings.styleFor("battery"))
    }

    @Test
    fun styleFor_unknownModuleIdUsesBar() {
        assertEquals(DisplayStyle.BAR, AppSettings().styleFor("gpu"))
    }

    // ---- alert option lists ----

    @Test
    fun chargeLimitOptions_areZeroOffThenAscendingPercents() {
        assertEquals(listOf(0, 80, 85, 90, 95, 100), CHARGE_LIMIT_OPTIONS)
        assertEquals(CHARGE_LIMIT_OPTIONS.sorted(), CHARGE_LIMIT_OPTIONS)
        assertEquals(0, CHARGE_LIMIT_OPTIONS.first())
    }

    @Test
    fun lowBatteryOptions_areZeroOffThenAscendingPercents() {
        assertEquals(listOf(0, 10, 15, 20), LOW_BATTERY_OPTIONS)
        assertEquals(LOW_BATTERY_OPTIONS.sorted(), LOW_BATTERY_OPTIONS)
        assertEquals(0, LOW_BATTERY_OPTIONS.first())
    }

    @Test
    fun alertOptions_allWithinZeroToHundredPercent() {
        (CHARGE_LIMIT_OPTIONS + LOW_BATTERY_OPTIONS).forEach { percent ->
            assertTrue(percent in 0..100)
        }
    }

    @Test
    fun alertDefaults_areOff() {
        val settings = AppSettings()
        assertEquals(0, settings.chargeLimitAlert)
        assertEquals(0, settings.lowBatteryAlert)
    }
}
