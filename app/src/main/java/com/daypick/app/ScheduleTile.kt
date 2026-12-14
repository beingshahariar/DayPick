package com.daypick.app

import android.app.ActivityOptions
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
import java.time.format.TextStyle
import java.util.Locale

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
            val showEventTitle = options["tileDisplay"] != "App" && !(isLocked && options.enabled("private"))
            val primaryLabel = when {
                next != null && showEventTitle -> next.title
                else -> getString(R.string.app_name)
            }
            val subtitle = when {
                next == null && !app.calendar.granted -> "Connect calendar"
                next == null -> "No upcoming events"
                else -> {
                    val date = next.start.date()
                    val day = when {
                        date == today -> "Today"
                        date.isAfter(today) && date.isBefore(today.plusDays(7)) ->
                            date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                        else -> date.format(DateTimeFormatter.ofPattern("MMM d"))
                    }
                    val startTime = next.time(
                        options["clock"],
                        android.text.format.DateFormat.is24HourFormat(this@ScheduleTile)
                    ).substringBefore(" – ")
                    "$day $startTime"
                }
            }
            qsTile?.apply {
                label = primaryLabel
                this.subtitle = subtitle
                contentDescription = "$primaryLabel, $subtitle"
                state = if (next == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                updateTile()
            }
        }
    }

    private fun stopWatching() {
        refresh?.cancel()
        if (watching) {
            runCatching { unregisterReceiver(clock) }
            runCatching { contentResolver.unregisterContentObserver(observer) }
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
            val anim = ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    0,
                    PopupActivity.intent(this, fromTile = true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    anim
                )
            )
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }

    override fun onDestroy() {
        stopWatching()
        scope.cancel()
        super.onDestroy()
    }
}
