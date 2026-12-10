package com.example.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity
import com.example.R
import com.example.SplitSoundsApp
import com.example.shizuku.ShizukuAvailability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pixel Quick Settings Tile for Split Sounds.
 * - Tap when OFF: enables Exclusive Split Audio and highlights the tile (STATE_ACTIVE).
 * - Tap when ON: disables Exclusive Split Audio and dims the tile (STATE_INACTIVE).
 * - Hold (long-press): opens Split Sounds directly via QS_TILE_PREFERENCES.
 */
class SplitSoundsTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        val app = application as? SplitSoundsApp
        app?.shizukuRoutingManager?.refreshStatus()
        updateTileUi()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? SplitSoundsApp ?: return
        val current = app.shizukuRoutingManager.state.value

        if (current.availability == ShizukuAvailability.ACTIVE) {
            tileScope.launch {
                app.disableExclusiveSplit()
                updateTileUi()
            }
        } else {
            tileScope.launch {
                val result = app.enableExclusiveSplit()
                result.onSuccess {
                    updateTileUi()
                }.onFailure { err ->
                    val reason = err.localizedMessage.orEmpty()
                    updateTileUi(temporarySubtitle = shortFailureSubtitle(reason))
                    // If setup/authorization/app selection is needed, open the app directly
                    val needsSetupUi = reason.contains("Shizuku", ignoreCase = true) ||
                        reason.contains("Choose", ignoreCase = true)
                    if (needsSetupUi) {
                        withContext(Dispatchers.Main) {
                            openMainApp()
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        tileScope.cancel()
    }

    private fun updateTileUi(temporarySubtitle: String? = null) {
        val tile = qsTile ?: return
        val app = application as? SplitSoundsApp
        val shizuku = app?.shizukuRoutingManager?.state?.value
        val isActive = shizuku?.availability == ShizukuAvailability.ACTIVE

        tile.label = getString(R.string.qs_tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_split_sounds)
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !temporarySubtitle.isNullOrBlank() -> temporarySubtitle
                isActive -> {
                    val appLabel = shizuku?.activeBtAppLabel?.takeIf { it.isNotBlank() } ?: "BT App"
                    "$appLabel → BT"
                }
                else -> getString(R.string.qs_tile_subtitle_idle)
            }
        }
        tile.contentDescription = if (isActive) {
            "${tile.label}, On"
        } else {
            "${tile.label}, Off"
        }
        tile.updateTile()
    }

    private fun shortFailureSubtitle(reason: String): String = when {
        reason.contains("Bluetooth", ignoreCase = true) && reason.contains("Connect", ignoreCase = true) -> "No Bluetooth"
        reason.contains("Choose", ignoreCase = true) -> "Pick App"
        reason.contains("Authorize", ignoreCase = true) -> "Authorize"
        reason.contains("Shizuku", ignoreCase = true) -> "Start Shizuku"
        else -> "Off"
    }

    private fun openMainApp() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_QS_TILE_PREFERENCES
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                1002,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            @SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(launchIntent)
        }
    }
}
