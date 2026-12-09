package com.example.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.QuickMixerSheetActivity
import com.example.R
import com.example.SplitSoundsApp
import com.example.audio.AudioBridgeStateHolder

/**
 * Pixel-native Quick Settings Tile in the Android dropdown shade.
 * Displays active bridge / active stream count in its subtitle and opens the translucent
 * floating Material You volume & output mixer sheet directly over the user's current app.
 */
class SplitSoundsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val sheetIntent = Intent(this, QuickMixerSheetActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                1001,
                sheetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            @SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(sheetIntent)
        }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val app = application as? SplitSoundsApp
        app?.audioController?.refreshAll()

        val bridge = AudioBridgeStateHolder.state.value
        val streams = app?.audioController?.streams?.value.orEmpty()
        val activeCount = streams.count { it.isActivePlayback }

        tile.label = getString(R.string.qs_tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_split_sounds)
        tile.state = if (bridge.isRunning || activeCount > 0) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                bridge.isRunning -> "→ ${bridge.targetDeviceName}"
                activeCount > 0 -> "$activeCount active • ${bridge.targetDeviceName}"
                else -> bridge.targetDeviceName.ifBlank { getString(R.string.qs_tile_subtitle_idle) }
            }
        }
        tile.contentDescription = "${tile.label}, ${if (bridge.isRunning) "routing to ${bridge.targetDeviceName}" else "open audio mixer"}"
        tile.updateTile()
    }
}
