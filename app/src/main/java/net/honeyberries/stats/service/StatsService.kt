package net.honeyberries.stats.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.honeyberries.stats.MainActivity
import net.honeyberries.stats.R
import net.honeyberries.stats.widget.updateStatsWidgets
import net.honeyberries.stats.core.SampleHub
import net.honeyberries.stats.settings.AppSettings
import net.honeyberries.stats.settings.SettingsRepository
import net.honeyberries.stats.ui.ModuleUiState
import net.honeyberries.stats.ui.formatWithUnit
import kotlin.math.roundToInt

/**
 * Keeps a live stats notification in the shade (our version of the MacStats menu bar).
 * It collects the shared [SampleHub], so it adds no extra sensor polling of its own.
 */
class StatsService : Service() {

    /** Runs the sampling work in the background, separate from the main thread. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The running sampling job, or null when sampling is paused (screen off). */
    private var job: Job? = null

    /** Battery alerts that have fired and not re-armed yet (see [evaluateAlerts]). */
    @Volatile
    private var firedAlerts: Set<String> = emptySet()

    /** Latest settings, kept up to date by a collector in [registerBatteryAlerts]. Null until loaded. */
    @Volatile
    private var latestSettings: AppSettings? = null

    /**
     * The most recent battery intent (live or sticky). Kept so that when the settings arrive
     * later, the collector in [registerBatteryAlerts] can re-check alerts against them.
     */
    @Volatile
    private var lastBatteryIntent: Intent? = null

    /**
     * This service is not bound to anything, so it always returns null.
     *
     * @param intent the intent used to bind, unused here.
     * @return null, because binding is not supported.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Starts the service in the foreground, watches for screen on and off, and begins
     * sampling if the screen is currently on.
     *
     * @param intent the intent that started the service, may be null on a restart.
     * @param flags extra information about the start request, from Android.
     * @param startId a unique id for this start request, from Android.
     * @return START_STICKY, so Android restarts the service if it is stopped by the system,
     *   or START_NOT_STICKY if startForeground failed.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        // Must call startForeground quickly, so show a placeholder first.
        // It can throw (e.g. ForegroundServiceStartNotAllowedException on a background
        // sticky restart, or SecurityException), so stop quietly instead of crashing.
        try {
            startForeground(
                NOTIFICATION_ID,
                build("Starting…", null),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A sticky restart (intent == null) can come back after the user turned the notification
        // off, so check the setting and stop again if it is off. A normal start (intent != null)
        // skips this: SettingsScreen writes the setting asynchronously before it starts the
        // service, so reading it here could see the old value and stop a just-enabled service.
        if (intent == null) {
            scope.launch {
                val enabled = SettingsRepository(applicationContext).settings.first().notificationEnabled
                if (!enabled) stopSelf()
            }
        }
        registerScreenReceiver()
        registerBatteryAlerts()
        // Only sample while the screen is on: an always-on monitor must not drain the battery.
        if (getSystemService(PowerManager::class.java).isInteractive) startCollecting() else stopCollecting()
        return START_STICKY
    }

    /** Collects the shared stats and refreshes the notification (and the widget, every 30 s). */
    private fun startCollecting() {
        if (job?.isActive == true) return
        job = scope.launch {
            var lastWidgetUpdate = 0L
            // Battery alerts are not evaluated here: they come from the battery broadcast
            // (see registerBatteryAlerts), so they still work while the screen is off.
            SampleHub.get(this@StatsService).states.collect { states ->
                if (states.all { it.sample == null }) return@collect
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, build(summary(states), details(states)))
                val now = System.currentTimeMillis()
                if (now - lastWidgetUpdate >= WIDGET_INTERVAL_MS) {
                    lastWidgetUpdate = now
                    // Not runCatching: it would swallow CancellationException and keep the
                    // coroutine running after it was cancelled (e.g. when the screen turns off).
                    try {
                        updateStatsWidgets(this@StatsService)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Widget refresh failed", e)
                    }
                }
            }
        }
    }

    /** Pauses sampling and stops refreshing the notification and widgets. */
    private fun stopCollecting() {
        job?.cancel()
        job = null
    }

    /** Listens for the screen turning on or off. Null until it is registered. */
    private var screenReceiver: BroadcastReceiver? = null

    /** Registers the screen on/off listener once, so sampling follows the screen. */
    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        screenReceiver = object : BroadcastReceiver() {
            /**
             * Starts sampling when the screen turns on, and stops it when the screen turns off.
             *
             * @param context the context the broadcast was received in.
             * @param intent the broadcast, whose action says screen on or off.
             */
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

    /** Listens for battery changes for the life of the service. Null until it is registered. */
    private var batteryReceiver: BroadcastReceiver? = null

    /**
     * Registers the battery listener once, and starts keeping [latestSettings] up to date.
     * This is a broadcast receiver, not a polling loop: Android wakes us only when the battery
     * state changes, so alerts fire even while the screen is off and sampling is paused.
     */
    private fun registerBatteryAlerts() {
        if (batteryReceiver != null) return
        scope.launch {
            SettingsRepository(applicationContext).settings.collect { settings ->
                latestSettings = settings
                // Re-check alerts with the newest settings and the last known reading. This covers the
                // first reading (which arrived before settings loaded) and threshold changes. firedAlerts
                // is only touched on the main thread, so hop there before calling onBatteryIntent.
                withContext(Dispatchers.Main) {
                    lastBatteryIntent?.let { onBatteryIntent(it) }
                }
            }
        }
        val receiver = object : BroadcastReceiver() {
            /**
             * Passes each battery broadcast to [onBatteryIntent].
             *
             * @param context the context the broadcast was received in.
             * @param intent the ACTION_BATTERY_CHANGED broadcast.
             */
            override fun onReceive(context: Context, intent: Intent) {
                lastBatteryIntent = intent
                onBatteryIntent(intent)
            }
        }
        batteryReceiver = receiver
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        // A dynamic receiver does not get the sticky battery intent through onReceive. Instead
        // registerReceiver returns it right away (or null if there is none), so handle it here.
        val sticky: Intent? = ContextCompat.registerReceiver(
            this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        sticky?.let {
            lastBatteryIntent = it
            onBatteryIntent(it)
        }
    }

    /**
     * Reads the level and charging state from a battery broadcast, evaluates the alert rules
     * and posts any that fire. Missing extras give a null percent, so nothing is posted.
     * Skipped until the settings have loaded, which is quick after the service starts.
     *
     * @param intent an ACTION_BATTERY_CHANGED intent (live or sticky).
     */
    private fun onBatteryIntent(intent: Intent) {
        val settings = latestSettings ?: return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) level * 100.0 / scale else null
        // Use the real charge state, not "plugged in": a weak charger that still drains the battery
        // must not count as charging, or the low-battery alert would never fire.
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val (toPost, newFired) = evaluateAlerts(
            percent, charging, settings.chargeLimitAlert, settings.lowBatteryAlert, firedAlerts,
        )
        firedAlerts = newFired
        if (toPost.isNotEmpty() && percent != null) postAlerts(toPost, percent)
    }

    /** Unregisters the screen and battery listeners and cancels all background work. */
    override fun onDestroy() {
        screenReceiver?.let { unregisterReceiver(it) }
        screenReceiver = null
        batteryReceiver?.let { unregisterReceiver(it) }
        batteryReceiver = null
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Builds the one-line notification title, e.g. "CPU 32% · Memory 54% · Battery 80%".
     *
     * @param states the current state of each enabled module.
     * @return the modules and their values joined on one line.
     */
    private fun summary(states: List<ModuleUiState>): String =
        states.joinToString("  ·  ") { "${it.title} ${valueText(it)}" }

    /**
     * Builds the expanded notification text, with one line per module.
     *
     * @param states the current state of each enabled module.
     * @return a multi-line string, one "name: value" line per module.
     */
    private fun details(states: List<ModuleUiState>): String =
        states.joinToString("\n") { "${it.title}: ${valueText(it)}" }

    /**
     * Formats one module's latest value for display, with units such as % or MB/s.
     * Uses the same formatter as the dashboard, so the numbers match the app.
     *
     * @param s the module's current state.
     * @return the formatted value, "…" while loading, or "n/a" if unavailable.
     */
    private fun valueText(s: ModuleUiState): String {
        val sample = s.sample ?: return "…"
        val v = sample.value ?: return "n/a"
        return formatWithUnit(v, sample.unit)
    }

    /**
     * Builds the ongoing, silent notification that the foreground service shows.
     * Tapping it opens the app.
     *
     * @param title the main line of the notification.
     * @param big optional longer text shown when the notification is expanded, or null.
     * @return the finished notification.
     */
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

    /**
     * Posts one notification per fired alert. Skipped silently if the user has not allowed
     * notifications (Android 13+ needs the POST_NOTIFICATIONS runtime permission).
     *
     * @param ids the alert ids from [evaluateAlerts].
     * @param percent the battery level to show in the notification.
     */
    private fun postAlerts(ids: List<String>, percent: Double) {
        val nm = getSystemService(NotificationManager::class.java)
        if (!canPostAlerts(nm)) return
        createAlertChannel(nm)
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val level = "${percent.roundToInt()}%"
        ids.forEach { id ->
            val (notifId, text) = when (id) {
                ALERT_CHARGE_LIMIT -> ALERT_CHARGE_ID to "Charged to your limit, you can unplug"
                ALERT_LOW_BATTERY -> ALERT_LOW_BATTERY_ID to "Battery is running low, consider charging"
                else -> return@forEach
            }
            val n = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_stats)
                .setContentTitle("Battery $level")
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, n)
        }
    }

    /**
     * Whether this app may post notifications right now.
     *
     * @param nm the notification manager.
     * @return true if notifications are enabled and, on Android 13+, the permission is granted.
     */
    private fun canPostAlerts(nm: NotificationManager): Boolean {
        if (!nm.areNotificationsEnabled()) return false
        // Before Android 13 the permission is not a runtime permission, so it is always allowed.
        return Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Creates the battery alerts notification channel if it does not exist yet.
     *
     * @param nm the notification manager.
     */
    private fun createAlertChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL_ID, "Battery alerts", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Tells you when the battery reaches your charge limit or runs low" },
            )
        }
    }

    /** Creates the low-importance notification channel if it does not exist yet. */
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
        private const val TAG = "StatsService"
        private const val CHANNEL_ID = "live_stats"
        private const val NOTIFICATION_ID = 1
        private const val WIDGET_INTERVAL_MS = 30_000L
        private const val ALERT_CHANNEL_ID = "alerts"
        private const val ALERT_CHARGE_ID = 100
        private const val ALERT_LOW_BATTERY_ID = 101

        /**
         * Starts the live stats service as a foreground service.
         *
         * @param context used to start the service.
         */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, StatsService::class.java))
        }

        /**
         * Stops the live stats service and removes its notification.
         *
         * @param context used to stop the service.
         */
        fun stop(context: Context) {
            context.stopService(Intent(context, StatsService::class.java))
        }
    }
}
