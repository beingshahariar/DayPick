package com.daypick.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate

class PopupActivity : ComponentActivity() {
    private var request by mutableStateOf(Intent())
    private var generation by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        window.setWindowAnimations(0)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.setBackgroundBlurRadius(0)
        window.attributes = window.attributes.apply {
            blurBehindRadius = 0
            dimAmount = 0f
        }
        enableEdgeToEdge()
        request = intent
        generation = savedInstanceState?.getInt("popupGeneration") ?: 0
        val app = application as DayPick
        app.refreshOnOpen()
        setContent {
            val options by app.options.state.collectAsStateWithLifecycle<Options?>(null)
            options?.let { ready ->
                DayTheme(ready) {
                    key(generation) {
                        PopupHost(app, request) { finishAndRemoveTask() }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request = intent
        generation++
        (application as DayPick).refreshOnOpen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("popupGeneration", generation)
        super.onSaveInstanceState(outState)
    }

    companion object {
        fun intent(
            context: Context,
            date: LocalDate? = null,
            entry: String? = null,
            fromTile: Boolean = false,
            openTask: Boolean = false
        ) =
            Intent(context, PopupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("date", date?.toString())
                .putExtra("entry", entry)
                .putExtra("fromTile", fromTile)
                .putExtra("openTask", openTask)

        fun reminderIntent(context: Context, alarmId: String, kind: String, entry: Entry) =
            Intent(context, PopupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("mode", "reminder")
                .putExtra("alarmId", alarmId)
                .putExtra("reminderKind", kind)
                .putExtra("entry", entry.key)
                .putExtra("entryTitle", entry.title)
                .putExtra("entryStart", entry.start.toEpochMilli())
                .putExtra("entryEnd", entry.end.toEpochMilli())
                .putExtra("entryAllDay", entry.allDay)
                .putExtra("entryLocation", entry.location)
                .putExtra("entrySource", entry.source)
                .putExtra("entryEventId", entry.eventId ?: -1L)
                .putExtra("entryOriginalStart", entry.originalStart)
                .putExtra("entryOriginalEnd", entry.originalEnd)
                .putExtra("entryCalendarAccount", entry.calendarAccount)
                .putExtra("date", entry.start.date().toString())

        fun previewReminderIntent(context: Context, kind: String, snoozeMinutes: Int): Intent {
            val now = Instant.now()
            val leadMinutes = if (kind == "snooze") snoozeMinutes.coerceAtLeast(1) else 15
            val start = now.plusSeconds(leadMinutes * 60L)
            val entry = Entry(
                key = "preview:$kind",
                title = if (kind == "snooze") "Sample · Design Review (Preview)" else "Sample · Team Sync (Preview)",
                start = start,
                end = start.plusSeconds(3600),
                allDay = false,
                location = "Sample Room · Preview",
                source = "Sample preview",
                notes = "Sample preview event. No calendar data or alarms were modified.",
                offsets = emptyList()
            )
            return reminderIntent(context, "preview:$kind", kind, entry).putExtra("preview", true)
        }
    }
}

@Composable
private fun PopupHost(app: DayPick, intent: Intent, finish: () -> Unit) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    val motion = remember { PopupMotionController() }
    val scope = rememberCoroutineScope()
    var backProgress by remember { mutableFloatStateOf(0f) }

    val fromTile = intent.getBooleanExtra("fromTile", false)
    val openTask = intent.getBooleanExtra("openTask", false)
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val windowInfo = LocalWindowInfo.current

    val requestExit: () -> Unit = {
        if (motion.phase != PopupPhase.Exiting) {
            scope.launch {
                val exitMs = Motion.duration(Motion.POPUP_EXIT_MS, options, systemReduced)
                motion.exit(exitMs, finish)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (fromTile) {
            snapshotFlow { lifecycleState }.first { it == Lifecycle.State.RESUMED }
            withTimeoutOrNull(450L) {
                snapshotFlow { windowInfo.isWindowFocused }.first { it }
            }
            withFrameNanos { }
            delay(Motion.QS_POST_COLLAPSE_DELAY_MS)
            val enterMs = Motion.duration(Motion.QS_POPUP_ENTER_MS, options, systemReduced)
            motion.enter(enterMs)
        } else {
            val enterMs = Motion.duration(Motion.POPUP_ENTER_MS, options, systemReduced)
            motion.enter(enterMs)
        }
    }

    PredictiveBackHandler {
        try {
            it.collect { event -> backProgress = event.progress }
            requestExit()
        } catch (_: CancellationException) {
            backProgress = 0f
        }
    }

    val isReminder = intent.getStringExtra("mode") == "reminder"
    val isPreview = intent.getBooleanExtra("preview", false)
    val alarmId = intent.getStringExtra("alarmId").orEmpty()
    val kind = intent.getStringExtra("reminderKind") ?: "event"
    val entryKey = intent.getStringExtra("entry")
    val initialDate = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    val mode: PopupMode = if (isReminder && entryKey != null) {
        val startMs = intent.getLongExtra("entryStart", System.currentTimeMillis())
        val endMs = intent.getLongExtra("entryEnd", startMs + 60_000L)
        val entry = Entry(
            key = entryKey,
            title = intent.getStringExtra("entryTitle") ?: "Day Pick reminder",
            start = Instant.ofEpochMilli(startMs),
            end = Instant.ofEpochMilli(endMs),
            allDay = intent.getBooleanExtra("entryAllDay", false),
            location = intent.getStringExtra("entryLocation").orEmpty(),
            source = intent.getStringExtra("entrySource").orEmpty(),
            notes = if (isPreview) "Sample preview event. No calendar data or alarms were modified." else "",
            offsets = emptyList(),
            eventId = intent.getLongExtra("entryEventId", -1L).takeIf { it >= 0 }
                ?: entryKey.takeIf { it.startsWith("calendar:") }?.split(':')?.getOrNull(1)?.toLongOrNull(),
            originalStart = intent.getLongExtra("entryOriginalStart", startMs),
            originalEnd = intent.getLongExtra("entryOriginalEnd", endMs),
            calendarAccount = intent.getStringExtra("entryCalendarAccount")
        )
        PopupMode.Reminder(
            ReminderPopupPayload(
                alarmId = alarmId,
                entry = entry,
                kind = kind,
                onSnooze = {
                    if (!isPreview) app.scope.launch { app.reminders.snooze(alarmId) }
                },
                onDismiss = {
                    if (!isPreview) app.reminders.onPopupDismissed(alarmId, kind)
                }
            )
        )
    } else {
        PopupMode.Agenda
    }

    CalendarPopup(
        app = app,
        mode = mode,
        initialDate = initialDate,
        focusEntryKey = entryKey,
        motion = motion,
        backProgress = backProgress,
        showScrim = true,
        initialTaskEditor = openTask,
        onRequestClose = requestExit
    )
}
