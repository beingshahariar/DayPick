package com.daypick.app

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.provider.Settings
import android.util.AttributeSet
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import kotlinx.coroutines.*

object Motion {
    fun duration(base: Int, options: Options): Int =
        if (options.enabled("reduced")) 0 else base * 100 / options.number("speed")
}

class ReminderOverlay(private val app: DayPick) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var current: View? = null
    private var currentManager: WindowManager? = null
    private var timeout: Job? = null
    private var screenReceiverRegistered = false
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) remove()
        }
    }

    fun show(title: String, detail: String, options: Options, snooze: () -> Unit, view: () -> Unit): Boolean {
        if (current != null || !Settings.canDrawOverlays(app) ||
            !app.getSystemService(PowerManager::class.java).isInteractive ||
            app.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return false
        return try {
            attach(title, detail, options, snooze, view)
        } catch (_: RuntimeException) {
            remove()
            false
        }
    }

    private fun attach(title: String, detail: String, options: Options, snooze: () -> Unit, view: () -> Unit): Boolean {
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val window = app.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val manager = window.getSystemService(WindowManager::class.java)
        val theme = ContextThemeWrapper(window, android.R.style.Theme_Material)
        val density = window.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val panelColor = window.getColor(android.R.color.system_neutral1_800)
        val accent = window.getColor(android.R.color.system_accent1_200)
        val top = options["position"] != "Bottom"
        val offset = dp(if (top) -180 else 180).toFloat()
        var entered = false
        var touched = false
        var exiting = false
        val content = OverlayPanel(theme).apply {
            topPosition = top
            swipeEnabled = options.enabled("swipe")
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(panelColor)
                cornerRadius = dp(options.number("corner")).toFloat()
            }
            addView(TextView(theme).apply {
                text = title
                textSize = 18f
                setTextColor(Color.WHITE)
                maxLines = 3
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            addView(TextView(theme).apply {
                text = detail
                textSize = 14f
                setTextColor(accent)
            })
        }
        fun exit() {
            if (exiting || current !== content) return
            exiting = true
            timeout?.cancel()
            content.animate().cancel()
            content.animate().translationY(offset).alpha(0f)
                .setDuration(Motion.duration(200, options).toLong())
                .withEndAction { if (current === content) remove() }.start()
        }
        fun restartTimer() {
            timeout?.cancel()
            val state = PopupIdle(entered, current === content, touched || exiting, true, options["alert"])
            timeout = scope.launch { dismissWhenIdle(state, ::exit) }
        }
        content.touchChanged = { touched = it; restartTimer() }
        content.swiped = ::exit
        val actions = LinearLayout(theme).apply {
            listOf("Snooze" to snooze, "View" to view, "Dismiss" to {}).forEach { (label, action) ->
                addView(Button(theme, null, android.R.attr.borderlessButtonStyle).apply {
                    text = label
                    isAllCaps = false
                    setTextColor(accent)
                    minHeight = dp(48)
                    setOnClickListener {
                        runCatching(action).onSuccess { exit() }.onFailure {
                            Toast.makeText(app, "Open this reminder from Android notifications", Toast.LENGTH_SHORT).show()
                        }
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        content.addView(actions)
        val metrics = manager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val width = (metrics.bounds.width() - insets.left - insets.right - dp(32)).coerceIn(1, dp(560))
        val params = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SECURE, PixelFormat.TRANSLUCENT).apply {
            gravity = (if (top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setFitInsetsIgnoringVisibility(true)
            y = dp(12)
            setTitle("Day Pick reminder")
        }
        content.translationY = offset
        content.alpha = 0f
        manager.addView(content, params)
        current = content
        currentManager = manager
        app.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        screenReceiverRegistered = true
        content.animate().translationY(0f).alpha(1f).setInterpolator(DecelerateInterpolator())
            .setDuration(Motion.duration(250, options).toLong()).withEndAction {
                entered = true
                restartTimer()
            }.start()
        return true
    }

    private fun remove() {
        timeout?.cancel()
        timeout = null
        val view = current ?: return
        val manager = currentManager
        current = null
        currentManager = null
        if (screenReceiverRegistered) {
            app.unregisterReceiver(screenOff)
            screenReceiverRegistered = false
        }
        view.animate().cancel()
        runCatching { manager?.removeViewImmediate(view) }
    }
}

private class OverlayPanel(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    var topPosition = true
    var swipeEnabled = true
    var touchChanged: (Boolean) -> Unit = {}
    var swiped: () -> Unit = {}
    private var x = 0f
    private var y = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = event.x
                y = event.y
                touchChanged(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchChanged(false)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        swipeEnabled && event.actionMasked == MotionEvent.ACTION_MOVE &&
            overlayDismissGesture(topPosition, event.x - x, event.y - y, slop.toFloat())

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val dx = event.x - x
            val dy = event.y - y
            if (swipeEnabled && overlayDismissGesture(topPosition, dx, dy, slop.toFloat())) swiped()
            else if (kotlin.math.abs(dx) < slop && kotlin.math.abs(dy) < slop) performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

internal fun overlayDismissGesture(top: Boolean, dx: Float, dy: Float, threshold: Float): Boolean {
    val outward = if (top) -dy else dy
    return outward > threshold && outward > kotlin.math.abs(dx)
}
