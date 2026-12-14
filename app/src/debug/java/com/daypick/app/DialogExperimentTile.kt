package com.daypick.app

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*

/** Debug-only A/B tile for examining the SystemUI collapse and window background. */
class DialogExperimentTile : TileService() {
    private var activeDialog: Dialog? = null

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val open = Runnable { showPopupDialog() }
        if (isLocked) unlockAndRun(open) else open.run()
    }

    override fun startActivity(intent: Intent) {
        super.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun showPopupDialog() {
        activeDialog?.dismiss()
        val app = application as DayPick
        app.refreshOnOpen()

        val dialog = ComponentDialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val window = dialog.window
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setWindowAnimations(0)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            setBackgroundBlurRadius(0)
            attributes = attributes.apply {
                width = WindowManager.LayoutParams.MATCH_PARENT
                height = WindowManager.LayoutParams.MATCH_PARENT
                blurBehindRadius = 0
                dimAmount = 0f
            }
            WindowCompat.setDecorFitsSystemWindows(this, false)
        }

        val composeView = ComposeView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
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
                            onRequestClose = requestExit
                        )
                    }
                }
            }
        }

        dialog.setContentView(composeView)
        dialog.setOnDismissListener {
            if (activeDialog === dialog) activeDialog = null
        }
        activeDialog = dialog
        runCatching { showDialog(dialog) }.onFailure {
            dialog.dismiss()
            android.util.Log.e("DayPickTileExperiment", "Unable to show the tile dialog", it)
        }
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        super.onDestroy()
    }
}
