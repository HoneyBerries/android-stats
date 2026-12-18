package net.honeyberries.stats.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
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
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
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
import net.honeyberries.stats.ui.thermalLevel
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Shared helpers for every home-screen widget. The widget package keeps its own
// palette (it does not depend on ui/Colors.kt), and every widget imports from here
// instead of copying helpers.
// ---------------------------------------------------------------------------

// ---- Palette ----

/** Background of the widget card in light mode. */
val WIDGET_SURFACE_DAY = Color(0xFFF2F2F7)
/** Background of the widget card in dark mode. */
val WIDGET_SURFACE_NIGHT = Color(0xFF1C1C1E)
/** Main text colour in light mode. */
val TEXT_PRIMARY_DAY = Color(0xFF1C1C1E)
/** Main text colour in dark mode. */
val TEXT_PRIMARY_NIGHT = Color(0xFFFFFFFF)
/** Dimmer label colour in light mode. */
val TEXT_SECONDARY_DAY = Color(0xFF6E6E73)
/** Dimmer label colour in dark mode. */
val TEXT_SECONDARY_NIGHT = Color(0xFFAEAEB2)
/** Background colour of progress bars and gauge tracks in light mode. */
val TRACK_DAY = Color(0x33000000)
/** Background colour of progress bars and gauge tracks in dark mode. */
val TRACK_NIGHT = Color(0x40FFFFFF)

/** Green used for healthy or low-load values. */
val GREEN = Color(0xFF34C759)
/** Amber used for moderate values. */
val AMBER = Color(0xFFFFB000)
/** Orange used for high values or low battery warnings. */
val ORANGE = Color(0xFFFF7A1A)
/** Red used for critical values. */
val RED = Color(0xFFFF3B30)
/** Purple used for network readings. */
val PURPLE = Color(0xFFAF52DE)
/** Blue used as the default accent. */
val BLUE = Color(0xFF2196F3)
/** Grey used when a value is not available. */
val NEUTRAL = Color(0xFF8E8E93)

/**
 * Returns the accent colour for a module, matching the colours used in the app.
 *
 * @param moduleId The module's id, such as "cpu" or "ram".
 * @return The accent colour for that module, or blue if the id is unknown.
 */
fun widgetAccent(moduleId: String): Color = when (moduleId) {
    "cpu" -> BLUE
    "ram" -> Color(0xFF4CAF50)
    "storage" -> Color(0xFFFF9800)
    "battery" -> Color(0xFFCDDC39)
    "network" -> PURPLE
    "thermal" -> Color(0xFFFF5722)
    else -> BLUE
}

/**
 * Makes a colour provider that uses the same colour in light and dark mode.
 *
 * @param color The colour to use in both modes.
 * @return A colour provider that always returns [color].
 */
fun solid(color: Color): ColorProvider = ColorProvider(color, color)

/**
 * Returns the main text colour, which changes between light and dark mode.
 *
 * @return A colour provider with the primary text colours.
 */
fun primaryText(): ColorProvider = ColorProvider(TEXT_PRIMARY_DAY, TEXT_PRIMARY_NIGHT)

/**
 * Returns the dimmer label colour, which changes between light and dark mode.
 *
 * @return A colour provider with the secondary text colours.
 */
fun secondaryText(): ColorProvider = ColorProvider(TEXT_SECONDARY_DAY, TEXT_SECONDARY_NIGHT)

/**
 * Returns the background colour for progress bars and gauge tracks.
 *
 * @return A colour provider with the track colours for light and dark mode.
 */
fun trackColor(): ColorProvider = ColorProvider(TRACK_DAY, TRACK_NIGHT)

/**
 * Picks a colour that shows how high or low a percentage is.
 * For battery the scale is reversed, so a low charge shows as bad.
 *
 * @param moduleId The module's id. "battery" uses the reversed scale, "thermal" takes °C
 *   and uses the same bands as the app (see [thermalLevel]).
 * @param percent The value as a percentage from 0 to 100, or degrees Celsius for thermal.
 * @return Green, amber, orange or red, depending on the value.
 */
fun severity(moduleId: String, percent: Double): Color =
    when (moduleId) {
        "thermal" -> {
            when (thermalLevel(percent)) {
                0 -> GREEN
                1 -> AMBER
                2 -> ORANGE
                else -> RED
            }
        }
        "battery" -> {
            when {
                percent <= 20.0 -> RED
                percent <= 40.0 -> ORANGE
                else -> GREEN
            }
        }
        else -> {
            when {
                percent < 50.0 -> GREEN
                percent <= 75.0 -> AMBER
                percent <= 90.0 -> ORANGE
                else -> RED
            }
        }
    }

/**
 * Formats a data rate in a readable unit. Delegates to the shared [net.honeyberries.stats.core.formatRate].
 *
 * @param bytesPerSecond The rate in bytes per second.
 * @return The rate as text, such as "1.5 MB/s".
 */
fun formatRate(bytesPerSecond: Double): String = net.honeyberries.stats.core.formatRate(bytesPerSecond)

// ---- Size tiers ----

/** Rough size classes, so a widget can show more detail as the user makes it bigger. */
enum class WidgetTier { SMALL, MEDIUM, LARGE }

/**
 * Works out which size class a widget falls into.
 *
 * @param size The widget's size in dp.
 * @return [WidgetTier.SMALL], [WidgetTier.MEDIUM] or [WidgetTier.LARGE].
 */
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
 * @param values The readings to plot, oldest first.
 * @param color The colour of the main line and its fill.
 * @param widthPx The bitmap width in pixels. Clamped to 40..480.
 * @param heightPx The bitmap height in pixels. Clamped to 20..240.
 * @param maxValue The top of the scale, such as 100 for percent. Null scales to the data.
 * @param second An optional second line, such as network upload, drawn on the same scale.
 * @param secondColor The colour of the second line.
 * @return A transparent bitmap containing the graph.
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

/**
 * Shows a line graph at a fixed size in dp. Until there are at least two readings,
 * it shows a "Collecting…" label instead.
 *
 * @param values The readings to plot, oldest first.
 * @param color The colour of the main line.
 * @param width The width of the graph.
 * @param height The height of the graph.
 * @param maxValue The top of the scale, such as 100 for percent. Null scales to the data.
 * @param second An optional second line drawn on the same scale.
 * @param secondColor The colour of the second line.
 * @param modifier Extra modifiers for the image.
 * @param contentDescription Text read aloud for the graph, or null to hide it from accessibility services.
 */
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
    contentDescription: String? = null,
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
        contentDescription = contentDescription,
        contentScale = ContentScale.FillBounds,
        modifier = modifier.width(width).height(height),
    )
}

/**
 * Draws a ring gauge onto a transparent square bitmap.
 *
 * @param fraction How full the ring is, from 0 to 1. Values outside that range are clamped.
 * @param color The colour of the filled part of the ring.
 * @param sizePx The width and height of the bitmap in pixels. Clamped to 40..260.
 * @param trackColor The colour of the empty part of the ring.
 * @return A transparent square bitmap containing the ring.
 */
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

/**
 * Shows a ring gauge with a short text label in the middle.
 *
 * @param fraction How full the ring is, from 0 to 1.
 * @param color The colour of the filled part of the ring.
 * @param centerText The text shown in the middle of the ring.
 * @param diameter The width and height of the gauge in dp.
 * @param contentDescription Text read aloud for the ring image, or null to hide it from accessibility services.
 */
@Composable
fun RingGauge(
    fraction: Double,
    color: Color,
    centerText: String,
    diameter: androidx.compose.ui.unit.Dp,
    contentDescription: String? = null,
) {
    val density = LocalContext.current.resources.displayMetrics.density
    Box(modifier = GlanceModifier.width(diameter).height(diameter), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(renderRing(fraction, color, (diameter.value * density).roundToInt())),
            contentDescription = contentDescription,
            modifier = GlanceModifier.width(diameter).height(diameter),
        )
        Text(
            text = centerText,
            style = TextStyle(color = primaryText(), fontSize = (diameter.value / 4.2f).sp, fontWeight = FontWeight.Bold),
        )
    }
}

// ---- Card scaffold and small pieces ----

/**
 * Shows a rounded card that fills the widget and opens the app when tapped.
 * Every widget draws its content inside one of these.
 *
 * @param route The module id to open on tap (such as "cpu"), or null to open the Overview.
 *   Each module gets its own data URI, so their PendingIntents do not collide.
 * @param content The widget content to draw inside the card, centred.
 */
@Composable
fun WidgetCard(route: String? = null, content: @Composable () -> Unit) {
    val onClick: Action = if (route == null) {
        actionStartActivity<MainActivity>()
    } else {
        actionStartActivity(
            Intent(LocalContext.current, MainActivity::class.java)
                .setData(Uri.parse("stats://module/$route"))
                .putExtra(MainActivity.EXTRA_ROUTE, route)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
        )
    }
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(day = WIDGET_SURFACE_DAY, night = WIDGET_SURFACE_NIGHT)
            .cornerRadius(20.dp)
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Shows a title on the left and a large value on the right.
 *
 * @param title The small label on the left.
 * @param valueText The main value on the right.
 * @param valueColor The colour of the value.
 * @param valueSize The font size of the value, in sp.
 */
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

/**
 * Shows one detail line with a label on the left and a value on the right.
 *
 * @param label The label on the left.
 * @param value The value on the right.
 */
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

/**
 * Shows a centred message, used for "module is off" and "not available" states.
 *
 * @param text The message to show.
 */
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
 * A widget for one module. Subclasses only draw [Content]. This class waits for the first
 * reading, keeps listening for new ones, and shows a message when the module is turned off in Stats.
 * Exact sizing lets the content react to however big the user makes the widget.
 *
 * @param moduleId The id of the module this widget shows, such as "cpu".
 * @param displayName The module's name, used in the "Turn on ... in Stats" message.
 */
abstract class ModuleWidget(
    private val moduleId: String,
    private val displayName: String,
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    /**
     * Draws the module's content inside the widget card. Called whenever the module is on and not
     * reporting itself as unavailable.
     *
     * @param state The module's current state, including its latest value and history. Its sample
     *   can still be null if no reading has arrived yet.
     * @param size The widget's size in dp.
     */
    @Composable
    abstract fun Content(state: ModuleUiState, size: DpSize)

    /**
     * Prepares the widget's content. Waits up to 4 seconds for the first reading, then keeps
     * the widget updated as new readings arrive.
     *
     * @param context The Android context used to reach the sample pipeline.
     * @param id The id of this widget instance.
     */
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val hub = SampleHub.get(context)
        // Wait briefly for the first real readings so the first draw is not empty.
        val snapshot: List<ModuleUiState> = withTimeoutOrNull(4000) {
            hub.states.first { list -> list.any { it.id == moduleId && it.sample != null } }
        } ?: emptyList()

        provideContent {
            val live by hub.states.collectAsState(initial = snapshot)
            val state = live.firstOrNull { it.id == moduleId }
            WidgetCard(route = moduleId) {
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
