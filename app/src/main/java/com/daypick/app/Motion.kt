package com.daypick.app

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    var offsetFraction by mutableFloatStateOf(1f)
        private set
    var phase by mutableStateOf(PopupPhase.Hidden)
        private set
    var isDragging by mutableStateOf(false)
        private set

    private val mutex = Mutex()
    private var settling: Job? = null
    private var exitRequested = false

    suspend fun enter(durationMs: Int) = mutex.withLock {
        if (exitRequested) return@withLock
        phase = PopupPhase.Entering
        animateOffset(0f, durationMs, Motion.EnterEasing)
        phase = PopupPhase.Visible
    }

    fun startDrag() {
        if (exitRequested || phase != PopupPhase.Visible) return
        settling?.cancel()
        isDragging = true
    }

    fun dragBy(deltaPx: Float, sheetHeightPx: Float): Float {
        if (!isDragging || phase != PopupPhase.Visible) return 0f
        val consumed = deltaPx.coerceIn(-offsetFraction * sheetHeightPx, (1f - offsetFraction) * sheetHeightPx)
        offsetFraction = (offsetFraction + consumed / sheetHeightPx).coerceIn(0f, 1f)
        return consumed
    }

    fun returnFromDrag(scope: CoroutineScope, durationMs: Int) {
        if (!isDragging) return
        isDragging = false
        settling = scope.launch { animateOffset(0f, durationMs, Motion.EnterEasing) }
    }

    fun resetDrag() {
        if (phase != PopupPhase.Visible) return
        settling?.cancel()
        isDragging = false
        offsetFraction = 0f
    }

    fun requestExit(scope: CoroutineScope, durationMs: Int, onHidden: () -> Unit) {
        if (exitRequested) return
        exitRequested = true
        scope.launch {
            mutex.withLock {
                settling?.cancel()
                isDragging = false
                phase = PopupPhase.Exiting
                animateOffset(1f, durationMs, Motion.ExitEasing)
                phase = PopupPhase.Hidden
                onHidden()
            }
        }
    }

    private suspend fun animateOffset(target: Float, durationMs: Int, easing: Easing) {
        if (durationMs <= 0 || offsetFraction == target) {
            offsetFraction = target
        } else {
            AnimationState(offsetFraction).animateTo(target, tween(durationMs, easing = easing)) {
                offsetFraction = value
            }
        }
    }
}
