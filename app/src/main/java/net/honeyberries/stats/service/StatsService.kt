package net.honeyberries.stats.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.PowerManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.honeyberries.stats.MainActivity
import net.honeyberries.stats.R
import net.honeyberries.stats.widget.updateStatsWidgets
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.ui.ModuleUiState

/**
 * Keeps a live stats notification in the shade (our version of the MacStats menu bar).
 * It collects the shared [SampleHub], so it adds no extra sensor polling of its own.
 */
class StatsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        // Must call startForeground quickly, so show a placeholder first.
        startForeground(
            NOTIFICATION_ID,
            build("Starting…", null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        registerScreenReceiver()
        // Only sample while the screen is on: an always-on monitor must not drain the battery.
        if (getSystemService(PowerManager::class.java).isInteractive) startCollecting() else stopCollecting()
        return START_STICKY
    }

    /** Collects the shared stats and refreshes the notification (and the widget, every 30 s). */
    private fun startCollecting() {
        if (job?.isActive == true) return
        job = scope.launch {
            var lastWidgetUpdate = 0L
            SampleHub.get(this@StatsService).states.collect { states ->
                if (states.all { it.sample == null }) return@collect
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, build(summary(states), details(states)))
                val now = System.currentTimeMillis()
                if (now - lastWidgetUpdate >= WIDGET_INTERVAL_MS) {
                    lastWidgetUpdate = now
                    runCatching { updateStatsWidgets(this@StatsService) }
                }
            }
        }
    }

    private fun stopCollecting() {
        job?.cancel()
        job = null
    }

    private var screenReceiver: BroadcastReceiver? = null

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_ON) startCollecting() else stopCollecting()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        screenReceiver?.let { unregisterReceiver(it) }
        screenReceiver = null
        scope.cancel()
        super.onDestroy()
    }

    /** One line, e.g. "CPU 32% · Memory 54% · Battery 80%". */
    private fun summary(states: List<ModuleUiState>): String =
        states.joinToString("  ·  ") { "${it.title} ${valueText(it)}" }

    /** Expanded text: one line per module. */
    private fun details(states: List<ModuleUiState>): String =
        states.joinToString("\n") { "${it.title}: ${valueText(it)}" }

    private fun valueText(s: ModuleUiState): String {
        val sample = s.sample ?: return "…"
        val v = sample.value ?: return "n/a"
        return when (sample.unit) {
            "%" -> "${Math.round(v)}%"
            "B/s" -> when {
                v >= 1_048_576 -> "%.1f MB/s".format(v / 1_048_576)
                v >= 1024 -> "%.0f KB/s".format(v / 1024)
                else -> "${Math.round(v)} B/s"
            }
            else -> "%.1f %s".format(v, sample.unit)
        }
    }

    private fun build(title: String, big: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_stats)
            .setContentTitle(title)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (big != null) b.setStyle(NotificationCompat.BigTextStyle().bigText(big))
        return b.build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Live stats", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shows current CPU, memory and battery in the notification shade" },
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "live_stats"
        private const val NOTIFICATION_ID = 1
        private const val WIDGET_INTERVAL_MS = 30_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, StatsService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StatsService::class.java))
        }
    }
}
