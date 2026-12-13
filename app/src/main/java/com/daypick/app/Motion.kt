package com.daypick.app

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
    const val NAV_FORWARD_MS = 280
    const val NAV_BACK_MS = 240
    const val SETTINGS_OPEN_MS = 300
    const val POPUP_ENTER_MS = 350
    const val POPUP_EXIT_MS = 280
    const val DATE_SWITCH_MS = 260
    const val MONTH_SWITCH_MS = 300
    const val EVENT_SWITCH_MS = 220
    const val CARD_EXPAND_MS = 250
    const val DIALOG_ENTER_MS = 220
    const val DIALOG_EXIT_MS = 180
    const val SELECTION_MS = 200
    const val BUTTON_FEEDBACK_MS = 100
    const val THEME_TRANSITION_MS = 300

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
    var phase by mutableStateOf(PopupPhase.Hidden)
        private set

    private val mutex = Mutex()

    val isVisibleOrEntering: Boolean
        get() = phase == PopupPhase.Entering || phase == PopupPhase.Visible

    suspend fun enter(durationMs: Int) = mutex.withLock {
        if (phase == PopupPhase.Exiting) return@withLock
        phase = PopupPhase.Entering
        try {
            if (durationMs <= 0) {
                offsetFraction.snapTo(0f)
            } else {
                offsetFraction.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
                )
            }
            phase = PopupPhase.Visible
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }

    suspend fun exit(durationMs: Int, onHidden: () -> Unit) = mutex.withLock {
        if (phase == PopupPhase.Hidden) {
            onHidden()
            return@withLock
        }
        phase = PopupPhase.Exiting
        try {
            if (durationMs <= 0) {
                offsetFraction.snapTo(1f)
            } else {
                offsetFraction.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = durationMs, easing = FastOutLinearInEasing)
                )
            }
            phase = PopupPhase.Hidden
            onHidden()
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }
}
