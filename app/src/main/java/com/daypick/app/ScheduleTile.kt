package com.daypick.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class ScheduleTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null
    private var watching = false
    private val clock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = update()
    }
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = update()
    }

    override fun onStartListening() {
        super.onStartListening()
        if (!watching) {
            registerReceiver(clock, IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }, RECEIVER_NOT_EXPORTED)
            runCatching { contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer) }
            watching = true
        }
        update()
    }

    private fun update() {
        val app = application as DayPick
        refresh?.cancel()
        refresh = scope.launch {
            val options = app.options.state.first()
            val next = app.schedule.next(options)
            val today = LocalDate.now()
            val subtitle = when {
                next == null && !app.calendar.granted -> "Connect your calendar"
                next == null -> "No upcoming events"
                else -> {
                    val date = next.start.date()
                    val day = when (date) {
                        today -> "Today"
                        today.plusDays(1) -> "Tomorrow"
                        else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
                    }
                    "$day · ${next.time(options["clock"], android.text.format.DateFormat.is24HourFormat(this@ScheduleTile)).substringBefore(" – ")}"
                }
            }
            qsTile?.apply {
                label = getString(R.string.app_name)
                this.subtitle = subtitle
                contentDescription = "$label, $subtitle"
                state = if (next == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                updateTile()
            }
        }
    }
    private fun stopWatching() {
        refresh?.cancel()
        if (watching) {
            unregisterReceiver(clock)
            contentResolver.unregisterContentObserver(observer)
            watching = false
        }
    }

    override fun onStopListening() {
        stopWatching()
        super.onStopListening()
    }
    override fun onClick() {
        super.onClick()
        val open = Runnable {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, PopupActivity.intent(this),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }
    override fun onDestroy() {
        stopWatching()
        scope.cancel()
        super.onDestroy()
    }
}
