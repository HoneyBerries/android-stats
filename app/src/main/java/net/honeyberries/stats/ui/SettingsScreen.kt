package net.honeyberries.stats.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Widgets
import net.honeyberries.stats.service.StatsService
import net.honeyberries.stats.widget.BatteryWidgetReceiver
import net.honeyberries.stats.widget.CpuWidgetReceiver
import net.honeyberries.stats.widget.NetworkWidgetReceiver
import net.honeyberries.stats.widget.RamWidgetReceiver
import net.honeyberries.stats.widget.StatsWidgetReceiver
import net.honeyberries.stats.widget.StorageWidgetReceiver
import kotlinx.coroutines.launch
import net.honeyberries.stats.settings.AppSettings
import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.settings.INTERVAL_CHOICES
import net.honeyberries.stats.settings.Palette
import net.honeyberries.stats.ui.theme.paletteColors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import net.honeyberries.stats.settings.SettingsRepository
import net.honeyberries.stats.settings.ThemeMode
import net.honeyberries.stats.settings.moduleTitle

/** Small coloured heading above each group of settings. */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

/** Settings page. The app bar (title and back arrow) is drawn by MainActivity. */
@Composable
fun SettingsScreen(settings: AppSettings, repo: SettingsRepository, onOpenProbe: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Turning the notification on starts the foreground service; off stops it.
    fun setNotification(on: Boolean) {
        scope.launch { repo.setNotificationEnabled(on) }
        if (on) StatsService.start(context) else StatsService.stop(context)
    }
    // Android 13+ needs the user's OK before any notification can show.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        setNotification(granted)
    }

    // Swap a module with its neighbour in the saved order (direction -1 = up, +1 = down).
    fun move(index: Int, direction: Int) {
        val target = index + direction
        if (target !in settings.order.indices) return
        val newOrder = settings.order.toMutableList()
        val tmp = newOrder[index]
        newOrder[index] = newOrder[target]
        newOrder[target] = tmp
        scope.launch { repo.setOrder(newOrder) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // --- Modules: toggle, reorder, style ---
        SectionLabel("Modules")
        settings.order.forEachIndexed { index, id ->
            StatCard(accent = if (id in settings.enabledIds) accentColor(id) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ModuleIconBubble(moduleIcon(id), accentColor(id))
                    Spacer(Modifier.width(12.dp))
                    Text(moduleTitle(id), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { move(index, -1) }, enabled = index > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(onClick = { move(index, 1) }, enabled = index < settings.order.lastIndex) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                    }
                    Switch(
                        checked = id in settings.enabledIds,
                        onCheckedChange = { on -> scope.launch { repo.setModuleEnabled(id, on) } },
                    )
                }
                Spacer(Modifier.height(8.dp))
                // Style chips (scrolls sideways because there are six).
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DisplayStyle.values().forEach { style ->
                        FilterChip(
                            selected = settings.styleFor(id) == style,
                            onClick = { scope.launch { repo.setStyle(id, style) } },
                            label = { Text(style.label) },
                        )
                    }
                }
            }
        }

        // --- Live notification ---
        SectionLabel("Live notification")
        StatCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show stats in the notification shade", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "A live one-line summary of your enabled modules",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    // Only "on" if the setting is on AND Android still lets us post notifications.
                    checked = settings.notificationEnabled && (
                        Build.VERSION.SDK_INT < 33 ||
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ),
                    onCheckedChange = { on ->
                        if (on && Build.VERSION.SDK_INT >= 33) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            setNotification(on)
                        }
                    },
                )
            }
        }

        // --- Home-screen widgets (one row per widget type) ---
        val widgetManager = remember { AppWidgetManager.getInstance(context) }
        if (widgetManager.isRequestPinAppWidgetSupported) {
            Text("Home-screen widgets", style = MaterialTheme.typography.titleMedium)
            Text(
                "Widgets update live while the notification is on",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Label, short description and receiver for each widget we ship.
            val widgetChoices = listOf(
                Triple("Summary", "All your enabled stats in one widget", StatsWidgetReceiver::class.java),
                Triple("CPU", "Clock position with history graph", CpuWidgetReceiver::class.java),
                Triple("Memory", "Memory use with history graph", RamWidgetReceiver::class.java),
                Triple("Storage", "Storage used as a ring gauge", StorageWidgetReceiver::class.java),
                Triple("Battery", "Level, charging state and health", BatteryWidgetReceiver::class.java),
                Triple("Network", "Download and upload speed", NetworkWidgetReceiver::class.java),
            )
            widgetChoices.forEach { (label, description, receiver) ->
                StatCard(accent = MaterialTheme.colorScheme.primary, onClick = {
                    // Asks Android to pin this widget; the user confirms placement.
                    widgetManager.requestPinAppWidget(ComponentName(context, receiver), null, null)
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ModuleIconBubble(Icons.Filled.Widgets, MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Add $label widget", style = MaterialTheme.typography.titleMedium)
                            Text(
                                description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                }
            }
        }

        // --- Update interval ---
        SectionLabel("Update interval")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            INTERVAL_CHOICES.forEach { ms ->
                FilterChip(
                    selected = settings.intervalMs == ms,
                    onClick = { scope.launch { repo.setIntervalMs(ms) } },
                    label = { Text("${ms / 1000} s") },
                )
            }
        }

        // --- Colour palette ---
        SectionLabel("Palette")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Palette.entries.forEach { palette ->
                FilterChip(
                    selected = settings.palette == palette,
                    onClick = { scope.launch { repo.setPalette(palette) } },
                    label = { Text(palette.label) },
                    leadingIcon = {
                        // Little colour dot previewing the palette (Wallpaper has no fixed colour).
                        val dot = if (palette == Palette.WALLPAPER) MaterialTheme.colorScheme.outline
                        else paletteColors(palette).primaryLight
                        Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
                    },
                )
            }
        }

        // --- Theme ---
        SectionLabel("Theme")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.values().forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { scope.launch { repo.setThemeMode(mode) } },
                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }

        // --- Device support (opens the probe page) ---
        SectionLabel("Device")
        StatCard(accent = MaterialTheme.colorScheme.tertiary, onClick = onOpenProbe) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModuleIconBubble(Icons.Filled.Info, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Device support", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Check which sensors this phone allows",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}
