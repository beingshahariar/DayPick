package com.daypick.app

import android.Manifest
import android.app.StatusBarManager
import android.content.*
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

@Composable
fun rememberCalendarRevision(app: DayPick): Int {
    var version by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(app, lifecycle) {
        val resume = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) version++ }
        val watch = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { version++ }
        }
        lifecycle.addObserver(resume)
        val subscribed = runCatching {
            app.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, watch)
        }.isSuccess
        onDispose {
            lifecycle.removeObserver(resume)
            if (subscribed) app.contentResolver.unregisterContentObserver(watch)
        }
    }
    return version
}

private enum class SettingsPage(val label: String, val summary: String, val symbol: String) {
    APPEARANCE("Appearance", "Theme, palettes, corners and typography", "◐"),
    CALENDARS("Calendar sources", "Permissions and synced calendars", "▦"),
    NOTIFICATIONS("Notifications", "Delivery, snooze, privacy and tests", "◔"),
    POPUP("Popup behavior", "Duration, gestures and motion", "▤"),
    SHORTCUTS("Shortcuts", "Quick Settings and schedule preview", "↗"),
    PRIVACY("Privacy", "On-device storage and permissions", "◇"),
    BACKUP("Backup", "Export and restore local tasks and routines", "⇄"),
    DIAGNOSTICS("Diagnostics", "Check reminder delivery and setup", "⌁"),
    ABOUT("About", "Day Pick 1.0.0", "i")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: DayPick, initialCalendars: Boolean = false, set: (String, String) -> Unit) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(if (initialCalendars) SettingsPage.CALENDARS else null) }
    var updated by remember { mutableIntStateOf(0) }
    val resumed = rememberCalendarRevision(app)
    var calendars by remember { mutableStateOf(emptyList<CalendarSource>()) }
    var result by remember { mutableStateOf<String?>(null) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        updated++
        app.refresh()
    }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        updated++
        app.refresh()
    }
    fun system(action: String, data: Uri? = "package:${app.packageName}".toUri()) {
        runCatching { context.startActivity(Intent(action, data)) }
            .onFailure { result = "This Android settings page is unavailable." }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            result = runCatching { exportPlans(app, uri) }.fold({ "Exported $it items." }, { "Could not write the backup." })
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importUri = it }
    LaunchedEffect(resumed, updated) { calendars = app.calendar.sources() }
    val access = remember(resumed, updated) {
        listOf(app.calendar.granted, app.reminders.canNotify, app.reminders.exact, Settings.canDrawOverlays(app))
    }
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    BackHandler(page != null) { page = null }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val selected = page
        if (selected != null) {
            TextButton(onClick = { page = null }) { Text("‹ Settings") }
            Text(selected.label, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
        }
        when (selected) {
            null -> {
                for (category in SettingsPage.entries) SettingCard(category.label, category.summary, category.symbol) { page = category }
            }
            SettingsPage.APPEARANCE -> {
                Choice("Theme", "theme", listOf("System", "Light", "Dark"), set)
                Toggle("AMOLED black", "Use pure black surfaces in dark mode", "black", set)
                Toggle("Dynamic color", "Match the device wallpaper", "dynamic", set)
                var input by remember(options["seed"]) { mutableStateOf(options["seed"]) }
                val valid = input.length == 6 && input.toIntOrNull(16) != null
                OutlinedTextField(input, { input = it.take(6).uppercase() }, label = { Text("Custom seed · hex RGB") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), isError = !valid)
                FilledTonalButton(enabled = valid, onClick = { set("seed", input); set("dynamic", "false") }) { Text("Apply seed color") }
                Text("Color style", style = MaterialTheme.typography.titleMedium)
                val systemSeed = context.getColor(android.R.color.system_accent1_500)
                val seed = if (options.enabled("dynamic")) systemSeed else ("FF" + options["seed"]).toLong(16).toInt()
                for (row in Palettes.chunked(3)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (palette in row) {
                            val preview = remember(seed, palette) { colors(seed, palette, true) }
                            FilterChip(selected = palette == options["palette"], onClick = { set("palette", palette) },
                                label = { Text(palette) }, leadingIcon = {
                                    Box(Modifier.size(14.dp).background(preview.primary, CircleShape))
                                })
                        }
                    }
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Appearance preview", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
                }
                Choice("Corner radius", "corner", listOf("12", "24", "32"), set, { "$it dp" })
                Choice("Icon style", "icons", listOf("Filled", "Outlined", "Rounded"), set)
                Choice("Text size", "font", listOf("90", "100", "115", "130"), set, { "$it%" })
                Choice("Time format", "clock", listOf("System", "12-hour", "24-hour"), set)
                Toggle("Haptic feedback", "Vibrate lightly when changing the selected date", "haptic", set)
            }
            SettingsPage.CALENDARS -> {
                SettingCard("Calendar access", if (access[0]) "Allowed · manage in Android settings"
                    else "Read events and reminders synced to this device", "▦") {
                    if (access[0]) system(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                }
                if (!access[0]) TextButton(onClick = { system(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) {
                    Text("Open Android app settings")
                }
                if (access[0] && calendars.isEmpty()) EmptyAgenda("This device has no synced calendars.")
                for (calendar in calendars) {
                    val key = "calendar.${calendar.id}"
                    SwitchCard(calendar.name.ifBlank { "Calendar" }, calendar.account, options.calendar(calendar.id)) {
                        set(key, it.toString())
                    }
                }
                Text("Day Pick reads Google Calendar events already synced to Android. Google Tasks uses a separate service. Tasks you create here are stored locally.")
            }
            SettingsPage.NOTIFICATIONS -> {
                SettingCard("Notification access", if (access[1]) "Allowed" else "Allow Day Pick to post reminders", "◔") {
                    if (access[1]) context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
                    else notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
                }) { Text("Open Android notification settings") }
                SettingCard("Exact alarms", if (access[2]) "Allowed" else "Android may delay reminders with inexact delivery", "◷") {
                    system(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                }
                SwitchCard("Floating reminders", if (access[3]) "Overlay access allowed" else "Requires permission to display over other apps",
                    options.enabled("overlay")) {
                    set("overlay", it.toString())
                    if (it && !access[3]) system(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                }
                if (options.enabled("overlay")) TextButton(onClick = { system(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }) {
                    Text("Manage overlay access")
                }
                Choice("Floating reminder position", "position", listOf("Top", "Bottom"), set)
                Choice("Floating reminder duration", "alert", listOf("3", "4", "5", "10", "15", "30"), set, { "$it s" })
                Choice("Snooze", "snooze", listOf("5", "10", "15", "30"), set, { "$it min" })
                Toggle("Reminder sound", "Uses the selected Android notification channel", "sound", set)
                Toggle("Vibration", "Uses Android notification channel settings", "vibrate", set)
                Toggle("Lock-screen privacy", "Hide event details on secure lock screens", "private", set)
                Text("Android controls heads-up display and Do Not Disturb. To avoid duplicate alerts from two apps, adjust notification settings in your other calendar app.")
                Button(onClick = {
                    scope.launch {
                        app.reminders.test(0)
                        if (!access[1] && !(options.enabled("overlay") && access[3])) {
                            result = "Allow notifications or floating overlays to see the test reminder."
                        }
                    }
                }) { Text("Test Reminder Now") }
                Text("Schedule Test Reminder", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 30, 60).forEach { seconds ->
                        FilledTonalButton(onClick = {
                            scope.launch {
                                app.reminders.test(seconds)
                                result = if (app.reminders.exact) "Test reminder scheduled in $seconds seconds."
                                    else "Test requested for $seconds seconds from now. Android may delay inexact alarms."
                            }
                        }) { Text("$seconds s") }
                    }
                }
            }
            SettingsPage.POPUP -> {
                Toggle("Auto-dismiss", "Restart the countdown after interaction", "auto", set)
                Choice("Popup duration", "popup", listOf("3", "4", "5", "10", "15", "30", "Manual"), set,
                    { if (it == "Manual") it else "$it s" })
                Toggle("Swipe to dismiss", "Drag down on the handle to close the collapsed sheet", "swipe", set)
                Toggle("Tap outside to dismiss", "Close when touching the area above the sheet", "outside", set)
                Toggle("Reduced motion", "Open and close without timed movement", "reduced", set)
                Choice("Animation speed", "speed", listOf("75", "100", "125", "150"), set, { "$it%" })
                Button(onClick = { context.startActivity(PopupActivity.intent(context)) }) { Text("Preview calendar popup") }
            }
            SettingsPage.SHORTCUTS -> {
                Button(onClick = {
                    runCatching {
                        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(context, ScheduleTile::class.java), "Day Pick",
                            Icon.createWithResource(context, R.drawable.ic_calendar), context.mainExecutor) { status ->
                            result = when (status) {
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Day Pick was added."
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Day Pick is already in Quick Settings."
                                else -> "Edit Quick Settings and drag Day Pick into the active tiles."
                            }
                        }
                    }.onFailure { result = "Edit Quick Settings and drag Day Pick into the active tiles." }
                }) { Text("Add Quick Settings Tile") }
                Text("To add it manually, expand Quick Settings, choose Edit, and drag Day Pick into the active tiles.")
                FilledTonalButton(onClick = { context.startActivity(PopupActivity.intent(context)) }) { Text("Open calendar popup") }
            }
            SettingsPage.PRIVACY -> {
                Text("Day Pick keeps your calendar and task information on this device. Calendar data comes from Android’s local Calendar Provider. Backups contain local tasks and routines, including their notes.")
                OutlinedButton(onClick = { system(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) { Text("Manage Android permissions") }
            }
            SettingsPage.BACKUP -> {
                Text("Choose where to save a JSON file. Restore adds the items from the file to your current schedule.")
                Button(onClick = { export.launch("day-pick-backup.json") }) { Text("Export backup") }
                FilledTonalButton(onClick = { import.launch(arrayOf("application/json", "text/plain")) }) { Text("Restore backup") }
            }
            SettingsPage.DIAGNOSTICS -> {
                listOf("Calendar access", "Notifications", "Exact alarms", "Floating overlay access")
                    .zip(access).forEach { (label, allowed) ->
                        SettingCard(label, if (allowed) "Allowed" else "Unavailable", if (allowed) "✓" else "–") {
                            page = if (label.startsWith("Calendar")) SettingsPage.CALENDARS else SettingsPage.NOTIFICATIONS
                        }
                    }
                Button(onClick = {
                    app.refresh()
                    updated++
                    result = "Reconciliation requested."
                }) { Text("Refresh reminder schedules") }
                Text("A force-stop pauses reminders until you open Day Pick again. Android can delay inexact alarms during idle or Battery Saver.")
            }
            SettingsPage.ABOUT -> {
                Text("Day Pick 1.0.0", style = MaterialTheme.typography.titleLarge)
                Text("A local schedule for Android 16 and newer.")
                Text("Calendar events, local tasks, recurring routines and quick access from the Android notification shade.")
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Designed & Developed by Shahariar Shakib", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/beingshahariar".toUri()))
                    }.onFailure {
                        result = "No browser app is available to open GitHub."
                    }
                }) { Text("GitHub · https://github.com/beingshahariar") }
            }
        }
    }
    result?.let { message ->
        AlertDialog(onDismissRequest = { result = null }, title = { Text("Day Pick") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { result = null }) { Text("Done") } })
    }
    importUri?.let { uri ->
        AlertDialog(onDismissRequest = { importUri = null }, title = { Text("Restore local items?") },
            text = { Text("The backup will be validated before tasks and routines are added.") },
            confirmButton = { Button(onClick = {
                importUri = null
                scope.launch {
                    result = runCatching { restorePlans(app, uri) }.fold({ "Restored $it items." },
                        { "This file could not be read as a valid Day Pick backup." })
                    app.refresh()
                }
            }) { Text("Restore") } }, dismissButton = {
                TextButton(onClick = { importUri = null }) { Text("Cancel") }
            })
    }
}

@Composable
private fun SettingCard(title: String, subtitle: String, symbol: String, action: () -> Unit) {
    Surface(onClick = action, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Text(symbol, style = MaterialTheme.typography.titleLarge)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›")
        }
    }
}

@Composable
private fun SwitchCard(title: String, summary: String, checked: Boolean, change: (Boolean) -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodyMedium)
            }
            Switch(checked, change, modifier = Modifier.semantics { contentDescription = title })
        }
    }
}

@Composable
private fun Toggle(title: String, summary: String, key: String, set: (String, String) -> Unit) =
    SwitchCard(title, summary, LocalOptions.current.enabled(key)) { set(key, it.toString()) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, key: String, values: List<String>, set: (String, String) -> Unit,
    label: (String) -> String = { it }) {
    val selected = LocalOptions.current[key]
    Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (value in values) FilterChip(value == selected, { set(key, value) }, label = { Text(label(value)) })
    }
}

