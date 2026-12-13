package com.daypick.app

import kotlinx.coroutines.delay

internal data class PopupIdle(
    val entered: Boolean,
    val foreground: Boolean,
    val paused: Boolean,
    val enabled: Boolean,
    val duration: String
) {
    val millis: Long? get() = if (entered && foreground && !paused && enabled) {
        duration.toLongOrNull()?.takeIf { it in setOf(3L, 4L, 5L, 10L, 15L, 30L) }?.times(1000)
    } else null
}

internal suspend fun dismissWhenIdle(state: PopupIdle, dismiss: () -> Unit) {
    val millis = state.millis ?: return
    delay(millis)
    dismiss()
}
