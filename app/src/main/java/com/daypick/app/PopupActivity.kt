package com.daypick.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class PopupActivity : ComponentActivity() {
    private var request by mutableStateOf(Intent())
    private var generation by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        request = intent
        generation = savedInstanceState?.getInt("popupGeneration") ?: 0
        val app = application as DayPick
        app.refreshOnOpen()
        setContent {
            val options by app.options.state.collectAsStateWithLifecycle<Options?>(null)
            options?.let { ready ->
                DayTheme(ready) {
                    key(generation) {
                        Popup(app, request.getStringExtra("date")?.let(LocalDate::parse),
                            request.getStringExtra("entry"), ::finishAndRemoveTask)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request = intent
        generation++
        (application as DayPick).refreshOnOpen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("popupGeneration", generation)
        super.onSaveInstanceState(outState)
    }

    companion object {
        fun intent(context: Context, date: LocalDate? = null, entry: String? = null) =
            Intent(context, PopupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("date", date?.toString()).putExtra("entry", entry)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Popup(app: DayPick, initial: LocalDate?, focus: String?, finish: () -> Unit) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val now = rememberNow()
    val today = now.date()
    var selected by rememberSaveable { mutableStateOf(initial ?: today) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var positioned by rememberSaveable { mutableStateOf(false) }
    val revision = rememberCalendarRevision(app)
    var loadedMonth by remember { mutableStateOf<LocalDate?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var pinned by rememberSaveable { mutableStateOf(focus != null) }
    var stripScrolling by remember { mutableStateOf(false) }
    var handleDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedEntry = entries.firstOrNull { it.key == detailKey }
    var taskEditor by rememberSaveable { mutableStateOf(false) }
    val plans by remember(app) { app.storage.observePlans() }.collectAsStateWithLifecycle(emptyList())
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val dismiss = { closing = true; visible = false }
    PredictiveBackHandler {
        try {
            it.collect { event -> backProgress = event.progress }
            dismiss()
        } catch (_: CancellationException) {
            backProgress = 0f
        }
    }

    val month = selected.withDayOfMonth(1)
    val loading = month != loadedMonth
    LaunchedEffect(month, options, revision, plans) {
        entries = app.schedule.entries(month.minusDays(14), month.plusMonths(1).plusDays(14), options)
        loadedMonth = month
        if (focus != null && !focusedOnce) {
            focusedOnce = true
            detailKey = entries.firstOrNull { it.key == focus }?.key
        }
    }
    LaunchedEffect(Unit) { visible = true }
    val fraction by animateFloatAsState(if (visible) 0f else 1f,
        tween(Motion.duration(if (visible) 280 else 220, options)), label = "Sheet position")
    val shown by remember { derivedStateOf { visible && fraction <= .001f } }
    LaunchedEffect(closing) {
        if (closing) {
            snapshotFlow { fraction }.first { it >= .999f }
            finish()
        }
    }
    val idle = PopupIdle(shown && !loading, lifecycle == Lifecycle.State.RESUMED,
        pinned || touching || list.isScrollInProgress || stripScrolling || selectedEntry != null || taskEditor,
        options.enabled("auto"), options["popup"])
    LaunchedEffect(idle, interaction, selected) { dismissWhenIdle(idle, dismiss) }
    val settled by animateFloatAsState(dragOffset,
        if (handleDragging || options.enabled("reduced")) tween(0) else spring(), label = "Drag offset")
    val change = dateFeedback { date ->
        selected = date
        interaction++
        scope.launch { list.scrollToItem(0) }
    }
    val agenda = if (loading) emptyList() else entries.filter { it.on(selected) }
    val relevant = if (selected == today) agenda.firstOrNull { it.start <= now && it.end > now }
        ?: agenda.firstOrNull { it.start > now } else null

    val nextDateEntry = if (!loading && selected == today && relevant == null) {
        entries.firstOrNull { it.start.date() > today }
    } else null

    LaunchedEffect(loading, relevant?.key) {
        if (!loading && !positioned) {
            positioned = true
            val index = agenda.indexOfFirst { it.key == relevant?.key }
            if (index > 0) list.scrollToItem(index)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight by animateDpAsState(maxHeight * if (expanded) .94f else .69f,
            tween(Motion.duration(250, options)), label = "Sheet height")
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = .34f * (1f - fraction) }.background(Color.Black)
            .then(if (options.enabled("outside")) Modifier.clickable(onClickLabel = "Close schedule", onClick = dismiss) else Modifier))
        Surface(modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 680.dp).fillMaxWidth()
            .height(sheetHeight).testTag(if (shown && !loading) "dayPickPopupReady" else "dayPickPopup")
            .graphicsLayer { translationY = size.height * (fraction + (1f - fraction) * backProgress * .20f) + settled }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.any { it.pressed }
                        if (touching != pressed) {
                            touching = pressed
                            interaction++
                        }
                    }
                }
            }, shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 18.dp)) {
                Box(Modifier.fillMaxWidth().height(36.dp).semantics {
                    contentDescription = "Drag to resize schedule"
                }.pointerInput(expanded, options) {
                    var movement = 0f
                    detectVerticalDragGestures(onDragStart = {
                        movement = 0f
                        handleDragging = true
                    }, onDragCancel = {
                        handleDragging = false
                        dragOffset = 0f
                    }, onDragEnd = {
                        handleDragging = false
                        dragOffset = 0f
                        when {
                            movement < -32.dp.toPx() -> expanded = true
                            movement > 32.dp.toPx() && expanded -> expanded = false
                            movement > 32.dp.toPx() && options.enabled("swipe") -> dismiss()
                        }
                    }) { _, delta ->
                        movement += delta
                        if (expanded || options.enabled("swipe")) {
                            dragOffset = movement.coerceIn(0f, 160.dp.toPx())
                        }
                    }
                }.clickable { expanded = !expanded; interaction++ }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(34.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
                }
                DateArrows({ change(selected.minusDays(1)) }, { change(selected.plusDays(1)) }) {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                        Crossfade(selected, animationSpec = tween(Motion.duration(180, options)), label = "Selected date") { day ->
                            Text(day.dayOfMonth.toString(), Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(selected.format(DateTimeFormatter.ofPattern("EEEE, MMMM uuuu")),
                    Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp),
                    style = MaterialTheme.typography.titleMedium)
                DateStrip(selected, today, entries, change) { stripScrolling = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { change(LocalDate.now()) }) { Text("Today") }
                    TextButton(onClick = { pinned = !pinned; interaction++ }) { Text(if (pinned) "Unpin" else "Pin") }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth().pointerInput(selected, options) {
                    var movement = 0f
                    detectHorizontalDragGestures(onDragStart = { movement = 0f }, onDragEnd = {
                        if (movement > 48.dp.toPx()) change(selected.minusDays(1))
                        if (movement < -48.dp.toPx()) change(selected.plusDays(1))
                    }) { _, delta -> movement += delta }
                }, state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (agenda.isEmpty()) item { EmptyAgenda() }
                    items(agenda, key = { it.key }) { entry ->
                        EntryCard(entry, now, { detailKey = entry.key }, Modifier.animateItem(
                            fadeInSpec = tween(Motion.duration(150, options)),
                            fadeOutSpec = tween(Motion.duration(150, options))))
                        if (entry == relevant) {
                            val details = listOfNotNull(
                                entry.offsets.takeIf { it.isNotEmpty() }?.joinToString(" · ") { "$it min before" },
                                entry.notes.takeIf { it.isNotBlank() }
                            )
                            if (details.isNotEmpty()) Text(details.joinToString("\n"),
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall, maxLines = if (expanded) 6 else 3)
                        }
                    }
                    if (nextDateEntry != null) item {
                        Text(nextDateEntry.start.date().format(DateTimeFormatter.ofPattern("'Next ?' EEEE, MMM d")),
                            Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
                        EntryCard(nextDateEntry, now, { change(nextDateEntry.start.date()) })
                    }
                }
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { context.openCalendar(selected, add = true) }) { Text("+ Event") }
                    FilledTonalButton(onClick = { taskEditor = true }) { Text("+ Task") }
                    FilledTonalButton(onClick = { context.openCalendar(selected) }) { Text("Calendar") }
                    TextButton(onClick = dismiss) { Text("Close") }
                }
            }
        }
    }
    OpenEntry(selectedEntry) { detailKey = null }
    if (taskEditor) PlanEditor(false, null, selected, { taskEditor = false }) { plan ->
        scope.launch {
            app.storage.save(plan)
            app.refresh()
            taskEditor = false
        }
    }
}
