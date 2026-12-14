package com.daypick.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DayPick
        val model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = DashboardModel(app) as T
        })[DashboardModel::class.java]
        setContent {
            val options by model.options.collectAsStateWithLifecycle()
            DayTheme(options) {
                Dashboard(app, model, intent.action == "android.service.quicksettings.action.QS_TILE_PREFERENCES")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as DayPick).refreshOnOpen()
    }
}

class DashboardModel(private val app: DayPick) : ViewModel() {
    val options = app.options.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Options())
    val plans = app.storage.observePlans().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun save(plan: Plan) = viewModelScope.launch { app.storage.save(plan); app.refresh() }
    fun remove(plan: Plan) = viewModelScope.launch { app.storage.remove(plan); app.refresh() }
    fun option(key: String, value: String) = viewModelScope.launch {
        app.options.set(key, value)
        if (key.startsWith("calendar.") || key in setOf("followCalendar", "advance5", "atStart")) {
            app.refresh()
        }
    }
}

private enum class Screen(val title: String) {
    TODAY("Today"), CALENDAR("Calendar"), TASKS("Tasks"), ROUTINE("Routine"), SETTINGS("Settings");

    fun icon(style: String): ImageVector = when (this) {
        TODAY -> when (style) { "Filled" -> Icons.Filled.Home; "Outlined" -> Icons.Outlined.Home; else -> Icons.Rounded.Home }
        CALENDAR -> when (style) { "Filled" -> Icons.Filled.DateRange; "Outlined" -> Icons.Outlined.DateRange; else -> Icons.Rounded.DateRange }
        TASKS -> when (style) { "Filled" -> Icons.Filled.CheckCircle; "Outlined" -> Icons.Outlined.CheckCircle; else -> Icons.Rounded.CheckCircle }
        ROUTINE -> when (style) { "Filled" -> Icons.Filled.Refresh; "Outlined" -> Icons.Outlined.Refresh; else -> Icons.Rounded.Refresh }
        SETTINGS -> when (style) { "Filled" -> Icons.Filled.Settings; "Outlined" -> Icons.Outlined.Settings; else -> Icons.Rounded.Settings }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dashboard(app: DayPick, model: DashboardModel, settingsFirst: Boolean) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val plans by model.plans.collectAsStateWithLifecycle()
    val now = rememberNow()
    val today = now.date()
    var screen by rememberSaveable { mutableStateOf(if (settingsFirst) Screen.SETTINGS else Screen.TODAY) }
    var calendarSettings by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(today.toString()) }
    val selected = LocalDate.parse(picked)
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var todaysEntries by remember { mutableStateOf(emptyList<Entry>()) }
    var upcoming by remember { mutableStateOf<Entry?>(null) }
    var detail by remember { mutableStateOf<Entry?>(null) }
    var editor by remember { mutableStateOf<Boolean?>(null) }
    var editPlan by remember { mutableStateOf<Plan?>(null) }
    var quickAdd by remember { mutableStateOf(false) }
    val refresh = rememberCalendarRevision(app)
    val month = selected.withDayOfMonth(1)
    LaunchedEffect(month, today, plans, options, refresh) {
        entries = app.schedule.entries(month.minusDays(14), month.plusMonths(1).plusDays(14), options)
        todaysEntries = if (today >= month.minusDays(14) && today < month.plusMonths(1).plusDays(14)) {
            entries.filter { it.on(today) }
        } else app.schedule.entries(today, today.plusDays(1), options)
        upcoming = app.schedule.next(options)
    }
    LaunchedEffect(upcoming?.key, now) {
        if (upcoming?.start?.let { it < now } == true) upcoming = app.schedule.next(options, now)
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(if (screen == Screen.TODAY) "Day Pick" else screen.title, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                for (tab in Screen.entries) NavigationBarItem(selected = screen == tab, onClick = { calendarSettings = false; screen = tab },
                    icon = { Icon(tab.icon(options["icons"]), null) }, label = { Text(tab.title) })
            }
        }, floatingActionButton = {
        if (screen != Screen.SETTINGS) FloatingActionButton(onClick = {
            editPlan = null
            when (screen) {
                Screen.TASKS -> editor = false
                Screen.ROUTINE -> editor = true
                else -> quickAdd = true
            }
        }) { Icon(Icons.Default.Add, "Add to schedule") }
    }) { padding ->
        val systemReduced = remember(context) { Motion.isSystemReduced(context) }
        AnimatedContent(
            targetState = screen,
            modifier = Modifier.fillMaxSize().padding(padding),
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val duration = Motion.duration(
                    if (forward) Motion.NAV_FORWARD_MS else Motion.NAV_BACK_MS,
                    options,
                    systemReduced
                )
                if (duration == 0) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(duration)) { it / 6 * dir } + fadeIn(tween(duration)))
                        .togetherWith(slideOutHorizontally(tween(duration)) { -it / 6 * dir } + fadeOut(tween(duration / 2)))
                }
            },
            label = "Main navigation"
        ) { active ->
            when (active) {
                Screen.TODAY -> TodayScreen(today, now, todaysEntries, upcoming,
                    plans.count { !it.routine && !it.complete }, app.calendar.granted,
                    { calendarSettings = true; screen = Screen.SETTINGS }, { detail = it })
                Screen.CALENDAR -> MonthScreen(selected, today, entries, now, { picked = it.toString() },
                    { detail = it }, { calendarSettings = true; screen = Screen.SETTINGS })
                Screen.TASKS, Screen.ROUTINE -> PlansScreen(plans, active == Screen.ROUTINE, {
                    editPlan = it
                    editor = it.routine
                }, { model.save(it) }, { model.remove(it) })
                Screen.SETTINGS -> SettingsScreen(app, calendarSettings) { key, value -> model.option(key, value) }
            }
        }
    }
    OpenEntry(detail) { detail = null }
    editor?.let { routine ->
        PlanEditor(routine, editPlan, if (screen == Screen.CALENDAR) selected else today, { editor = null }) {
            model.save(it)
            editor = null
        }
    }
    if (quickAdd) {
        val openOption: (() -> Unit) -> Unit = { action ->
            if (quickAdd) {
                quickAdd = false
                action()
            }
        }
        val maxOffset = with(LocalDensity.current) { 56.dp.roundToPx() }
        val dialogAlignment = Alignment { size, space, layoutDirection ->
            val center = Alignment.Center.align(size, space, layoutDirection)
            val roomBelow = (space.height - size.height).coerceAtLeast(0) / 2
            val offset = minOf((space.height * 0.06f).toInt(), maxOffset, roomBelow)
            center + IntOffset(0, offset)
        }
        Dialog(
            onDismissRequest = { quickAdd = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    detectTapGestures { quickAdd = false }
                })
                Box(
                    modifier = Modifier.fillMaxSize().safeDrawingPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    contentAlignment = dialogAlignment
                ) {
                    Surface(
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                        shape = AlertDialogDefaults.shape,
                        color = AlertDialogDefaults.containerColor,
                        tonalElevation = AlertDialogDefaults.TonalElevation
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 22.dp)
                        ) {
                            Text(
                                "Add to your schedule",
                                style = MaterialTheme.typography.headlineSmall,
                                color = AlertDialogDefaults.titleContentColor,
                                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                            )
                            ScheduleOptionRow("Calendar event") {
                                openOption {
                                    context.openCalendar(if (screen == Screen.CALENDAR) selected else today, add = true)
                                }
                            }
                            ScheduleOptionRow("Local task") {
                                openOption { editor = false }
                            }
                            ScheduleOptionRow("Routine") {
                                openOption { editor = true }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 24.dp, top = 12.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { quickAdd = false }) { Text("Cancel") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleOptionRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 36.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun TodayScreen(today: LocalDate, now: Instant, agenda: List<Entry>, next: Entry?, pending: Int,
    connected: Boolean, settings: () -> Unit, detail: (Entry) -> Unit) {
    val summary = remember(agenda) { summarize(agenda) }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(today.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Next up", style = MaterialTheme.typography.labelLarge)
                    Text(next?.title ?: "Your schedule is clear", style = MaterialTheme.typography.headlineSmall)
                    if (next != null) {
                        Text(remaining(now, next.start) + " · " + next.source)
                        TextButton(onClick = { detail(next) }) { Text("View details") }
                    }
                }
            }
        }
        if (!connected) item { OutlinedButton(onClick = settings) { Text("Connect device calendars") } }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(agenda.count { it.source != "Task" } to "Scheduled", pending to "Pending tasks").forEach { (number, label) ->
                    Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(14.dp)) {
                            Text(number.toString(), style = MaterialTheme.typography.headlineMedium)
                            Text(label, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        if (summary.overlaps > 0 || summary.gaps.isNotEmpty()) item {
            Text(listOfNotNull(summary.overlaps.takeIf { it > 0 }?.let { "$it overlapping blocks" },
                summary.gaps.maxOrNull()?.let { "Longest gap · $it min" }).joinToString("   ·   "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Text("Timeline", style = MaterialTheme.typography.titleLarge) }
        if (agenda.isEmpty()) item { EmptyAgenda() }
        items(agenda, key = { it.key }) { EntryCard(it, now, { detail(it) }) }
    }
}

@Composable
private fun MonthScreen(selected: LocalDate, today: LocalDate, entries: List<Entry>, now: Instant,
    change: (LocalDate) -> Unit, detail: (Entry) -> Unit, filter: () -> Unit) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    var slideDirection by remember { mutableIntStateOf(1) }
    val select = dateFeedback { date ->
        if (date != selected) {
            slideDirection = if (date.isAfter(selected)) 1 else -1
            change(date)
        }
    }
    val first = selected.withDayOfMonth(1)
    val weekStart = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val offset = (first.dayOfWeek.value - weekStart.value + 7) % 7
    val agenda = entries.filter { it.on(selected) }
    val monthSwitchMs = Motion.duration(Motion.MONTH_SWITCH_MS, options, systemReduced)
    val dateSwitchMs = Motion.duration(Motion.DATE_SWITCH_MS, options, systemReduced)
    LazyColumn(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            DateArrows({ select(selected.minusMonths(1)) }, { select(selected.plusMonths(1)) }) {
                AnimatedContent(
                    targetState = first,
                    transitionSpec = {
                        if (monthSwitchMs == 0) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        else {
                            val dir = slideDirection
                            (slideInHorizontally(tween(monthSwitchMs)) { it / 3 * dir } + fadeIn(tween(monthSwitchMs)))
                                .togetherWith(slideOutHorizontally(tween(monthSwitchMs)) { -it / 3 * dir } + fadeOut(tween(monthSwitchMs / 2)))
                        }
                    },
                    label = "Month title"
                ) { monthFirst ->
                    Text(monthFirst.format(DateTimeFormatter.ofPattern("MMMM uuuu")), style = MaterialTheme.typography.titleLarge)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(weekStart.plus(column.toLong()).getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            repeat((offset + first.lengthOfMonth() + 6) / 7) { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(7) { column ->
                        val day = first.plusDays((week * 7 + column - offset).toLong())
                        val count = entries.count { it.on(day) }
                        Surface(onClick = { select(day) }, modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            color = if (day == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium,
                            border = if (day == today) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null) {
                            Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(day.dayOfMonth.toString(), color = if (day.month == first.month) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f))
                                if (count > 0) Text(count.toString(), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { select(today) }) { Text("Today") }
                TextButton(onClick = filter) { Text("Calendar sources") }
            }
        }
        item { DateStrip(selected, today, entries, select) }
        item {
            AnimatedContent(
                targetState = selected to agenda,
                transitionSpec = {
                    if (dateSwitchMs == 0) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else {
                        val dir = slideDirection
                        (slideInHorizontally(tween(dateSwitchMs)) { it / 4 * dir } + fadeIn(tween(dateSwitchMs)))
                            .togetherWith(slideOutHorizontally(tween(dateSwitchMs)) { -it / 4 * dir } + fadeOut(tween(dateSwitchMs / 2)))
                    }
                },
                label = "Month agenda"
            ) { (day, dayItems) ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = MaterialTheme.typography.titleLarge)
                    if (dayItems.isEmpty()) EmptyAgenda()
                    else dayItems.forEach { EntryCard(it, now, { detail(it) }, compact = true) }
                }
            }
        }
    }
}
