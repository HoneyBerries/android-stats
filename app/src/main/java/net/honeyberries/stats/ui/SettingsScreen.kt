package net.honeyberries.stats.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import net.honeyberries.stats.widget.StatsWidget
import net.honeyberries.stats.widget.StatsWidgetReceiver
import androidx.glance.appwidget.updateAll
import net.honeyberries.stats.widget.StorageWidgetReceiver
import kotlinx.coroutines.launch
import net.honeyberries.stats.settings.AppSettings
import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.settings.allowedStyles
import net.honeyberries.stats.settings.INTERVAL_CHOICES
import net.honeyberries.stats.settings.CHARGE_LIMIT_OPTIONS
import net.honeyberries.stats.settings.LOW_BATTERY_OPTIONS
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

/**
 * Small coloured heading shown above each group of settings. The text is shown in capitals.
 *
 * @param text The heading text.
 */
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

/**
 * Settings page. Lets the user reorder and enable modules, pick display styles,
 * turn the live notification on, add home-screen widgets, and change the update
 * interval, colour palette and theme. The app bar is drawn by MainActivity.
 *
 * @param settings The current app settings to display.
 * @param repo The repository used to save each change.
 * @param onOpenProbe Called when the user opens the Device support page.
 */
@Composable
fun SettingsScreen(settings: AppSettings, repo: SettingsRepository, onOpenProbe: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    /**
     * Saves the notification setting and starts or stops the live notification service to match.
     *
     * @param on `true` to turn the notification on, `false` to turn it off.
     */
    fun setNotification(on: Boolean) {
        scope.launch { repo.setNotificationEnabled(on) }
        if (on) StatsService.start(context) else StatsService.stop(context)
    }
    /**
     * Whether Android currently lets this app post notifications. Always true before Android 13,
     * where the permission does not exist.
     *
     * @return true if notifications may be shown.
     */
    fun isNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    // Kept in state (not read during composition) so it can be refreshed when the user returns
    // from the system notification settings screen.
    var notifPermissionGranted by remember { mutableStateOf(isNotificationPermissionGranted()) }

    // Re-check the permission every time this screen resumes (e.g. after visiting system settings).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notifPermissionGranted = isNotificationPermissionGranted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    /**
     * Tells the user notifications are blocked and opens this app's notification settings so
     * they can turn them back on. Does nothing if no settings screen can be opened.
     */
    fun showBlockedFeedback() {
        Toast.makeText(context, "Notifications are blocked for Stats", Toast.LENGTH_LONG).show()
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // No notification settings screen on this device; the toast is the only feedback.
        }
    }

    /**
     * Asks for notification permission (required on Android 13 and newer) and then
     * applies the notification setting based on the user's answer. If the user denies it,
     * shows a message and opens the system notification settings.
     */
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifPermissionGranted = granted
        setNotification(granted)
        if (!granted) showBlockedFeedback()
    }

    /**
     * Moves a module up or down by swapping it with its neighbour in the saved order.
     * Does nothing if the module is already at the edge of the list.
     *
     * @param index The current position of the module in the order list.
     * @param direction `-1` to move the module up, `+1` to move it down.
     */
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
                // Style chips (scrolls sideways because there can be six). Only styles allowed for this module.
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    allowedStyles(id).forEach { style ->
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
                    checked = settings.notificationEnabled && notifPermissionGranted,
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
            // Each entry is (label, short description, widget receiver class) for a widget we ship.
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
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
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
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.themeMode == mode,
                    onClick = { scope.launch { repo.setThemeMode(mode) } },
                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }

        // --- Summary widget: choose which enabled modules it shows ---
        SectionLabel("Summary widget")
        Text(
            "Modules shown on the Summary home-screen widget",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Only enabled modules can appear on the Summary widget, in the saved module order.
            settings.order.filter { it in settings.enabledIds }.forEach { id ->
                FilterChip(
                    selected = id !in settings.summaryHidden,
                    onClick = {
                        scope.launch {
                            // Flip this module: it is currently hidden when its id is in summaryHidden.
                            repo.setSummaryVisible(id, id in settings.summaryHidden)
                            // Redraw the Summary widget now so the change shows straight away.
                            try {
                                StatsWidget().updateAll(context)
                            } catch (e: Exception) {
                                // No placed widget or a failed redraw: the setting is saved, so ignore it.
                            }
                        }
                    },
                    label = { Text(moduleTitle(id)) },
                )
            }
        }

        // --- Battery alerts (charge limit while charging, low battery while discharging) ---
        SectionLabel("Alerts")
        Text("Charge limit", style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CHARGE_LIMIT_OPTIONS.forEach { percent ->
                FilterChip(
                    selected = settings.chargeLimitAlert == percent,
                    onClick = { scope.launch { repo.setChargeLimitAlert(percent) } },
                    label = { Text(if (percent == 0) "Off" else "$percent%") },
                )
            }
        }
        Text("Low battery", style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LOW_BATTERY_OPTIONS.forEach { percent ->
                FilterChip(
                    selected = settings.lowBatteryAlert == percent,
                    onClick = { scope.launch { repo.setLowBatteryAlert(percent) } },
                    label = { Text(if (percent == 0) "Off" else "$percent%") },
                )
            }
        }
        Text(
            "Alerts work while the live notification is on",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}
