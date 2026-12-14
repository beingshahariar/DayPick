package com.daypick.app

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MotionProfile(val label: String, val scale: Float) {
    SMOOTH("Smooth", 1.0f),
    FAST("Fast", 0.68f),
    RELAXED("Relaxed", 1.32f),
    REDUCED("Reduced Motion", 0.0f);

    companion object {
        fun from(value: String): MotionProfile =
            entries.firstOrNull { it.label.equals(value, ignoreCase = true) } ?: SMOOTH
    }
}

object Motion {
    const val NAV_FORWARD_MS = 350
    const val NAV_BACK_MS = 350
    const val SETTINGS_OPEN_MS = 350
    const val POPUP_ENTER_MS = 550
    const val QS_POST_COLLAPSE_DELAY_MS = 400L
    const val QS_POPUP_ENTER_MS = 650
    const val POPUP_EXIT_MS = 450
    const val POPUP_SWIPE_RETURN_MS = 400
    const val DATE_SWITCH_MS = 350
    const val MONTH_SWITCH_MS = 350
    const val EVENT_SWITCH_MS = 260
    const val CARD_EXPAND_MS = 280
    const val DIALOG_ENTER_MS = 240
    const val DIALOG_EXIT_MS = 200
    const val SELECTION_MS = 220
    const val BUTTON_FEEDBACK_MS = 100
    const val THEME_TRANSITION_MS = 320

    val EnterEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val ExitEasing = FastOutSlowInEasing

    fun isSystemReduced(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    fun duration(baseMs: Int, options: Options, systemReduced: Boolean = false): Int {
        if (systemReduced || options.enabled("reduced")) return 0
        val profile = MotionProfile.from(options["motionProfile"])
        if (profile == MotionProfile.REDUCED) return 0
        val legacySpeed = options.number("speed").coerceIn(50, 200)
        val scaled = baseMs * profile.scale * (100f / legacySpeed)
        return scaled.toInt().coerceAtLeast(if (baseMs == 0) 0 else 1)
    }
}

enum class PopupPhase {
    Hidden,
    Entering,
    Visible,
    Exiting
}

@Stable
class PopupMotionController {
    val offsetFraction = Animatable(1f)
    var dragOffsetPx by mutableFloatStateOf(0f)
        private set
    var phase by mutableStateOf(PopupPhase.Hidden)
        private set
    var isDragging by mutableStateOf(false)
        private set

    private val mutex = Mutex()

    suspend fun enter(durationMs: Int) = mutex.withLock {
        if (phase == PopupPhase.Exiting) return@withLock
        dragOffsetPx = 0f
        phase = PopupPhase.Entering
        try {
            if (durationMs <= 0) {
                offsetFraction.snapTo(0f)
            } else {
                offsetFraction.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = durationMs, easing = Motion.EnterEasing)
                )
            }
            phase = PopupPhase.Visible
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }

    fun startDrag() {
        if (phase == PopupPhase.Visible) {
            isDragging = true
        }
    }

    fun updateDrag(deltaPx: Float, maxPx: Float) {
        if (phase != PopupPhase.Visible) return
        dragOffsetPx = (dragOffsetPx + deltaPx).coerceIn(0f, maxPx)
    }

    suspend fun returnFromDrag(sheetHeightPx: Float, durationMs: Int) = mutex.withLock {
        isDragging = false
        if (phase != PopupPhase.Visible) {
            dragOffsetPx = 0f
            return@withLock
        }
        val currentFraction = if (sheetHeightPx > 1f) (dragOffsetPx / sheetHeightPx).coerceIn(0f, 1f) else 0f
        offsetFraction.snapTo(currentFraction)
        dragOffsetPx = 0f
        if (durationMs <= 0) {
            offsetFraction.snapTo(0f)
        } else {
            offsetFraction.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = durationMs, easing = Motion.EnterEasing)
            )
        }
    }

    suspend fun exit(durationMs: Int, onHidden: () -> Unit) = mutex.withLock {
        isDragging = false
        if (phase == PopupPhase.Hidden) {
            dragOffsetPx = 0f
            onHidden()
            return@withLock
        }
        phase = PopupPhase.Exiting
        dragOffsetPx = 0f
        try {
            if (durationMs <= 0) {
                offsetFraction.snapTo(1f)
            } else {
                offsetFraction.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = Motion.ExitEasing)
                )
            }
            phase = PopupPhase.Hidden
            onHidden()
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }

    suspend fun exitFromDrag(sheetHeightPx: Float, durationMs: Int, onHidden: () -> Unit) = mutex.withLock {
        isDragging = false
        if (phase == PopupPhase.Hidden) {
            dragOffsetPx = 0f
            onHidden()
            return@withLock
        }
        val startFraction = if (sheetHeightPx > 1f) (dragOffsetPx / sheetHeightPx).coerceIn(0f, 1f) else 0f
        offsetFraction.snapTo(startFraction)
        dragOffsetPx = 0f
        phase = PopupPhase.Exiting
        try {
            if (durationMs <= 0) {
                offsetFraction.snapTo(1f)
            } else {
                offsetFraction.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = Motion.ExitEasing)
                )
            }
            phase = PopupPhase.Hidden
            onHidden()
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }
}
