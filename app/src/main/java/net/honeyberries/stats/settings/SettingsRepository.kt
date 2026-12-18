package net.honeyberries.stats.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** How a module's value is drawn on its card and detail page (named after the MacStats widget types). */
enum class DisplayStyle(val label: String) {
    TEXT("Text"),
    BAR("Bar"),
    LINE("Line chart"),
    PIE("Ring"),
    TACHOMETER("Tachometer"),
    SPEED("Speed"),
}

/** Light / dark / follow the phone. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Colour palette choices. WALLPAPER uses Android 12+ dynamic colour from the home screen wallpaper. */
enum class Palette(val label: String) {
    INDIGO("Indigo"),
    OCEAN("Ocean"),
    FOREST("Forest"),
    SUNSET("Sunset"),
    ROSE("Rose"),
    GRAPHITE("Graphite"),
    WALLPAPER("Wallpaper"),
}

/** Every module id the app knows about, in the default order. */
val ALL_MODULE_IDS = listOf("cpu", "ram", "storage", "battery", "network", "thermal")

/** Allowed refresh intervals (milliseconds). */
val INTERVAL_CHOICES = listOf(1000L, 2000L, 5000L)

/** Battery charge-limit alert thresholds in percent. 0 means off. */
internal val CHARGE_LIMIT_OPTIONS = listOf(0, 80, 85, 90, 95, 100)

/** Low-battery alert thresholds in percent. 0 means off. */
internal val LOW_BATTERY_OPTIONS = listOf(0, 10, 15, 20)

/**
 * Parses a comma-separated id list such as "cpu, ram" (as stored in DataStore).
 * Blank entries and surrounding spaces are dropped.
 *
 * @param raw the stored string, or null if nothing was saved.
 * @return the ids in order, an empty list for an empty string, or null when [raw] is null
 *         (meaning "use the default").
 */
internal fun parseIdList(raw: String?): List<String>? =
    raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }

/**
 * Human-readable name for a module id, such as "cpu" becoming "CPU".
 *
 * @param id the module id.
 * @return the name to show on screen, or the id itself if it is unknown.
 */
fun moduleTitle(id: String): String = when (id) {
    "cpu" -> "CPU"
    "ram" -> "Memory"
    "storage" -> "Storage"
    "battery" -> "Battery"
    "network" -> "Network"
    "thermal" -> "Thermal"
    else -> id
}

/**
 * The style a module uses until the user picks one: line charts for CPU, network and thermal,
 * bars for everything else.
 *
 * @param id the module id.
 * @return the default display style for that module.
 */
fun defaultStyle(id: String): DisplayStyle = when (id) {
    "cpu", "network", "thermal" -> DisplayStyle.LINE
    else -> DisplayStyle.BAR
}

/**
 * The display styles a module may use. "Speed" draws a download arrow, which only makes sense
 * for network throughput, so every other module leaves it out.
 *
 * @param id the module id.
 * @return the styles the settings screen offers for that module, in enum order.
 */
internal fun allowedStyles(id: String): List<DisplayStyle> =
    if (id == "network") DisplayStyle.entries.toList()
    else DisplayStyle.entries.filter { it != DisplayStyle.SPEED }

/**
 * Everything the user can configure.
 *
 * @property enabledIds the ids of the modules that are switched on.
 * @property order the order modules appear in, whether enabled or not.
 * @property intervalMs how often the stats refresh, in milliseconds.
 * @property styles the chosen display style for each module.
 * @property themeMode light, dark or follow the phone.
 * @property notificationEnabled whether the live stats notification (a foreground service) is shown.
 * @property palette the colour palette used throughout the app.
 * @property chargeLimitAlert battery percent above which to alert while charging (0 = off, else one of [CHARGE_LIMIT_OPTIONS]).
 * @property lowBatteryAlert battery percent below which to alert while discharging (0 = off, else one of [LOW_BATTERY_OPTIONS]).
 * @property summaryHidden ids of modules that are left off the Summary home-screen widget (empty = show all).
 */
data class AppSettings(
    val enabledIds: Set<String> = ALL_MODULE_IDS.toSet(),
    val order: List<String> = ALL_MODULE_IDS,
    val intervalMs: Long = 2000L,
    val styles: Map<String, DisplayStyle> = ALL_MODULE_IDS.associateWith { defaultStyle(it) },
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val notificationEnabled: Boolean = false,
    val palette: Palette = Palette.INDIGO,
    val chargeLimitAlert: Int = 0,
    val lowBatteryAlert: Int = 0,
    val summaryHidden: Set<String> = emptySet(),
) {
    /**
     * The style chosen for a module, or its default if none was chosen or the chosen style
     * is not allowed for that module (see [allowedStyles]).
     *
     * @param id the module id.
     * @return the display style to use for that module.
     */
    fun styleFor(id: String): DisplayStyle =
        styles[id]?.takeIf { it in allowedStyles(id) } ?: defaultStyle(id)

    /** Enabled module ids in the saved order. */
    val enabledInOrder: List<String> get() = order.filter { it in enabledIds }
}

/** The single DataStore file that holds all app settings, reached as `context.statsDataStore`. */
val Context.statsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stats_settings",
    // A corrupt file is replaced with empty preferences, so both reads and edit() keep working.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Reads and writes the user's settings, which are stored in DataStore.
 *
 * @param context used to reach the settings file.
 */
class SettingsRepository(private val context: Context) {

    private val enabledKey = stringPreferencesKey("enabled_modules") // "cpu,ram"
    private val orderKey = stringPreferencesKey("module_order")      // "cpu,ram,storage"
    private val intervalKey = longPreferencesKey("interval_ms")
    private val themeKey = stringPreferencesKey("theme_mode")
    private val paletteKey = stringPreferencesKey("palette")
    private val notifKey = booleanPreferencesKey("notification_enabled")
    private val chargeLimitKey = intPreferencesKey("charge_limit_alert")
    private val lowBatteryKey = intPreferencesKey("low_battery_alert")
    private val summaryHiddenKey = stringPreferencesKey("summary_hidden") // "storage,thermal"

    /**
     * The storage key for one module's saved display style.
     *
     * @param id the module id.
     * @return the preferences key for that module's style.
     */
    private fun styleKey(id: String) = stringPreferencesKey("style_$id")

    /**
     * A stream of the current settings. It emits again whenever any setting changes.
     * Missing values fall back to the defaults. A corrupt or unreadable prefs file is
     * treated as empty instead of crashing every collector.
     */
    // Corruption is handled by the ReplaceFileCorruptionHandler on the DataStore itself. This catch
    // covers only plain IOExceptions (e.g. a transient read failure); anything else is rethrown.
    val settings: Flow<AppSettings> = context.statsDataStore.data.catch {
        if (it is IOException) emit(emptyPreferences()) else throw it
    }.map { prefs ->
        // Missing value = default (all enabled). An empty string means "none enabled".
        // Unknown ids (from older app versions) are dropped.
        val enabled = (parseIdList(prefs[enabledKey]) ?: ALL_MODULE_IDS)
            .filter { it in ALL_MODULE_IDS }.toSet()

        // Saved order, plus any known ids missing from it. Unknown ids are dropped.
        val order = ((parseIdList(prefs[orderKey]) ?: emptyList()) + ALL_MODULE_IDS)
            .distinct().filter { it in ALL_MODULE_IDS }

        val interval = prefs[intervalKey]?.takeIf { it in INTERVAL_CHOICES } ?: 2000L

        val styles = ALL_MODULE_IDS.associateWith { id ->
            val saved = prefs[styleKey(id)]
            // A saved style that this module does not allow (e.g. Speed on CPU) falls back to the default.
            DisplayStyle.entries.firstOrNull { it.name == saved }
                ?.takeIf { it in allowedStyles(id) } ?: defaultStyle(id)
        }

        val theme = ThemeMode.entries.firstOrNull { it.name == prefs[themeKey] } ?: ThemeMode.SYSTEM

        val palette = Palette.entries.firstOrNull { it.name == prefs[paletteKey] } ?: Palette.INDIGO

        // Alert thresholds: anything not in the allowed lists (including a missing value) means off (0).
        val chargeLimit = prefs[chargeLimitKey]?.takeIf { it in CHARGE_LIMIT_OPTIONS } ?: 0
        val lowBattery = prefs[lowBatteryKey]?.takeIf { it in LOW_BATTERY_OPTIONS } ?: 0

        // Modules hidden from the Summary widget. Missing = none hidden; unknown ids are dropped.
        val summaryHidden = (parseIdList(prefs[summaryHiddenKey]) ?: emptyList())
            .filter { it in ALL_MODULE_IDS }.toSet()

        AppSettings(
            enabledIds = enabled,
            order = order,
            intervalMs = interval,
            styles = styles,
            themeMode = theme,
            notificationEnabled = prefs[notifKey] ?: false,
            palette = palette,
            chargeLimitAlert = chargeLimit,
            lowBatteryAlert = lowBattery,
            summaryHidden = summaryHidden,
        )
    }

    /**
     * Switches a module on or off.
     *
     * @param id the module id.
     * @param enabled true to show the module, false to hide it.
     */
    suspend fun setModuleEnabled(id: String, enabled: Boolean) {
        context.statsDataStore.edit { prefs ->
            val current = parseIdList(prefs[enabledKey])?.toSet() ?: ALL_MODULE_IDS.toSet()
            val updated = if (enabled) current + id else current - id
            prefs[enabledKey] = updated.joinToString(",")
        }
    }

    /**
     * Shows or hides one module on the Summary home-screen widget. Only the Summary widget is
     * affected; the per-module widgets and the app's module list are not changed.
     *
     * @param id the module id.
     * @param visible true to show the module on the Summary widget, false to hide it.
     */
    suspend fun setSummaryVisible(id: String, visible: Boolean) {
        context.statsDataStore.edit { prefs ->
            // Read the current hidden set (empty if nothing is saved), then add or remove this id.
            val current = parseIdList(prefs[summaryHiddenKey])?.toSet() ?: emptySet()
            val updated = if (visible) current - id else current + id
            prefs[summaryHiddenKey] = updated.joinToString(",")
        }
    }

    /**
     * Saves the order modules appear in.
     *
     * @param order the module ids, in the order they should be shown.
     */
    suspend fun setOrder(order: List<String>) {
        context.statsDataStore.edit { it[orderKey] = order.joinToString(",") }
    }

    /**
     * Saves how often the stats refresh.
     *
     * @param ms the refresh interval in milliseconds (one of [INTERVAL_CHOICES]).
     */
    suspend fun setIntervalMs(ms: Long) {
        context.statsDataStore.edit { it[intervalKey] = ms }
    }

    /**
     * Saves the display style for one module.
     *
     * @param id the module id.
     * @param style the display style to use.
     */
    suspend fun setStyle(id: String, style: DisplayStyle) {
        context.statsDataStore.edit { it[styleKey(id)] = style.name }
    }

    /**
     * Saves whether the live stats notification is on. This only stores the choice; the caller
     * starts or stops [net.honeyberries.stats.service.StatsService].
     *
     * @param enabled true to show the notification, false to hide it.
     */
    suspend fun setNotificationEnabled(enabled: Boolean) {
        context.statsDataStore.edit { it[notifKey] = enabled }
    }

    /**
     * Saves the light, dark or follow-the-phone choice.
     *
     * @param mode the theme mode to use.
     */
    suspend fun setThemeMode(mode: ThemeMode) {
        context.statsDataStore.edit { it[themeKey] = mode.name }
    }

    /**
     * Saves the colour palette.
     *
     * @param palette the palette to use.
     */
    suspend fun setPalette(palette: Palette) {
        context.statsDataStore.edit { it[paletteKey] = palette.name }
    }

    /**
     * Saves the charge-limit alert threshold.
     *
     * @param percent 0 to turn the alert off, otherwise one of [CHARGE_LIMIT_OPTIONS].
     */
    suspend fun setChargeLimitAlert(percent: Int) {
        context.statsDataStore.edit { it[chargeLimitKey] = percent }
    }

    /**
     * Saves the low-battery alert threshold.
     *
     * @param percent 0 to turn the alert off, otherwise one of [LOW_BATTERY_OPTIONS].
     */
    suspend fun setLowBatteryAlert(percent: Int) {
        context.statsDataStore.edit { it[lowBatteryKey] = percent }
    }
}
