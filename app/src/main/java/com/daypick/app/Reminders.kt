package com.daypick.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.service.quicksettings.TileService
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.concurrent.TimeUnit

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Plan ADD COLUMN allDay INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Plan ADD COLUMN endDate TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN timezone TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN people TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN meetingUrl TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN location TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN repeatRule TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN repeatEnd TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Plan ADD COLUMN allDayReminderTime TEXT NOT NULL DEFAULT ''")
    }
}

class DayPick : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val options by lazy { Preferences(this) }
    val storage by lazy {
        Room.databaseBuilder(this, DayDatabase::class.java, "daypick.db")
            .addMigrations(MIGRATION_1_2)
            .build()
            .storage()
    }
    val calendar by lazy { DeviceCalendar(this) }
    val schedule by lazy { Schedule(calendar, storage::plans) }
    val reminders by lazy { Reminders(this) }
    val overlay by lazy { ReminderOverlay(this) }

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val providerRefresh = Runnable { refresh() }

    override fun onCreate() {
        super.onCreate()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("schedule-periodic",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReconcileWork>(15, TimeUnit.MINUTES).build())
        enqueueCalendarWatcher(ExistingWorkPolicy.KEEP)
        val observer = object : ContentObserver(refreshHandler) {
            override fun onChange(selfChange: Boolean) {
                refreshHandler.removeCallbacks(providerRefresh)
                refreshHandler.postDelayed(providerRefresh, 500)
            }
        }
        listOf(CalendarContract.Events.CONTENT_URI, CalendarContract.Reminders.CONTENT_URI,
            CalendarContract.Calendars.CONTENT_URI).forEach { uri ->
            runCatching { contentResolver.registerContentObserver(uri, true, observer) }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }, filter, RECEIVER_NOT_EXPORTED)
    }

    fun enqueueCalendarWatcher(policy: ExistingWorkPolicy) {
        val trigger = Constraints.Builder()
            .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(5, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("calendar-provider-watch", policy,
            OneTimeWorkRequestBuilder<ReconcileWork>().setConstraints(trigger)
                .setInputData(workDataOf("watchCalendar" to true)).build())
    }

    private var lastOpenRefresh: Long? = null

    fun refreshOnOpen() {
        val now = SystemClock.elapsedRealtime()
        if (lastOpenRefresh?.let { now - it < 30_000 } == true) return
        lastOpenRefresh = now
        refresh()
    }

    fun refresh() {
        WorkManager.getInstance(this).enqueueUniqueWork("schedule-refresh", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<ReconcileWork>().build())
    }
}

class ReconcileWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val app = applicationContext as DayPick
        app.reminders.reconcile()
        if (inputData.getBoolean("watchCalendar", false)) {
            app.enqueueCalendarWatcher(ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        Result.success()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.retry()
    }
}
class ScheduleChanges : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_USER_UNLOCKED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                (context.applicationContext as DayPick).refresh()
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != "alarm" && action != "snooze" || intent.data?.authority != action) return
        val id = intent.data?.lastPathSegment ?: return
        val pending = goAsync()
        val app = context.applicationContext as DayPick
        app.scope.launch {
            try {
                if (action == "snooze") app.reminders.snooze(id)
                else app.reminders.deliver(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                app.refresh()
            } finally {
                pending.finish()
            }
        }
    }
}

interface ReminderScheduling {
    suspend fun reconcile()
}

class Reminders(private val app: DayPick) : ReminderScheduling {
    private val mutex = Mutex()
    private val registered = mutableMapOf<String, AlarmRegistration>()
    private val storage get() = app.storage
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    private val notificationManager get() = app.getSystemService(NotificationManager::class.java)
    val exact get() = alarms.canScheduleExactAlarms()
    val canNotify get() = app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        && notificationManager.areNotificationsEnabled()

    private fun alarmIntent(id: String, action: String) = Intent(app, AlarmReceiver::class.java).setAction(action)
        .setData(Uri.Builder().scheme("daypick").authority(action).appendPath(id).build())

    private fun broadcast(id: String, action: String) = PendingIntent.getBroadcast(app, 0, alarmIntent(id, action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun schedule(record: AlarmRecord) {
        val registration = registrationFor(record, exact)
        if (registered[record.id] == registration) return
        val pending = broadcast(record.id, "alarm")
        if (registration.exactRequested) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.due, pending)
                registered[record.id] = registration
                return
            } catch (_: SecurityException) {
                // Access can change between checking the permission and registering the alarm.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.due, pending)
        registered[record.id] = registration.copy(exactRequested = false)
    }

    override suspend fun reconcile() = mutex.withLock {
        val now = Instant.now()
        val options = app.options.state.first()
        val existing = storage.alarms()
        val from = now.date().minusDays(2)
        val until = now.date().plusDays(35)
        val device = try {
            app.calendar.entries(from, until, options)
        } catch (_: CalendarReadUnavailable) {
            null
        }
        val entries = device.orEmpty() + app.schedule.localEntries(from, until)
        val followCalendar = options.enabled("followCalendar")
        val advance5 = options.enabled("advance5")
        val plan = planAlarms(
            entries = entries,
            existing = existing,
            now = now.toEpochMilli(),
            calendarUnavailable = device == null,
            followCalendar = followCalendar,
            advance5 = advance5,
            atStart = options.enabled("atStart")
        )
        for (old in plan.cancel) {
            if (!old.delivered) disarm(old.id)
            storage.removeAlarm(old.id)
        }
        plan.defer.forEach { disarm(it.id) }
        val previous = existing.associateBy { it.id }
        for (record in plan.arm) {
            if (previous[record.id] != record) storage.saveAlarm(record)
            schedule(record)
        }
        runCatching { TileService.requestListeningState(app, ComponentName(app, ScheduleTile::class.java)) }
        if (device == null) throw CalendarReadUnavailable()
    }

    private fun disarm(id: String) {
        val intent = alarmIntent(id, "alarm")
        PendingIntent.getBroadcast(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
        registered.remove(id)
    }

    private fun armOneShot(record: AlarmRecord) {
        if (registered.size < 350) schedule(record) else app.refresh()
    }

    suspend fun test(seconds: Int) {
        val due = System.currentTimeMillis() + seconds * 1000L
        val record = AlarmRecord("test:${java.util.UUID.randomUUID()}", "", due, due, "test")
        mutex.withLock {
            storage.saveAlarm(record)
            if (seconds > 0) armOneShot(record)
        }
        if (seconds == 0) deliver(record.id)
    }

    suspend fun snooze(id: String) = mutex.withLock {
        val previous = storage.alarm(id) ?: return@withLock
        val due = System.currentTimeMillis() + app.options.state.first().number("snooze") * 60_000L
        if (!previous.delivered) return@withLock
        val record = snoozedAlarm(previous, due)
        if (storage.alarm(record.id) != null) return@withLock
        storage.saveAlarm(record)
        notificationManager.cancel(id, 1)
        armOneShot(record)
    }

    suspend fun deliver(id: String) = mutex.withLock {
        val record = storage.alarm(id) ?: return@withLock
        registered.remove(id)
        if (record.delivered) return@withLock
        val now = System.currentTimeMillis()
        if (record.due > now) {
            schedule(record)
            return@withLock
        }
        val options = app.options.state.first()
        val time = Instant.ofEpochMilli(record.start)
        val entry = if (record.kind == "test") Entry("test", "Day Pick test reminder", time,
            time.plusSeconds(60), false, "", "Test", "", emptyList())
        else {
            val from = time.date().minusDays(1)
            val until = time.date().plusDays(2)
            val entries = if (record.entryKey.startsWith("local:")) app.schedule.localEntries(from, until)
                else app.calendar.entries(from, until, options)
            entries.firstOrNull { it.key == record.entryKey }
        }
        val followCalendar = options.enabled("followCalendar")
        val advance5 = options.enabled("advance5")
        if (entry == null || !eligible(record, entry, now, followCalendar, advance5, options.enabled("atStart"))) {
            storage.removeAlarm(id)
            return@withLock
        }
        if (storage.claim(id) != 1) return@withLock
        val displayKind = reminderDisplayKind(record, entry)
        val payload = ReminderPopupPayload(
            alarmId = id,
            entry = entry,
            kind = displayKind,
            onSnooze = { app.scope.launch { snooze(id) } },
            onDismiss = { onPopupDismissed(id, record.kind) }
        )
        val shown = options.enabled("overlay") && withContext(Dispatchers.Main) {
            app.overlay.show(payload)
        }
        val keepRecord = if (shown) {
            options.enabled("keepNotification") && !(record.kind == "test" && options.enabled("autoClearTest"))
        } else {
            true
        }
        if (!keepRecord || !canNotify) return@withLock
        postNotification(id, entry, displayKind, shown, options)
    }

    suspend fun postFallbackNotification(id: String, entry: Entry, kind: String) {
        if (!canNotify) return
        val options = app.options.state.first()
        postNotification(id, entry, kind, floatingShown = false, options = options)
    }

    fun onPopupDismissed(id: String, kind: String) {
        if (id.isBlank()) return
        app.scope.launch {
            val options = app.options.state.first()
            val shouldClear = (kind == "test" && options.enabled("autoClearTest")) || !options.enabled("keepNotification")
            if (shouldClear) {
                notificationManager.cancel(id, 1)
            }
        }
    }

    private fun postNotification(id: String, entry: Entry, kind: String, floatingShown: Boolean, options: Options) {
        val view = PendingIntent.getActivity(
            app,
            0,
            PopupActivity.reminderIntent(app, id, kind, entry)
                .setData(Uri.Builder().scheme("daypick").authority("view").appendPath(id).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snooze = broadcast(id, "snooze")
        val details = buildString {
            append(entry.time(options["clock"], android.text.format.DateFormat.is24HourFormat(app)))
            if (entry.location.isNotBlank()) append(" · ").append(entry.location)
            append(" · ").append(remaining(Instant.now(), entry.start))
        }
        val sound = options.enabled("sound")
        val vibration = options.enabled("vibrate")
        val channel = if (floatingShown) "overlay-records" else "reminders-$sound-$vibration"
        notificationManager.createNotificationChannel(NotificationChannel(channel,
            if (floatingShown) "Floating reminder history" else "Reminders (sound $sound, vibration $vibration)",
            reminderImportance(floatingShown)).apply {
            if (!sound || floatingShown) setSound(null, null)
            enableVibration(!floatingShown && vibration)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        val delete = PendingIntent.getBroadcast(app, 0, Intent(app, DismissReminder::class.java)
            .setData(dismissUri(id)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(app, channel).setSmallIcon(R.drawable.ic_calendar)
            .setContentTitle(entry.title).setContentText(details).setStyle(Notification.BigTextStyle().bigText(details))
            .setContentIntent(view).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(if (options.enabled("private")) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(null, "Snooze", snooze).build())
            .addAction(Notification.Action.Builder(null, "View", view).build())
            .addAction(Notification.Action.Builder(null, "Dismiss", delete).build())
        if (kind == "test" && options.enabled("autoClearTest")) {
            builder.setTimeoutAfter(30_000L)
        }
        runCatching { notificationManager.notify(id, 1, builder.build()) }
    }
}

internal fun reminderDisplayKind(record: AlarmRecord, entry: Entry): String =
    if (record.kind == "event" && !entry.allDay && record.due == record.start) "start" else record.kind

private fun dismissUri(id: String) = Uri.Builder().scheme("daypick").authority("dismiss").appendPath(id).build()

class DismissReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.data?.lastPathSegment?.let { context.getSystemService(NotificationManager::class.java).cancel(it, 1) }
    }
}

