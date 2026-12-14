package com.daypick.app

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** QA control. Change only the launch flag which can affect the system transition. */
class TransitionAuditTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val open = Runnable {
            val intent = PopupActivity.intent(this, fromTile = true)
            intent.flags = intent.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION.inv()
            startActivityAndCollapse(PendingIntent.getActivity(
                this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            ))
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }
}
