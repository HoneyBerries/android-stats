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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import net.honeyberries.stats.core.Sample
import net.honeyberries.stats.settings.DisplayStyle

/** 12.3 for small numbers, 123 for big ones. */
fun formatValue(v: Double): String =
    if (abs(v) >= 100) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

/** Byte rate with automatic unit: "0 B/s", "512 B/s", "12.3 KB/s", "4.5 MB/s". */
fun formatRate(bytesPerSec: Double): String {
    val b = abs(bytesPerSec)
    return when {
        b < 1.0 -> "0 B/s"
        b < 1024.0 -> "${b.roundToInt()} B/s"
        b < 1024.0 * 1024 -> String.format(Locale.US, "%.1f KB/s", b / 1024.0)
        b < 1024.0 * 1024 * 1024 -> String.format(Locale.US, "%.1f MB/s", b / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.1f GB/s", b / (1024.0 * 1024 * 1024))
    }
}

/**
 * The one formatter used for every value + unit on screen.
 * "B/s" scales to KB/s / MB/s, "%" shows at most one decimal ("43%", "7.5%"),
 * and zero is always shown as "0" (never "0.0 B/s").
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

/** 0..1 fill for gauges. Percent values use 0..100; others scale against the recent maximum. */
fun ModuleUiState.fraction(): Float {
    val s = sample ?: return 0f
    val v = s.value ?: return 0f
    val max = if (s.unit == "%") 100.0 else (history.maxOrNull() ?: 0.0)
    return if (max > 0) (v / max).coerceIn(0.0, 1.0).toFloat() else 0f
}

/** Severity colour for this module's current reading. */
fun ModuleUiState.severity(): Color {
    val s = sample
    val charging = s?.details?.get("charging") == "true"
    return severityColor(id, s?.value, charging)
}

/** Small tinted circle holding a module (or detail) icon. */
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

/** Filled dot used as a status light on card headers. */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).clip(CircleShape).background(color))
}

/**
 * Rounded card used for every module card, detail section and settings row.
 * Pass [accent] to tint it: a soft diagonal gradient of that colour plus a faint border.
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
        (if (onClick != null) base.clickable(onClick = onClick) else base).padding(18.dp),
    ) { content() }
}

/** Shown when a module has no value on this device. */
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
 * Draws one module's current value in the chosen style.
 * [compact] = small version for the Overview cards; false = big version for detail pages.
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
        Column(modifier.fillMaxWidth()) { Unavailable(sample) }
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

/** Horizontal bar drawn on a Canvas. [fraction] is 0..1. */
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

/** Full-circle ring gauge with a green-amber-red sweep gradient. */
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

/** Semicircle gauge with a needle. Draw it in a box about twice as wide as it is tall. */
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
 * Line chart of [values] (oldest first) with a gradient fill under the stroke.
 * Percent charts use a fixed 0..100 scale (labels "100%" top, "0%" bottom).
 * Byte-rate charts ("B/s") use 0..max(history max, 1 KB/s) (top label auto-formatted, bottom "0").
 * Other units scale to the history maximum and show min and max labels.
 * A constant history in those other units is drawn as a flat line in the middle.
 * [showAxisLabels] = false hides the labels (used on the small Overview cards).
 */
@Composable
fun LineChart(
    values: List<Double>,
    unit: String,
    color: Color,
    modifier: Modifier = Modifier,
    showAxisLabels: Boolean = true,
) {
    val grid = MaterialTheme.colorScheme.surfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lo = values.minOrNull() ?: 0.0
    val hi = values.maxOrNull() ?: 0.0
    val fixedScale = unit == "%" || unit == "B/s"
    val top = when (unit) {
        "%" -> 100.0
        "B/s" -> maxOf(hi, 1024.0)
        else -> maxOf(hi, 1e-9)
    }
    val flat = !fixedScale && hi - lo < 1e-9
    Box(modifier) {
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
