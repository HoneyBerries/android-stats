package net.honeyberries.stats.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How a module's widget is drawn (named after the MacStats widget types). */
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
val ALL_MODULE_IDS = listOf("cpu", "ram", "storage", "battery", "network")

/** Allowed refresh intervals (milliseconds). */
val INTERVAL_CHOICES = listOf(1000L, 2000L, 5000L)

/** Human-readable name for a module id. */
fun moduleTitle(id: String): String = when (id) {
    "cpu" -> "CPU"
    "ram" -> "Memory"
    "storage" -> "Storage"
    "battery" -> "Battery"
    "network" -> "Network"
    else -> id
}

/** The style a module uses until the user picks one. */
fun defaultStyle(id: String): DisplayStyle = when (id) {
    "cpu", "network" -> DisplayStyle.LINE
    else -> DisplayStyle.BAR
}

/** Everything the user can configure. */
data class AppSettings(
    val enabledIds: Set<String> = ALL_MODULE_IDS.toSet(),
    val order: List<String> = ALL_MODULE_IDS,
    val intervalMs: Long = 2000L,
    val styles: Map<String, DisplayStyle> = ALL_MODULE_IDS.associateWith { defaultStyle(it) },
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Show a live stats notification (foreground service). */
    val notificationEnabled: Boolean = false,
    val palette: Palette = Palette.INDIGO,
) {
    fun styleFor(id: String): DisplayStyle = styles[id] ?: defaultStyle(id)

    /** Enabled module ids in the saved order. */
    val enabledInOrder: List<String> get() = order.filter { it in enabledIds }
}

// One DataStore file for the whole app, reachable as `context.statsDataStore`.
val Context.statsDataStore: DataStore<Preferences> by preferencesDataStore(name = "stats_settings")

class SettingsRepository(private val context: Context) {

    private val enabledKey = stringPreferencesKey("enabled_modules") // "cpu,ram"
    private val orderKey = stringPreferencesKey("module_order")      // "cpu,ram,storage"
    private val intervalKey = longPreferencesKey("interval_ms")
    private val themeKey = stringPreferencesKey("theme_mode")
    private val paletteKey = stringPreferencesKey("palette")
    private val notifKey = booleanPreferencesKey("notification_enabled")
    private fun styleKey(id: String) = stringPreferencesKey("style_$id")

    private fun String.toIdList(): List<String> = split(",").filter { it.isNotBlank() }

    val settings: Flow<AppSettings> = context.statsDataStore.data.map { prefs ->
        // Missing value = default (all enabled). An empty string means "none enabled".
        val enabled = prefs[enabledKey]?.toIdList()?.toSet() ?: ALL_MODULE_IDS.toSet()

        // Saved order, plus any known ids missing from it.
        val order = ((prefs[orderKey]?.toIdList() ?: emptyList()) + ALL_MODULE_IDS).distinct()

        val interval = prefs[intervalKey]?.takeIf { it in INTERVAL_CHOICES } ?: 2000L

        val styles = ALL_MODULE_IDS.associateWith { id ->
            val saved = prefs[styleKey(id)]
            DisplayStyle.entries.firstOrNull { it.name == saved } ?: defaultStyle(id)
        }

        val theme = ThemeMode.entries.firstOrNull { it.name == prefs[themeKey] } ?: ThemeMode.SYSTEM

        val palette = Palette.entries.firstOrNull { it.name == prefs[paletteKey] } ?: Palette.INDIGO

        AppSettings(enabled, order, interval, styles, theme, prefs[notifKey] ?: false, palette)
    }

    suspend fun setModuleEnabled(id: String, enabled: Boolean) {
        context.statsDataStore.edit { prefs ->
            val current = prefs[enabledKey]?.toIdList()?.toSet() ?: ALL_MODULE_IDS.toSet()
            val updated = if (enabled) current + id else current - id
            prefs[enabledKey] = updated.joinToString(",")
        }
    }

    suspend fun setOrder(order: List<String>) {
        context.statsDataStore.edit { it[orderKey] = order.joinToString(",") }
    }

    suspend fun setIntervalMs(ms: Long) {
        context.statsDataStore.edit { it[intervalKey] = ms }
    }

    suspend fun setStyle(id: String, style: DisplayStyle) {
        context.statsDataStore.edit { it[styleKey(id)] = style.name }
    }

    suspend fun setNotificationEnabled(enabled: Boolean) {
        context.statsDataStore.edit { it[notifKey] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.statsDataStore.edit { it[themeKey] = mode.name }
    }

    suspend fun setPalette(palette: Palette) {
        context.statsDataStore.edit { it[paletteKey] = palette.name }
    }
}
