package com.daypick.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

data class ReminderPopupPayload(
    val alarmId: String,
    val entry: Entry,
    val kind: String, // "event", "advance5", "snooze", "test"
    val onSnooze: () -> Unit,
    val onDismiss: () -> Unit,
    val onView: (() -> Unit)? = null
)

sealed interface PopupMode {
    data object Agenda : PopupMode
    data class Reminder(val payload: ReminderPopupPayload) : PopupMode
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarPopup(
    app: DayPick,
    mode: PopupMode,
    initialDate: LocalDate?,
    focusEntryKey: String?,
    motion: PopupMotionController,
    backProgress: Float = 0f,
    showScrim: Boolean = true,
    onRequestClose: () -> Unit
) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    val now = rememberNow()
    val today = now.date()

    val reminderPayload = (mode as? PopupMode.Reminder)?.payload
    val targetInitialDate = reminderPayload?.entry?.start?.date() ?: initialDate ?: today
    val targetFocusKey = reminderPayload?.entry?.key ?: focusEntryKey

    var selected by rememberSaveable(targetInitialDate) { mutableStateOf(targetInitialDate) }
    var slideDirection by remember { mutableIntStateOf(1) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var positioned by rememberSaveable(targetFocusKey) { mutableStateOf(false) }
    val revision = rememberCalendarRevision(app)
    var loadedMonth by remember { mutableStateOf<LocalDate?>(null) }

    val heightFraction = options.heightFraction()

    var pinned by rememberSaveable(reminderPayload?.alarmId ?: targetFocusKey) {
        mutableStateOf(focusEntryKey != null && reminderPayload == null)
    }
    var stripScrolling by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    var taskEditor by rememberSaveable { mutableStateOf(false) }

    val plans by remember(app) { app.storage.observePlans() }.collectAsStateWithLifecycle(emptyList())
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    val month = selected.withDayOfMonth(1)
    val loading = month != loadedMonth
    LaunchedEffect(month, options, revision, plans, reminderPayload?.entry) {
        val loaded = app.schedule.entries(month.minusDays(14), month.plusMonths(1).plusDays(14), options)
        val merged = if (reminderPayload != null && loaded.none { it.key == reminderPayload.entry.key }) {
            orderedEntries(loaded + reminderPayload.entry)
        } else {
            loaded
        }
        entries = merged
        loadedMonth = month
    }

    val agenda = remember(loading, entries, selected) {
        if (loading) emptyList() else entries.filter { it.on(selected) }
    }
    val relevant = remember(selected, today, agenda, now, targetFocusKey) {
        if (targetFocusKey != null) agenda.firstOrNull { it.key == targetFocusKey }
        else if (selected == today) agenda.firstOrNull { it.start <= now && it.end > now }
            ?: agenda.firstOrNull { it.start > now }
        else null
    }
    val nextDateEntry = remember(loading, selected, today, relevant, entries, reminderPayload) {
        if (!loading && reminderPayload == null && selected == today && relevant == null) {
            entries.firstOrNull { it.start.date() > today }
        } else null
    }
    val selectedEntry = remember(entries, detailKey) { entries.firstOrNull { it.key == detailKey } }

    LaunchedEffect(loading, relevant?.key, targetFocusKey) {
        if (!loading && !positioned) {
            positioned = true
            val keyToShow = targetFocusKey ?: relevant?.key
            val index = agenda.indexOfFirst { it.key == keyToShow }
            if (index > 0) list.scrollToItem(index)
        }
    }

    val durationPref = if (reminderPayload != null) options["alert"] else options["popup"]
    val idle = PopupIdle(
        entered = motion.phase == PopupPhase.Visible && !loading,
        foreground = lifecycle == Lifecycle.State.RESUMED,
        paused = pinned || touching || motion.isDragging || list.isScrollInProgress || stripScrolling || selectedEntry != null || taskEditor,
        enabled = options.enabled("auto") && durationPref != "Manual",
        duration = durationPref
    )
    LaunchedEffect(idle, interaction, selected) {
        dismissWhenIdle(idle) {
            reminderPayload?.onDismiss?.invoke()
            onRequestClose()
        }
    }

    val change = dateFeedback { date ->
        if (date != selected) {
            slideDirection = if (date.isAfter(selected)) 1 else -1
            selected = date
            interaction++
            scope.launch { list.scrollToItem(0) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = (maxHeight * heightFraction).coerceAtLeast(240.dp)
        val sheetHeightPx = with(density) { sheetHeight.toPx() }.coerceAtLeast(1f)
        val dismissDistancePx = with(density) { 48.dp.toPx() }
        val dismissVelocityPx = with(density) { 480.dp.toPx() }
        val enterFraction = motion.offsetFraction.value
        val touchSlop = LocalViewConfiguration.current.touchSlop
        var sheetRootY by remember { mutableFloatStateOf(0f) }
        var listBoundsInRoot by remember { mutableStateOf<Rect?>(null) }

        if (showScrim) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = .32f * (1f - enterFraction) * (1f - backProgress * 0.5f) }
                    .background(Color.Black)
                    .then(
                        if (options.enabled("outside")) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = "Close schedule",
                                onClick = {
                                    reminderPayload?.onDismiss?.invoke()
                                    onRequestClose()
                                }
                            )
                        } else Modifier
                    )
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .height(sheetHeight)
                .testTag(if (motion.phase == PopupPhase.Visible && !loading) "dayPickPopupReady" else "dayPickPopup")
                .onGloballyPositioned { coords ->
                    sheetRootY = coords.positionInRoot().y
                }
                .graphicsLayer {
                    val baseOffset = sheetHeightPx * enterFraction + motion.dragOffsetPx
                    val backSlide = (1f - enterFraction) * size.height * backProgress * 0.22f
                    translationY = baseOffset + backSlide
                }
                .pointerInput(sheetHeightPx, options, pinned) {
                    val velocityTracker = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val startPos = down.position
                        var lastPos = startPos
                        var lockedVertical = false
                        var lockedHorizontal = false
                        velocityTracker.resetTracking()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        touching = true
                        interaction++

                        val swipeAllowed = !pinned && options.enabled("swipe")
                        val startedInList = listBoundsInRoot?.let { bounds ->
                            val rootY = startPos.y + sheetRootY
                            rootY >= bounds.top && rootY <= bounds.bottom
                        } ?: false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                touching = false
                                interaction++
                                if (lockedVertical) {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    if (motion.dragOffsetPx >= dismissDistancePx || velocityY >= dismissVelocityPx) {
                                        reminderPayload?.onDismiss?.invoke()
                                        scope.launch {
                                            motion.exitFromDrag(
                                                sheetHeightPx,
                                                Motion.duration(Motion.POPUP_EXIT_MS, options, systemReduced)
                                            ) {
                                                // Host finish/removal is triggered by onRequestClose
                                                onRequestClose()
                                            }
                                        }
                                    } else {
                                        scope.launch {
                                            motion.returnFromDrag(
                                                sheetHeightPx,
                                                Motion.duration(Motion.POPUP_SWIPE_RETURN_MS, options, systemReduced)
                                            )
                                        }
                                    }
                                }
                                break
                            }

                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val totalDx = change.position.x - startPos.x
                            val totalDy = change.position.y - startPos.y
                            val stepDy = change.position.y - lastPos.y
                            lastPos = change.position

                            if (!lockedVertical && !lockedHorizontal) {
                                val absX = kotlin.math.abs(totalDx)
                                val absY = kotlin.math.abs(totalDy)
                                if (absX > touchSlop || absY > touchSlop) {
                                    if (absX > absY) {
                                        lockedHorizontal = true
                                    } else if (totalDy > 0f && swipeAllowed) {
                                        val canScrollListUp = startedInList && list.canScrollBackward
                                        if (!canScrollListUp) {
                                            lockedVertical = true
                                            motion.startDrag()
                                            change.consume()
                                            motion.updateDrag(totalDy, sheetHeightPx)
                                        }
                                    } else if (totalDy < 0f && !startedInList) {
                                        lockedHorizontal = true
                                    }
                                }
                            } else if (lockedVertical) {
                                change.consume()
                                motion.updateDrag(stepDy, sheetHeightPx)
                            }
                        }
                    }
                },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 3.dp
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
            ) {
                // Visual drag handle (full-surface swipe-to-dismiss is handled on the root sheet)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .semantics { contentDescription = "Swipe down to dismiss schedule" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(36.dp, 4.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    )
                }

                // Compact date header with direction-aware animated date number
                val dateSwitchMs = Motion.duration(Motion.DATE_SWITCH_MS, options, systemReduced)
                DateArrows({ change(selected.minusDays(1)) }, { change(selected.plusDays(1)) }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            AnimatedContent(
                                targetState = selected,
                                transitionSpec = {
                                    if (dateSwitchMs == 0) {
                                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                    } else {
                                        val dir = slideDirection
                                        (slideInHorizontally(tween(dateSwitchMs)) { it / 2 * dir } + fadeIn(tween(dateSwitchMs)))
                                            .togetherWith(slideOutHorizontally(tween(dateSwitchMs)) { -it / 2 * dir } + fadeOut(tween(dateSwitchMs)))
                                    }
                                },
                                label = "Popup date number"
                            ) { day ->
                                Text(
                                    day.dayOfMonth.toString(),
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            selected.format(DateTimeFormatter.ofPattern("EEEE, MMMM uuuu")),
                            Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                DateStrip(selected, today, entries, change) { stripScrolling = it }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { change(LocalDate.now()) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) { Text("Today") }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (pinned) {
                            Text(
                                "Auto-close paused",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (reminderPayload == null) {
                            PinButton(pinned = pinned, onToggle = { pinned = !pinned; interaction++ })
                        }
                    }
                }

                // Scrollable agenda area with direction-aware transition
                AnimatedContent(
                    targetState = selected,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val top = coords.positionInRoot().y
                            listBoundsInRoot = Rect(0f, top, coords.size.width.toFloat(), top + coords.size.height.toFloat())
                        },
                    transitionSpec = {
                        if (dateSwitchMs == 0) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            val dir = slideDirection
                            (slideInHorizontally(tween(dateSwitchMs)) { it / 3 * dir } + fadeIn(tween(dateSwitchMs)))
                                .togetherWith(slideOutHorizontally(tween(dateSwitchMs)) { -it / 3 * dir } + fadeOut(tween(dateSwitchMs)))
                        }
                    },
                    label = "Popup agenda date"
                ) { day ->
                    val dayAgenda = if (loading) emptyList() else entries.filter { it.on(day) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().pointerInput(day, options) {
                            var movement = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { movement = 0f },
                                onDragEnd = {
                                    if (movement > 48.dp.toPx()) change(day.minusDays(1))
                                    if (movement < -48.dp.toPx()) change(day.plusDays(1))
                                }
                            ) { _, delta -> movement += delta }
                        },
                        state = list,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 6.dp)
                    ) {
                        if (loading) {
                            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        } else if (dayAgenda.isEmpty()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = MaterialTheme.shapes.large,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Nothing scheduled for this date.",
                                        Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        items(dayAgenda, key = { it.key }) { entry ->
                            val isTriggeringReminder = reminderPayload != null && entry.key == reminderPayload.entry.key
                            if (isTriggeringReminder) {
                                ReminderHighlightCard(
                                    entry = entry,
                                    kind = reminderPayload!!.kind,
                                    now = now,
                                    onClick = { detailKey = entry.key }
                                )
                            } else {
                                EntryCard(
                                    entry = entry,
                                    now = now,
                                    open = { detailKey = entry.key },
                                    compact = true,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(Motion.duration(150, options, systemReduced)),
                                        fadeOutSpec = tween(Motion.duration(150, options, systemReduced))
                                    )
                                )
                            }
                        }

                        if (nextDateEntry != null && day == today) {
                            item {
                                Text(
                                    nextDateEntry.start.date().format(DateTimeFormatter.ofPattern("'Next ·' EEEE, MMM d")),
                                    Modifier.padding(top = 4.dp, bottom = 2.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                EntryCard(nextDateEntry, now, { change(nextDateEntry.start.date()) }, compact = true)
                            }
                        }
                    }
                }

                // Bottom action bar (Mode A vs Mode B)
                if (reminderPayload != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                reminderPayload.onSnooze()
                                onRequestClose()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Snooze ${options.number("snooze")}m", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PinButton(
                            pinned = pinned,
                            onToggle = { pinned = !pinned; interaction++ },
                            tonal = true
                        )
                        Button(
                            onClick = {
                                reminderPayload.onDismiss()
                                onRequestClose()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Dismiss", maxLines = 1)
                        }
                    }
                } else {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(onClick = { context.openCalendar(selected, add = true) }) { Text("+ Event") }
                        FilledTonalButton(onClick = { taskEditor = true }) { Text("+ Task") }
                        FilledTonalButton(onClick = { context.openCalendar(selected) }) { Text("Calendar") }
                        TextButton(onClick = onRequestClose) { Text("Close") }
                    }
                }
            }
        }
    }

    OpenEntry(selectedEntry) { detailKey = null }
    if (taskEditor) {
        PlanEditor(false, null, selected, { taskEditor = false }) { plan ->
            scope.launch {
                app.storage.save(plan)
                app.refresh()
                taskEditor = false
            }
        }
    }
}

@Composable
private fun PinButton(pinned: Boolean, onToggle: () -> Unit, tonal: Boolean = false) {
    val label = if (pinned) "Unpin" else "Pin"
    if (tonal) {
        FilledTonalButton(
            onClick = onToggle,
            colors = if (pinned) ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) else ButtonDefaults.filledTonalButtonColors()
        ) {
            Icon(painterResource(R.drawable.ic_pin), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, maxLines = 1)
        }
    } else {
        TextButton(onClick = onToggle, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
            Icon(painterResource(R.drawable.ic_pin), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label)
        }
    }
}

@Composable
private fun ReminderHighlightCard(entry: Entry, kind: String, now: Instant, onClick: () -> Unit) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val prefix = when (kind) {
        "snooze" -> "SNOOZED"
        "advance5" -> "5-MIN REMINDER"
        "test" -> "TEST REMINDER"
        else -> "REMINDER"
    }
    val statusText = "$prefix · ${reminderCountdownLabel(now, entry.start, entry.end)}"
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                statusText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Text(
                entry.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                entry.time(options["clock"], android.text.format.DateFormat.is24HourFormat(context)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f)
            )
            if (entry.location.isNotBlank()) {
                Text(
                    entry.location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                )
            }
        }
    }
}
