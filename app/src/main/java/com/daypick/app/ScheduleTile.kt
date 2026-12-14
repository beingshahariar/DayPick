package com.daypick.app

import android.app.Dialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.BackHandler
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class ScheduleTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null
    private var watching = false
    private companion object {
        // SystemUI can unbind the service while its dialog is still visible.
        var activeDialog: WeakReference<Dialog>? = null
    }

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
        val open = Runnable { showPopupDialog() }
        if (isLocked) unlockAndRun(open) else open.run()
    }

    private fun showPopupDialog() {
        activeDialog?.get()?.dismiss()
        val app = application as DayPick
        app.refreshOnOpen()

        val viewModelStore = ViewModelStore()
        val storeOwner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = viewModelStore
        }
        val dialog = ComponentDialog(this, R.style.Theme_DayPick_Popup)
        val window = dialog.window
        window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            decorView.setBackgroundColor(Color.TRANSPARENT)
            clearFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND or
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
            )
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            isStatusBarContrastEnforced = false
            isNavigationBarContrastEnforced = false
            setBackgroundBlurRadius(0)
            attributes = attributes.apply {
                width = WindowManager.LayoutParams.MATCH_PARENT
                height = WindowManager.LayoutParams.MATCH_PARENT
                blurBehindRadius = 0
                dimAmount = 0f
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
                fitInsetsSides = 0
            }
            WindowCompat.setDecorFitsSystemWindows(this, false)
            decorView.setViewTreeLifecycleOwner(dialog)
            decorView.setViewTreeSavedStateRegistryOwner(dialog)
            decorView.setViewTreeViewModelStoreOwner(storeOwner)
            decorView.setViewTreeOnBackPressedDispatcherOwner(dialog)
        }

        var onBackRequested: (() -> Unit)? = null
        dialog.onBackPressedDispatcher.addCallback(dialog, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                onBackRequested?.invoke() ?: dialog.dismiss()
            }
        })

        val composeView = ComposeView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(dialog)
            setViewTreeSavedStateRegistryOwner(dialog)
            setViewTreeViewModelStoreOwner(storeOwner)
            setViewTreeOnBackPressedDispatcherOwner(dialog)
            setContent {
                val options by app.options.state.collectAsStateWithLifecycle<Options?>(null)
                options?.let { ready ->
                    val context = LocalContext.current
                    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
                    val motion = remember { PopupMotionController() }
                    val uiScope = rememberCoroutineScope()

                    val requestExit: ((() -> Unit)?) -> Unit = { afterExit ->
                        val exitMs = Motion.duration(Motion.POPUP_EXIT_MS, ready, systemReduced)
                        motion.requestExit(uiScope, exitMs) {
                            afterExit?.invoke()
                            dialog.dismiss()
                        }
                    }
                    SideEffect { onBackRequested = { requestExit(null) } }

                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        delay(Motion.QS_POST_COLLAPSE_DELAY_MS)
                        val enterMs = Motion.duration(Motion.QS_POPUP_ENTER_MS, ready, systemReduced)
                        motion.enter(enterMs)
                    }

                    BackHandler { requestExit(null) }

                    DayTheme(ready) {
                        CalendarPopup(
                            app = app,
                            mode = PopupMode.Agenda,
                            initialDate = null,
                            focusEntryKey = null,
                            motion = motion,
                            showScrim = true,
                            onOpenTaskEditor = { date ->
                                dialog.dismiss()
                                startActivity(PopupActivity.intent(this@ScheduleTile, date = date, openTask = true))
                            },
                            onRequestClose = requestExit
                        )
                    }
                }
            }
        }

        dialog.setContentView(composeView)
        dialog.setOnDismissListener {
            viewModelStore.clear()
            if (activeDialog?.get() === dialog) activeDialog = null
        }
        activeDialog = WeakReference(dialog)
        runCatching { showDialog(dialog) }.onFailure {
            dialog.dismiss()
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    0,
                    PopupActivity.intent(this, fromTile = true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
    }

    override fun onDestroy() {
        stopWatching()
        scope.cancel()
        super.onDestroy()
    }
}
