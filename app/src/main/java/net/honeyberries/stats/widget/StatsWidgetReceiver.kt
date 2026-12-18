package net.honeyberries.stats.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Receiver for the Summary widget. Android uses it to add, update and remove placed copies
 * of the widget. Its class name must never change, or widgets users already placed will stop working.
 */
class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    /** The Summary widget this receiver manages. */
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()
}
