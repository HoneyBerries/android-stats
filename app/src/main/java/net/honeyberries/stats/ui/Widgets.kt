package net.honeyberries.stats.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.settings.DisplayStyle

/**
 * Formats a plain number without a unit.
 * Values of 100 or more show no decimals ("123"); smaller values show one ("12.3").
 *
 * @param v the number to format.
 * @return the number as text.
 */
fun formatValue(v: Double): String =
    if (abs(v) >= 100) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

/**
 * Formats a data rate. Delegates to the shared [net.honeyberries.stats.core.formatRate].
 *
 * @param bytesPerSec the rate in bytes per second.
 * @return the rate as text with its unit.
 */
fun formatRate(bytesPerSec: Double): String = net.honeyberries.stats.core.formatRate(bytesPerSec)

/**
 * Formats a value together with its unit. This is the one formatter used for
 * every value on screen.
 * "B/s" scales to KB/s or MB/s, "%" shows at most one decimal ("43%", "7.5%"),
 * and zero never gets a stray decimal ("0 B/s", not "0.0 B/s").
 *
 * @param v the value to format.
 * @param unit the unit label, such as "%", "B/s" or "°C". An empty string means no unit.
 * @return the value and unit as text.
 */
fun formatWithUnit(v: Double, unit: String): String = when (unit) {
    "B/s" -> formatRate(v)
    "%" -> {
        val rounded = v.roundToInt()
        if (abs(v - rounded) < 0.05) "$rounded%" else String.format(Locale.US, "%.1f%%", v)
    }
    else -> {
        val number = if (v == 0.0) "0" else formatValue(v)
        if (unit.isEmpty()) number else "$number $unit"
    }
}

/**
 * Works out how full a gauge should be for the current reading.
 * Percent values are measured against 100, temperatures (°C) against the fixed
 * [THERMAL_SCALE_MAX_C] scale, and other values against the highest value in the recent history.
 *
 * @return a fill level from 0 (empty) to 1 (full).
 */
fun ModuleUiState.fraction(): Float {
    val s = sample ?: return 0f
    val v = s.value ?: return 0f
    if (s.unit == "°C") return (v / THERMAL_SCALE_MAX_C).coerceIn(0.0, 1.0).toFloat()
    val max = if (s.unit == "%") 100.0 else (history.maxOrNull() ?: 0.0)
    return if (max > 0) (v / max).coerceIn(0.0, 1.0).toFloat() else 0f
}

/**
 * Picks the colour that shows how good or bad the current reading is.
 * Battery takes its charging state into account.
 *
 * @return the severity colour for this module's latest value.
 */
fun ModuleUiState.severity(): Color {
    val s = sample
    val charging = s?.extras?.get("charging") == 1.0
    return severityColor(id, s?.value, charging)
}

/**
 * Draws a rounded, softly tinted square holding an icon. Used for module and detail icons.
 *
 * @param icon the icon to show inside the bubble.
 * @param tint the colour of the icon, also used to tint the background.
 * @param size the width and height of the bubble.
 */
@Composable
fun ModuleIconBubble(icon: ImageVector, tint: Color, size: Dp = 36.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.34f))
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.32f), tint.copy(alpha = 0.12f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * Draws a small filled dot, used as a status light on card headers.
 * The dot is decorative: it is hidden from TalkBack, because the card's own
 * content description already carries the value.
 *
 * @param color the colour of the dot.
 * @param modifier optional modifier applied to the dot.
 */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).clip(CircleShape).background(color).clearAndSetSemantics {})
}

/**
 * Draws the rounded card used for module cards, detail sections and settings rows.
 * Pass [accent] to tint it with a soft diagonal gradient and a faint border.
 *
 * @param modifier optional modifier applied to the card.
 * @param accent optional colour that tints the card. Null gives a plain card.
 * @param onClick optional action run when the card is tapped. Null makes it non-clickable.
 * @param content the content drawn inside the card, with padding already applied.
 */
@Composable
fun StatCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val background = if (accent != null) {
        Brush.linearGradient(listOf(accent.copy(alpha = 0.20f).compositeOver(surface), surface))
    } else {
        Brush.linearGradient(listOf(surface, surface))
    }
    val border = accent?.copy(alpha = 0.25f) ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val base = modifier.fillMaxWidth().clip(shape).background(background).border(1.dp, border, shape)
    Column(
        (if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base).padding(18.dp),
    ) { content() }
}

/**
 * Draws a "Not available on this device" message with an info icon.
 * Shows the reason from the sample's status detail when there is one.
 *
 * @param sample the sample whose status detail explains why the value is missing.
 */
@Composable
fun Unavailable(sample: Sample) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Filled.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column {
            Text("Not available on this device", style = MaterialTheme.typography.titleSmall)
            sample.details["status"]?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Draws a module's current value in the style the user picked (text, bar, line chart,
 * ring, tachometer or speed arrow). Shows a waiting message or an unavailable notice
 * when there is no value.
 *
 * @param state the module's current state, including its latest sample and history.
 * @param style the display style to draw the value with.
 * @param compact true for the small version on Overview cards, false for the large
 * version on detail pages.
 * @param modifier optional modifier applied to the value.
 */
@Composable
fun StyledValue(state: ModuleUiState, style: DisplayStyle, compact: Boolean, modifier: Modifier = Modifier) {
    val sample = state.sample
    if (sample == null) {
        Text("Waiting for data...", style = MaterialTheme.typography.bodyMedium, modifier = modifier)
        return
    }
    val value = sample.value
    if (value == null) {
        // No value and no status means the module is still measuring (for example,
        // network needs two readings). Only a status means it is really unavailable.
        if ("status" !in sample.details) {
            Text("Measuring…", style = MaterialTheme.typography.bodyMedium, modifier = modifier)
        } else {
            Column(modifier.fillMaxWidth()) { Unavailable(sample) }
        }
        return
    }
    val color = state.severity()
    val accent = accentColor(state.id)
    val valueText = formatWithUnit(value, sample.unit)
    val bigStyle = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium
    val fraction = state.fraction()
    val gaugeSize = if (compact) 72.dp else 180.dp

    when (style) {
        DisplayStyle.TEXT -> Text(valueText, style = bigStyle, color = color, modifier = modifier)

        DisplayStyle.BAR -> Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(valueText, style = bigStyle, color = color)
            BarGauge(fraction, color, Modifier.fillMaxWidth().height(if (compact) 10.dp else 16.dp))
        }

        DisplayStyle.LINE -> Column(modifier = modifier.fillMaxWidth()) {
            Text(valueText, style = bigStyle, color = color)
            LineChart(
                state.history, sample.unit, color,
                Modifier.fillMaxWidth().height(if (compact) 56.dp else 160.dp),
                showAxisLabels = !compact,
                decorative = compact,
            )
        }

        DisplayStyle.PIE -> Box(modifier = modifier.size(gaugeSize), contentAlignment = Alignment.Center) {
            RingGauge(fraction, state.id, Modifier.size(gaugeSize))
            Text(
                valueText,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
                color = color,
            )
        }

        DisplayStyle.TACHOMETER -> Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Tachometer(fraction, state.id, Modifier.size(width = gaugeSize, height = gaugeSize / 2 + 8.dp))
            Text(
                valueText,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.headlineMedium,
                color = color,
            )
        }

        DisplayStyle.SPEED -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.ArrowDownward, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            Text(valueText, style = bigStyle, color = color)
        }
    }
}

/**
 * Draws a horizontal progress bar with rounded ends.
 *
 * @param fraction how full the bar is, from 0 to 1.
 * @param color the colour of the filled part.
 * @param modifier optional modifier applied to the bar. Set its height here.
 */
@Composable
fun BarGauge(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, size = size, cornerRadius = radius)
        if (fraction > 0f) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(color.copy(alpha = 0.6f), color)),
                size = Size(size.width * fraction, size.height), cornerRadius = radius,
            )
        }
    }
}

/**
 * Draws a full circle that fills clockwise from the top, with a colour gradient
 * (green to red for most modules; see [gaugeGradient]).
 *
 * @param fraction how much of the circle is filled, from 0 to 1.
 * @param moduleId the module id, which picks the gradient colours.
 * @param modifier optional modifier applied to the ring. Set its size here.
 */
@Composable
fun RingGauge(fraction: Float, moduleId: String, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val colors = gaugeGradient(moduleId)
    Canvas(modifier) {
        val stroke = size.minDimension * 0.12f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        drawArc(
            color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = topLeft, size = arcSize, style = Stroke(stroke),
        )
        if (fraction > 0f) {
            drawArc(
                brush = Brush.sweepGradient(colors, Offset(size.width / 2, size.height / 2)),
                startAngle = -90f, sweepAngle = 360f * fraction, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Draws a speedometer-style half circle with a needle pointing at the value.
 * Give it a box about twice as wide as it is tall.
 *
 * @param fraction how far the needle and arc have moved, from 0 to 1.
 * @param moduleId the module id, which picks the gradient colours.
 * @param modifier optional modifier applied to the gauge. Set its size here.
 */
@Composable
fun Tachometer(fraction: Float, moduleId: String, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val needle = MaterialTheme.colorScheme.onSurface
    val colors = gaugeGradient(moduleId)
    Canvas(modifier) {
        val stroke = size.width * 0.10f
        val arcSize = Size(size.width - stroke, size.width - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        val center = Offset(size.width / 2, size.width / 2)
        // Start at the left (180 degrees) and sweep clockwise over the top.
        drawArc(
            color = track, startAngle = 180f, sweepAngle = 180f, useCenter = false,
            topLeft = topLeft, size = arcSize, style = Stroke(stroke),
        )
        if (fraction > 0f) {
            drawArc(
                brush = Brush.sweepGradient(colors, center),
                startAngle = 180f, sweepAngle = 180f * fraction, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        // Needle from the centre of the circle.
        val angle = Math.PI * (1.0 + fraction)
        val length = size.width / 2 - stroke * 1.2f
        val end = Offset(center.x + length * cos(angle).toFloat(), center.y + length * sin(angle).toFloat())
        drawLine(needle, center, end, strokeWidth = stroke * 0.25f, cap = StrokeCap.Round)
        drawCircle(needle, radius = stroke * 0.4f, center = center)
    }
}

/**
 * Draws a line chart of recent values with a gradient fill under the line.
 * Percent charts use a fixed 0 to 100 scale. Byte-rate charts scale to at least 1 KB/s.
 * Other units scale to the highest value, and a constant history is drawn flat in the middle.
 *
 * @param values the recent values, oldest first.
 * @param unit the unit of the values, such as "%" or "B/s". It picks the scale and labels.
 * @param color the colour of the line.
 * @param modifier optional modifier applied to the chart. Set its height here.
 * @param showAxisLabels true to show the top and bottom labels, false to hide them
 * (used on the small Overview cards).
 * @param decorative true to hide the chart from TalkBack (its parent already describes it).
 */
@Composable
fun LineChart(
    values: List<Double>,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier,
    showAxisLabels: Boolean = true,
    decorative: Boolean = false,
) {
    val grid = MaterialTheme.colorScheme.surfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lo = values.minOrNull() ?: 0.0
    val hi = values.maxOrNull() ?: 0.0
    // Temperatures use a fixed 0..60 °C scale so the line does not stretch to every small change.
    val fixedScale = unit == "%" || unit == "B/s" || unit == "°C"
    val top = when (unit) {
        "%" -> 100.0
        "°C" -> THERMAL_SCALE_MAX_C
        "B/s" -> maxOf(hi, 1024.0)
        else -> maxOf(hi, 1e-9)
    }
    val flat = !fixedScale && hi - lo < 1e-9
    val description = if (values.isEmpty()) {
        "History chart, no data yet"
    } else {
        "History chart, min ${formatWithUnit(lo, unit)}, max ${formatWithUnit(hi, unit)}"
    }
    Box(
        modifier.semantics {
            contentDescription = description
            // The compact Overview card already announces its value, so hide the chart there.
            if (decorative) hideFromAccessibility()
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Baseline so the chart area is visible even before data arrives.
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
            if (values.size < 2) return@Canvas

            fun y(v: Double): Float =
                if (flat) size.height / 2f
                else size.height - (v / top).coerceIn(0.0, 1.0).toFloat() * size.height

            val stepX = size.width / (values.size - 1)
            val path = Path()
            values.forEachIndexed { i, v ->
                if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * stepX, y(v))
            }
            val fillPath = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(
                fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.35f), Color.Transparent),
                    startY = 0f,
                    endY = size.height,
                ),
                style = Fill,
            )
            drawPath(path, color, style = Stroke(width = 6f, cap = StrokeCap.Round))
        }
        if (showAxisLabels && values.size >= 2) {
            val (topLabel, bottomLabel) = when (unit) {
                "%" -> "100%" to "0%"
                "°C" -> formatWithUnit(THERMAL_SCALE_MAX_C, unit) to formatWithUnit(0.0, unit)
                "B/s" -> formatWithUnit(top, unit) to "0"
                else -> formatWithUnit(hi, unit) to formatWithUnit(lo, unit)
            }
            Text(
                topLabel,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                modifier = Modifier.align(Alignment.TopStart),
            )
            Text(
                bottomLabel,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}
