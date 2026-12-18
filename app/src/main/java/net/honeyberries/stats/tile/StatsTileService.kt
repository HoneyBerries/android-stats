package net.honeyberries.stats.tile

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.honeyberries.stats.MainActivity
import net.honeyberries.stats.service.StatsService
import net.honeyberries.stats.settings.SettingsRepository

/**
 * Quick Settings tile that switches the live stats notification on and off.
 *
 * The tile reads the saved `notificationEnabled` setting, so it always matches the switch in the
 * app. Turning the notification on needs the POST_NOTIFICATIONS permission on Android 13+; if it
 * is missing, tapping the tile opens the app instead so the user can grant it.
 */
class StatsTileService : TileService() {

    /** Runs the settings reads and writes on the main thread, cancelled in [onDestroy]. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * Called when the tile becomes visible in the Quick Settings panel. Reads the saved setting
     * and shows the tile as active or inactive.
     */
    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val enabled = SettingsRepository(applicationContext).settings.first().notificationEnabled
            updateTileState(enabled)
        }
    }

    /**
     * Called when the user taps the tile. Flips the saved setting and starts or stops
     * [StatsService] to match. If turning on without notification permission, opens the app.
     */
    override fun onClick() {
        super.onClick()
        scope.launch {
            val repo = SettingsRepository(applicationContext)
            val current = repo.settings.first().notificationEnabled
            val turningOn = !current

            // Android 13+ will not show the notification without the runtime permission, so send
            // the user to the app, where the permission can be requested.
            if (turningOn && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                openAppToGrantPermission()
                return@launch
            }

            repo.setNotificationEnabled(turningOn)
            if (turningOn) {
                try {
                    StatsService.start(this@StatsTileService)
                } catch (e: Exception) {
                    // The service could not start (e.g. foreground start not allowed), so undo the
                    // saved setting to keep the tile and the app switch in step.
                    repo.setNotificationEnabled(false)
                    updateTileState(false)
                    return@launch
                }
            } else {
                StatsService.stop(this@StatsTileService)
            }
            updateTileState(turningOn)
        }
    }

    /** Cancels pending settings work when the tile service is destroyed. */
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Sets the tile's label and active or inactive state, then pushes the change to the system.
     * Does nothing if the tile is not available (for example, not listening).
     *
     * @param active true to show the tile as on, false to show it as off.
     */
    private fun updateTileState(active: Boolean) {
        val tile: Tile = qsTile ?: return
        tile.label = "Live stats"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    /**
     * Opens [MainActivity] so the user can grant the notification permission. The tile panel is
     * collapsed first. Uses the PendingIntent form on API 34+ and the Intent form below it.
     */
    // The Intent form is only used below API 34, where it is still allowed.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openAppToGrantPermission() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
