package net.honeyberries.stats.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.background
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.honeyberries.stats.MainActivity
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.ui.ModuleUiState
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Shared helpers for every home-screen widget. The widget package keeps its own
// palette (it does not depend on ui/Colors.kt), and every widget imports from here
// instead of copying helpers.
// ---------------------------------------------------------------------------

// ---- Palette ----

val WIDGET_SURFACE_DAY = Color(0xFFF2F2F7)
val WIDGET_SURFACE_NIGHT = Color(0xFF1C1C1E)
val TEXT_PRIMARY_DAY = Color(0xFF1C1C1E)
val TEXT_PRIMARY_NIGHT = Color(0xFFFFFFFF)
val TEXT_SECONDARY_DAY = Color(0xFF6E6E73)
val TEXT_SECONDARY_NIGHT = Color(0xFFAEAEB2)
val TRACK_DAY = Color(0x33000000)
val TRACK_NIGHT = Color(0x40FFFFFF)

val GREEN = Color(0xFF34C759)
val AMBER = Color(0xFFFFB000)
val ORANGE = Color(0xFFFF7A1A)
val RED = Color(0xFFFF3B30)
val PURPLE = Color(0xFFAF52DE)
val BLUE = Color(0xFF2196F3)
val NEUTRAL = Color(0xFF8E8E93)

/** One accent colour per module, matching the in-app cards. */
fun widgetAccent(moduleId: String): Color = when (moduleId) {
    "cpu" -> BLUE
    "ram" -> Color(0xFF4CAF50)
    "storage" -> Color(0xFFFF9800)
    "battery" -> Color(0xFFCDDC39)
    "network" -> PURPLE
    else -> BLUE
}

fun solid(color: Color): ColorProvider = ColorProvider(color, color)
fun primaryText(): ColorProvider = ColorProvider(TEXT_PRIMARY_DAY, TEXT_PRIMARY_NIGHT)
fun secondaryText(): ColorProvider = ColorProvider(TEXT_SECONDARY_DAY, TEXT_SECONDARY_NIGHT)
fun trackColor(): ColorProvider = ColorProvider(TRACK_DAY, TRACK_NIGHT)

/** Severity colour for a percent value. Battery is inverted: low is bad. */
fun severity(moduleId: String, percent: Double): Color =
    if (moduleId == "battery") {
        when {
            percent <= 20.0 -> RED
            percent <= 40.0 -> ORANGE
            else -> GREEN
        }
    } else {
        when {
            percent < 50.0 -> GREEN
            percent <= 75.0 -> AMBER
            percent <= 90.0 -> ORANGE
            else -> RED
        }
    }

/** Formats a bytes-per-second rate with auto units (B/s, KB/s, MB/s). */
fun formatRate(bytesPerSecond: Double): String = when {
    bytesPerSecond >= 1024.0 * 1024.0 ->
        String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024.0 * 1024.0))
    bytesPerSecond >= 1024.0 ->
        String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024.0)
    else -> "${bytesPerSecond.roundToInt()} B/s"
}

// ---- Size tiers ----

/** Rough size class so a widget can show more as the user stretches it. */
enum class WidgetTier { SMALL, MEDIUM, LARGE }

fun tierFor(size: DpSize): WidgetTier = when {
    size.height < 130.dp || size.width < 150.dp -> WidgetTier.SMALL
    size.height < 220.dp -> WidgetTier.MEDIUM
    else -> WidgetTier.LARGE
}

// ---- Graph bitmap ----

/**
 * Draws a line graph with a soft fill under it into a transparent bitmap. Glance has no
 * Canvas, so graphs are shown as images. Transparent background so the widget surface
 * (which follows day/night) shows through.
 *
 * [maxValue] fixes the top of the scale (100 for percent); null scales to the data.
 * [second] is an optional second line (network upload) drawn on the same scale.
 */
fun renderGraph(
    values: List<Double>,
    color: Color,
    widthPx: Int,
    heightPx: Int,
    maxValue: Double? = null,
    second: List<Double>? = null,
    secondColor: Color = color,
): Bitmap {
    // Keep bitmaps small: RemoteViews has a memory budget per update.
    val w = widthPx.coerceIn(40, 480)
    val h = heightPx.coerceIn(20, 240)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val top = maxValue ?: maxOf(1.0, (values + (second ?: emptyList())).maxOrNull() ?: 1.0)
    val pad = 3f
    val plotH = h - 2 * pad

    fun drawSeries(series: List<Double>, c: Color, fill: Boolean) {
        if (series.size < 2) return
        val stepX = w.toFloat() / (series.size - 1)
        val line = Path()
        series.forEachIndexed { i, v ->
            val x = i * stepX
            val y = pad + plotH * (1f - (v / top).coerceIn(0.0, 1.0).toFloat())
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        if (fill) {
            val area = Path(line).apply {
                lineTo(w.toFloat(), h.toFloat())
                lineTo(0f, h.toFloat())
                close()
            }
            val argb = c.toArgb()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    (argb and 0x00FFFFFF) or 0x66000000, (argb and 0x00FFFFFF) or 0x08000000,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(area, paint)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            this.color = c.toArgb()
        }
        canvas.drawPath(line, stroke)
    }

    drawSeries(values, color, fill = true)
    if (second != null) drawSeries(second, secondColor, fill = false)
    return bitmap
}

/** A graph sized in dp. Draws nothing visible (an empty box) until there are two readings. */
@Composable
fun GraphImage(
    values: List<Double>,
    color: Color,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    maxValue: Double? = null,
    second: List<Double>? = null,
    secondColor: Color = color,
    modifier: GlanceModifier = GlanceModifier,
) {
    val density = LocalContext.current.resources.displayMetrics.density
    if (values.size < 2) {
        Box(modifier = modifier.width(width).height(height), contentAlignment = Alignment.Center) {
            Text("Collecting…", style = TextStyle(color = secondaryText(), fontSize = 11.sp))
        }
        return
    }
    val bitmap = renderGraph(
        values, color,
        widthPx = (width.value * density).roundToInt(),
        heightPx = (height.value * density).roundToInt(),
        maxValue = maxValue, second = second, secondColor = secondColor,
    )
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier.width(width).height(height),
    )
}

/** Draws a ring gauge ([fraction] 0..1) on a transparent square bitmap. */
fun renderRing(fraction: Double, color: Color, sizePx: Int, trackColor: Color = Color(0x33888888)): Bitmap {
    val s = sizePx.coerceIn(40, 260)
    val bitmap = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val stroke = s * 0.12f
    val rect = android.graphics.RectF(stroke / 2, stroke / 2, s - stroke / 2, s - stroke / 2)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    paint.color = trackColor.toArgb()
    canvas.drawArc(rect, 0f, 360f, false, paint)
    paint.color = color.toArgb()
    canvas.drawArc(rect, -90f, (360.0 * fraction.coerceIn(0.0, 1.0)).toFloat(), false, paint)
    return bitmap
}

/** A ring gauge with [centerText] inside it. [diameter] is in dp. */
@Composable
fun RingGauge(fraction: Double, color: Color, centerText: String, diameter: androidx.compose.ui.unit.Dp) {
    val density = LocalContext.current.resources.displayMetrics.density
    Box(modifier = GlanceModifier.width(diameter).height(diameter), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(renderRing(fraction, color, (diameter.value * density).roundToInt())),
            contentDescription = null,
            modifier = GlanceModifier.width(diameter).height(diameter),
        )
        Text(
            text = centerText,
            style = TextStyle(color = primaryText(), fontSize = (diameter.value / 4.2f).sp, fontWeight = FontWeight.Bold),
        )
    }
}

// ---- Card scaffold and small pieces ----

/** Rounded surface that opens the app when tapped. Every widget draws inside one. */
@Composable
fun WidgetCard(content: @Composable () -> Unit) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(day = WIDGET_SURFACE_DAY, night = WIDGET_SURFACE_NIGHT)
            .cornerRadius(20.dp)
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Title on the left, big value on the right. */
@Composable
fun WidgetHeader(title: String, valueText: String, valueColor: ColorProvider = primaryText(), valueSize: Int = 22) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = secondaryText(), fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
        Text(
            text = valueText,
            style = TextStyle(color = valueColor, fontSize = valueSize.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/** "Label ........ value" line for the detail rows. */
@Composable
fun DetailRow(label: String, value: String) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Vertical.CenterVertically) {
        Text(
            text = label,
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
            style = TextStyle(color = secondaryText(), fontSize = 11.sp),
        )
        Text(
            text = value,
            maxLines = 1,
            style = TextStyle(color = primaryText(), fontSize = 11.sp, fontWeight = FontWeight.Medium),
        )
    }
}

/** Centered message, used for "module is off" and "not available" states. */
@Composable
fun WidgetMessage(text: String) {
    Text(
        text = text,
        modifier = GlanceModifier.padding(12.dp),
        style = TextStyle(color = primaryText(), fontSize = 13.sp, textAlign = TextAlign.Center),
    )
}

// ---- Base class for the per-module widgets ----

/**
 * A widget for one module. Subclasses only draw [Content]; this class waits for the first
 * reading, keeps collecting, and shows a message when the module is turned off in Stats.
 * Exact sizing lets the content react to however big the user makes the widget.
 */
abstract class ModuleWidget(
    private val moduleId: String,
    private val displayName: String,
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    /** Draws the widget for a module that currently has a state. [size] is the widget's size in dp. */
    @Composable
    abstract fun Content(state: ModuleUiState, size: DpSize)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val hub = SampleHub.get(context)
        // Wait briefly for the first real readings so the first draw is not empty.
        val snapshot: List<ModuleUiState> = withTimeoutOrNull(4000) {
            hub.states.first { list -> list.any { it.id == moduleId && it.sample != null } }
        } ?: emptyList()

        provideContent {
            val live by hub.states.collectAsState(initial = snapshot)
            val state = live.firstOrNull { it.id == moduleId }
            WidgetCard {
                when {
                    state == null -> WidgetMessage("Turn on $displayName in Stats")
                    state.sample?.value == null && state.sample?.details?.containsKey("status") == true ->
                        WidgetMessage(state.sample?.details?.get("status") ?: "Not available")
                    else -> Content(state, LocalSize.current)
                }
            }
        }
    }
}
