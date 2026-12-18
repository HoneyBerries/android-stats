package net.honeyberries.stats.modules

import android.content.Context
import net.honeyberries.stats.core.StatModule

/** The list of all stat modules shown in the app, in display order. */
fun allModules(context: Context): List<StatModule> {
    val appContext = context.applicationContext
    return listOf(
        CpuModule(),
        RamModule(appContext),
        StorageModule(),
        BatteryModule(appContext),
        NetworkModule(appContext),
    )
}
