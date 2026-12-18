package net.honeyberries.stats.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.Button
import androidx.compose.ui.platform.LocalContext
import net.honeyberries.stats.modules.hasUsageAccess
import net.honeyberries.stats.settings.DisplayStyle
import net.honeyberries.stats.settings.moduleTitle

/**
 * Overview tab: shows one summary card for each enabled module.
 * Tapping a card opens that module's detail page.
 *
 * @param states The current state of every enabled module, in display order.
 * @param onOpen Called with the module id when its card is tapped.
 */
@Composable
fun OverviewScreen(states: List<ModuleUiState>, onOpen: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (states.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    "No modules enabled - open Settings",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        states.forEach { state ->
            ModuleCard(state) { onOpen(state.id) }
        }
    }
}

/**
 * Compact card on the Overview. Shows the module's icon, name, a status dot and its current value.
 *
 * @param state The module's current state to display.
 * @param onClick Called when the card is tapped.
 */
@Composable
private fun ModuleCard(state: ModuleUiState, onClick: () -> Unit) {
    // Merge the card's children into one TalkBack node, so it reads e.g. "CPU, 43%".
    val sample = state.sample
    // A missing value with no "status" means the module is still measuring (see StyledValue).
    val valueText = sample?.value?.let { formatWithUnit(it, sample.unit) }
        ?: if (sample != null && "status" !in sample.details) "measuring" else "not available"
    val description = "${moduleTitle(state.id)}, $valueText"
    StatCard(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        accent = accentColor(state.id),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModuleIconBubble(moduleIcon(state.id), accentColor(state.id), size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                ModuleTitle(state.id, MaterialTheme.typography.titleMedium)
            }
            StatusDot(state.severity())
        }
        Spacer(Modifier.height(12.dp))
        StyledValue(state, state.style, compact = true)
    }
}

/**
 * Module name, plus the "Clock speed" subtitle for CPU (it shows clock position, not usage).
 * Shared by the Overview cards and the detail page header. The caller provides the Column.
 *
 * @param id The module id, used to look up the title and to decide on the CPU subtitle.
 * @param style The text style for the module name.
 */
@Composable
private fun ModuleTitle(id: String, style: TextStyle) {
    Text(moduleTitle(id), style = style)
    if (id == "cpu") {
        Text(
            "Clock speed",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Full detail page for one module. Shows the large value in the chosen style,
 * a history chart, summary statistics and every detail row.
 *
 * @param state The module's state, or `null` while it is still loading (shows a loading message).
 */
@Composable
fun ModuleDetailScreen(state: ModuleUiState?) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state == null) {
            Text("Loading...", style = MaterialTheme.typography.titleMedium)
            return@Column
        }
        val accent = accentColor(state.id)
        val sample = state.sample

        StatCard(accent = accent) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModuleIconBubble(moduleIcon(state.id), accent, size = 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    ModuleTitle(state.id, MaterialTheme.typography.titleLarge)
                }
                StatusDot(state.severity())
            }
            Spacer(Modifier.height(16.dp))
            StyledValue(state, state.style, compact = false)
        }

        // LINE style already includes the chart; otherwise add a history chart underneath.
        if (state.style != DisplayStyle.LINE && state.history.size >= 2 && sample != null) {
            StatCard {
                Text("History", style = MaterialTheme.typography.titleMedium, color = accent)
                Spacer(Modifier.height(8.dp))
                LineChart(
                    state.history, sample.unit, state.severity(),
                    Modifier.fillMaxWidth().height(140.dp),
                )
            }
        }

        // Network: Wi-Fi / mobile totals need the user to grant "Usage access" once.
        if (state.id == "network") UsageAccessCard(accent, sample?.timestampMs)

        // Average / min / max over the recent history window (60 samples).
        if (state.history.size >= 2 && sample != null) {
            StatCard {
                Text("Statistics", style = MaterialTheme.typography.titleMedium, color = accent)
                Text(
                    "Last ${state.history.size} samples",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val label = if (state.id == "network") "Download " else ""
                StatsRows(label, state.history, sample.unit, accent)
                // Network also keeps its upload history.
                state.extraHistory["upload"]?.takeIf { it.size >= 2 }?.let {
                    Spacer(Modifier.height(8.dp))
                    StatsRows("Upload ", it, sample.unit, accent)
                }
            }
        }

        // "status" is only the unavailable message (shown by Unavailable); machine flags live in extras, not here.
        val details = sample?.details.orEmpty().filterKeys { it != "status" }
        if (details.isNotEmpty()) {
            StatCard {
                Text("Details", style = MaterialTheme.typography.titleMedium, color = accent)
                Spacer(Modifier.height(8.dp))
                details.forEach { (key, value) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        iconForDetail(key)?.let { icon ->
                            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(key.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Share a plain-text snapshot of this module through the system chooser.
        val context = LocalContext.current
        OutlinedButton(
            onClick = {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, snapshotText(state))
                context.startActivity(Intent.createChooser(send, null))
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share")
        }
    }
}

/**
 * Shows the average, minimum and maximum of one series as three rows,
 * for example "Download average".
 *
 * @param prefix Text placed before the row name, such as "Download " or "Upload ". Use an empty string for none.
 * @param values The recent history values to summarise.
 * @param unit The unit of the values, such as "%" or "B/s" (byte rates are scaled automatically).
 * @param accent The colour used for the values.
 */
@Composable
private fun StatsRows(prefix: String, values: List<Double>, unit: String, accent: androidx.compose.ui.graphics.Color) {
    listOf(
        "average" to values.average(),
        "minimum" to values.min(),
        "maximum" to values.max(),
    ).forEach { (name, v) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (prefix + name).replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatWithUnit(v, unit),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
        }
    }
}

/**
 * Card that asks the user to grant Usage access, which is needed for the
 * Wi-Fi and mobile data totals. The card is hidden once access is granted.
 *
 * @param accent The colour used for the card heading.
 * @param sampleTime The timestamp of the latest sample. It is not used directly; it changes with each
 * sample so the permission check runs again.
 */
@Composable
private fun UsageAccessCard(accent: androidx.compose.ui.graphics.Color, @Suppress("UNUSED_PARAMETER") sampleTime: Long?) {
    val context = LocalContext.current
    if (hasUsageAccess(context)) return
    StatCard {
        Text("Wi-Fi and mobile data", style = MaterialTheme.typography.titleMedium, color = accent)
        Spacer(Modifier.height(4.dp))
        Text(
            "Allow Usage access to see today's Wi-Fi and mobile totals.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { openUsageAccessSettings(context) }) { Text("Grant access") }
    }
}

/**
 * Opens the Usage access screen. Some OEM builds have no activity that handles the
 * package-specific intent, so fall back to the generic screen, and then to a toast with the path.
 *
 * @param context The context used to start the activity.
 */
private fun openUsageAccessSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return
    } catch (e: ActivityNotFoundException) {
        // Retry below without the package data.
    }
    try {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Open Settings › Apps › Special access › Usage access", Toast.LENGTH_LONG).show()
    }
}
