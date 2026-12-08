package com.rohit.jarvis

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: swipe down, tap, and talk. */
class JarvisTile : TileService() {
    override fun onStartListening() { refresh() }

    override fun onClick() {
        val i = Intent(this, MainActivity::class.java)
            .putExtra("quick_listen", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 4, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (Bus.state.value != JState.OFF) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = Prefs(this).assistantName
        t.updateTile()
    }
}
