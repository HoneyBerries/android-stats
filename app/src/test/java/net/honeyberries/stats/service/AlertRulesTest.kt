package net.honeyberries.stats.service

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tests for the pure battery alert rules in [evaluateAlerts]. */
class AlertRulesTest {

    @Test
    fun chargeLimitFiresOnceWhileChargingAtOrAboveLimit() {
        // First reading at the limit fires.
        val (first, firedAfterFirst) = evaluateAlerts(85.0, true, 80, 0, emptySet())
        assertEquals(listOf(ALERT_CHARGE_LIMIT), first)

        // Later readings while still charging do not repeat it.
        val (second, firedAfterSecond) = evaluateAlerts(86.0, true, 80, 0, firedAfterFirst)
        assertEquals(emptyList<String>(), second)
        val (third, _) = evaluateAlerts(90.0, true, 80, 0, firedAfterSecond)
        assertEquals(emptyList<String>(), third)
    }

    @Test
    fun chargeLimitDoesNotFireBelowLimit() {
        val (posted, fired) = evaluateAlerts(79.0, true, 80, 0, emptySet())
        assertEquals(emptyList<String>(), posted)
        assertEquals(emptySet<String>(), fired)
    }

    @Test
    fun chargeLimitDoesNotFireWhenNotCharging() {
        val (posted, fired) = evaluateAlerts(90.0, false, 80, 0, emptySet())
        assertEquals(emptyList<String>(), posted)
        assertEquals(emptySet<String>(), fired)
    }

    @Test
    fun chargeLimitReArmsAfterUnplug() {
        val (_, fired) = evaluateAlerts(85.0, true, 80, 0, emptySet())
        // Unplugging clears the fired state...
        val (unplugged, firedUnplugged) = evaluateAlerts(84.0, false, 80, 0, fired)
        assertEquals(emptyList<String>(), unplugged)
        assertEquals(emptySet<String>(), firedUnplugged)
        // ...so plugging back in above the limit fires again.
        val (again, _) = evaluateAlerts(85.0, true, 80, 0, firedUnplugged)
        assertEquals(listOf(ALERT_CHARGE_LIMIT), again)
    }

    @Test
    fun lowBatteryFiresOnceAtOrBelowThreshold() {
        val (first, fired) = evaluateAlerts(15.0, false, 0, 15, emptySet())
        assertEquals(listOf(ALERT_LOW_BATTERY), first)
        val (second, firedAgain) = evaluateAlerts(14.0, false, 0, 15, fired)
        assertEquals(emptyList<String>(), second)
        val (third, _) = evaluateAlerts(12.0, false, 0, 15, firedAgain)
        assertEquals(emptyList<String>(), third)
    }

    @Test
    fun lowBatteryHysteresisKeepsAlertArmedUntilLevelRisesAboveMargin() {
        val (_, fired) = evaluateAlerts(10.0, false, 0, 10, emptySet())
        // Level bounces just above the threshold, but not above threshold + 5: stays fired.
        val (bounce, firedBounce) = evaluateAlerts(12.0, false, 0, 10, fired)
        assertEquals(emptyList<String>(), bounce)
        assertEquals(setOf(ALERT_LOW_BATTERY), firedBounce)
        // Dropping back down does not repeat the alert.
        val (down, _) = evaluateAlerts(10.0, false, 0, 10, firedBounce)
        assertEquals(emptyList<String>(), down)
    }

    @Test
    fun lowBatteryReArmsAboveThresholdPlusMargin() {
        val (_, fired) = evaluateAlerts(10.0, false, 0, 10, emptySet())
        // 15 is exactly threshold + 5, which is not above it, so still fired.
        val (edge, firedEdge) = evaluateAlerts(15.0, false, 0, 10, fired)
        assertEquals(emptyList<String>(), edge)
        assertEquals(setOf(ALERT_LOW_BATTERY), firedEdge)
        // Above threshold + 5 re-arms, so the next drop fires again.
        val (rearm, firedRearm) = evaluateAlerts(16.0, false, 0, 10, firedEdge)
        assertEquals(emptyList<String>(), rearm)
        assertEquals(emptySet<String>(), firedRearm)
        val (refire, _) = evaluateAlerts(9.0, false, 0, 10, firedRearm)
        assertEquals(listOf(ALERT_LOW_BATTERY), refire)
    }

    @Test
    fun lowBatteryReArmsWhenCharging() {
        val (_, fired) = evaluateAlerts(10.0, false, 0, 10, emptySet())
        val (charging, firedCharging) = evaluateAlerts(10.0, true, 0, 10, fired)
        assertEquals(emptyList<String>(), charging)
        assertEquals(emptySet<String>(), firedCharging)
    }

    @Test
    fun limitZeroTurnsAlertOff() {
        // Charge limit 0 never fires, even far above any usual limit.
        val (charge, _) = evaluateAlerts(100.0, true, 0, 0, emptySet())
        assertEquals(emptyList<String>(), charge)
        // Low limit 0 never fires, even at 0 percent.
        val (low, _) = evaluateAlerts(0.0, false, 0, 0, emptySet())
        assertEquals(emptyList<String>(), low)
    }

    @Test
    fun turningAlertOffClearsItsFiredState() {
        val (_, fired) = evaluateAlerts(85.0, true, 80, 0, emptySet())
        val (_, firedOff) = evaluateAlerts(85.0, true, 0, 0, fired)
        assertEquals(emptySet<String>(), firedOff)
    }

    @Test
    fun nullPercentChangesNothing() {
        val fired = setOf(ALERT_CHARGE_LIMIT)
        val (posted, kept) = evaluateAlerts(null, true, 80, 15, fired)
        assertEquals(emptyList<String>(), posted)
        assertEquals(fired, kept)
    }

    @Test
    fun nullPercentDoesNotRearmLowBattery() {
        val fired = setOf(ALERT_LOW_BATTERY)
        val (posted, kept) = evaluateAlerts(null, false, 0, 10, fired)
        assertEquals(emptyList<String>(), posted)
        assertEquals(fired, kept)
    }

    @Test
    fun bothAlertsCanFireTogetherWithoutInterfering() {
        // Charging at 85 with a low limit of 90 (impossible in practice, but both rules are independent):
        // charge limit fires, low battery does not (charging).
        val (posted, fired) = evaluateAlerts(85.0, true, 80, 90, emptySet())
        assertEquals(listOf(ALERT_CHARGE_LIMIT), posted)
        assertEquals(setOf(ALERT_CHARGE_LIMIT), fired)
    }
}
