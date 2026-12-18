package net.honeyberries.stats.modules

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.core.StatModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/** Reports battery percent, with temperature, voltage, current etc. as details. */
class BatteryModule(private val context: Context) : StatModule {
    override val id = "battery"
    override val title = "Battery"

    override fun samples(intervalMs: Long): Flow<Sample> = flow {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        while (true) {
            emit(readBattery(bm))
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    private fun readBattery(bm: BatteryManager): Sample {
        val now = System.currentTimeMillis()
        // A "sticky" broadcast: registerReceiver with a null receiver just returns the last value.
        val intent: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) {
            return Sample(now, null, "%", mapOf("status" to "Battery info not available"))
        }

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) 100.0 * level / scale else null

        val details = linkedMapOf<String, String>()

        // Temperature is already formatted as "31.5 °C" below.
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (tempTenths != Int.MIN_VALUE) {
            details["temperature"] = String.format(Locale.US, "%.1f °C", tempTenths / 10.0)
        }
        val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (voltage > 0) details["voltage"] = String.format(Locale.US, "%.2f V", voltage / 1000.0)

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        details["State"] = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        // Machine-readable flag read by severityColor logic (Widgets.kt); hidden from the detail list in the UI.
        details["charging"] = charging.toString()

        val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        details["health"] = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }

        // CURRENT_NOW is in microamps; Integer.MIN_VALUE means "not supported".
        try {
            val current = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (current != Int.MIN_VALUE) {
                details["current"] = "${current / 1000} mA"
            } else {
                details["current"] = "Not supported"
            }
        } catch (e: Exception) {
            details["current"] = "Not supported"
        }
        try {
            val counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            if (counter != Int.MIN_VALUE && counter > 0) {
                details["charge counter"] = "${counter / 1000} mAh"
            }
        } catch (e: Exception) {
            // Ignore: not all devices support this.
        }

        return Sample(now, percent, "%", details)
    }
}
