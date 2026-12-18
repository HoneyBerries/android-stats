package net.honeyberries.stats.modules

import android.content.Context
import net.honeyberries.stats.core.StatModule

/**
 * Lists every stat module the app knows about, in default display order.
 *
 * @param context Any Android context. The application context is taken from it.
 * @return The modules: CPU, memory, storage, battery, network and thermal.
 */
fun allModules(context: Context): List<StatModule> {
    val appContext = context.applicationContext
    return listOf(
        CpuModule(),
        RamModule(appContext),
        StorageModule(),
        BatteryModule(appContext),
        NetworkModule(appContext),
        ThermalModule(appContext),
    )
}
