package com.daypick.app

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReminderOverlay(private val app: DayPick) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var currentView: ComposeView? = null
    private var currentManager: WindowManager? = null
    private var currentLifecycle: OverlayLifecycleOwner? = null
    private val queue = ArrayDeque<ReminderPopupPayload>()
    private var screenReceiverRegistered = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                queue.clear()
                removeImmediate()
            }
        }
    }

    fun show(payload: ReminderPopupPayload): Boolean {
        if (!Settings.canDrawOverlays(app) ||
            !app.getSystemService(PowerManager::class.java).isInteractive ||
            app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) {
            return false
        }
        if (currentView != null) {
            if (queue.none { it.alarmId == payload.alarmId }) {
                queue.addLast(payload)
            }
            return true
        }
        return try {
            attach(payload)
        } catch (_: RuntimeException) {
            removeImmediate()
            false
        }
    }

    private fun attach(payload: ReminderPopupPayload): Boolean {
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val windowContext = app.createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val manager = windowContext.getSystemService(WindowManager::class.java)
        val lifecycleOwner = OverlayLifecycleOwner().apply { onCreate() }

        val composeView = ComposeView(windowContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setContent {
                val optionsState = app.options.state.collectAsStateWithLifecycle(initialValue = null)
                val ready = optionsState.value
                if (ready != null) {
                    val context = LocalContext.current
                    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
                    val motion = remember(payload.alarmId) { PopupMotionController() }
                    val uiScope = rememberCoroutineScope()

                    val requestExit: () -> Unit = {
                        if (motion.phase != PopupPhase.Exiting) {
                            uiScope.launch {
                                val exitMs = Motion.duration(Motion.POPUP_EXIT_MS, ready, systemReduced)
                                motion.exit(exitMs) {
                                    removeAndShowNext()
                                }
                            }
                        }
                    }

                    androidx.compose.runtime.LaunchedEffect(payload.alarmId) {
                        androidx.compose.runtime.withFrameNanos { }
                        val enterMs = Motion.duration(Motion.POPUP_ENTER_MS, ready, systemReduced)
                        motion.enter(enterMs)
                    }

                    DayTheme(ready) {
                        CalendarPopup(
                            app = app,
                            mode = PopupMode.Reminder(payload),
                            initialDate = payload.entry.start.date(),
                            focusEntryKey = payload.entry.key,
                            motion = motion,
                            showScrim = false,
                            onRequestClose = requestExit
                        )
                    }
                }
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            dimAmount = 0f
            blurBehindRadius = 0
            windowAnimations = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            fitInsetsSides = 0
            setTitle("Day Pick reminder")
        }

        windowContext.setTheme(R.style.Theme_DayPick_Popup)
        composeView.foreground = ColorDrawable(Color.TRANSPARENT)
        manager.addView(composeView, params)
        lifecycleOwner.onResume()

        currentView = composeView
        currentManager = manager
        currentLifecycle = lifecycleOwner
        if (!screenReceiverRegistered) {
            app.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
        return true
    }

    private fun removeAndShowNext() {
        removeImmediate()
        val next = queue.removeFirstOrNull() ?: return
        scope.launch {
            if (!show(next)) {
                app.reminders.postFallbackNotification(next.alarmId, next.entry, next.kind)
            }
        }
    }

    private fun removeImmediate() {
        val view = currentView ?: return
        val manager = currentManager
        val owner = currentLifecycle
        currentView = null
        currentManager = null
        currentLifecycle = null
        if (screenReceiverRegistered) {
            runCatching { app.unregisterReceiver(screenOff) }
            screenReceiverRegistered = false
        }
        owner?.onDestroy()
        runCatching { manager?.removeViewImmediate(view) }
    }
}

private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    fun onCreate() {
        savedStateController.performRestore(Bundle())
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    }

    fun onResume() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        viewModelStore.clear()
    }
}
