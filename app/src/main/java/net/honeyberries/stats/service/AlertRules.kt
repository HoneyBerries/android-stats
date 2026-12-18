package net.honeyberries.stats.service

/** Alert id for "the battery reached the charge limit while charging". */
internal const val ALERT_CHARGE_LIMIT = "charge_limit"

/** Alert id for "the battery fell to the low-battery level while discharging". */
internal const val ALERT_LOW_BATTERY = "low_battery"

/**
 * How far above the low-battery level the charge must climb before that alert re-arms.
 * Stops the alert repeating when the level hovers right around the threshold.
 */
internal const val LOW_BATTERY_REARM_MARGIN = 5.0

/**
 * Decides which battery alerts to post for the latest reading, and which alerts have fired.
 * Each alert fires once per crossing instead of on every sample, using hysteresis:
 *
 * - "charge_limit" fires once when charging and [percent] >= [chargeLimit]. It re-arms when unplugged.
 * - "low_battery" fires once when discharging and [percent] <= [lowLimit]. It re-arms when charging,
 *   or when the level rises above [lowLimit] + [LOW_BATTERY_REARM_MARGIN].
 *
 * A limit of 0 (or less) turns that alert off, and it is cleared from the fired set.
 * A null [percent] means the reading is unavailable, so nothing changes.
 *
 * @param percent battery level in percent, or null when unavailable.
 * @param charging true while the phone is charging or full on the charger.
 * @param chargeLimit charge-limit threshold in percent, 0 = off.
 * @param lowLimit low-battery threshold in percent, 0 = off.
 * @param alreadyFired ids of the alerts that have fired and have not re-armed yet.
 * @return the alert ids to post now, and the fired set to keep for the next reading.
 */
internal fun evaluateAlerts(
    percent: Double?,
    charging: Boolean,
    chargeLimit: Int,
    lowLimit: Int,
    alreadyFired: Set<String>,
): Pair<List<String>, Set<String>> {
    if (percent == null) return emptyList<String>() to alreadyFired

    val fired = alreadyFired.toMutableSet()
    val toPost = mutableListOf<String>()

    // Charge limit: fire once while charging at or above the limit; re-arm on unplug or when off.
    if (chargeLimit <= 0 || !charging) {
        fired.remove(ALERT_CHARGE_LIMIT)
    } else if (percent >= chargeLimit && ALERT_CHARGE_LIMIT !in fired) {
        fired.add(ALERT_CHARGE_LIMIT)
        toPost += ALERT_CHARGE_LIMIT
    }

    // Low battery: fire once while discharging at or below the threshold; re-arm when charging
    // or once the level is clearly above the threshold (hysteresis).
    if (lowLimit <= 0 || charging || percent > lowLimit + LOW_BATTERY_REARM_MARGIN) {
        fired.remove(ALERT_LOW_BATTERY)
    } else if (percent <= lowLimit && ALERT_LOW_BATTERY !in fired) {
        fired.add(ALERT_LOW_BATTERY)
        toPost += ALERT_LOW_BATTERY
    }

    return toPost to fired.toSet()
}
