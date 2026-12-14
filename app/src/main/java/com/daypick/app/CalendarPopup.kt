package com.daypick.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

data class ReminderPopupPayload(
    val alarmId: String,
    val entry: Entry,
    val kind: String, // "event", "start", "advance5", "snooze", "test"
    val onSnooze: () -> Unit,
    val onDismiss: () -> Unit,
    val onView: (() -> Unit)? = null
)

private const val REMINDER_AGENDA_WAIT_MS = 120L

// Agenda mode shows the entire day; reminder mode shows only its own occurrence.
internal fun popupAgendaForDate(
    entries: List<Entry>,
    day: LocalDate,
    reminderEntryKey: String?,
    zone: ZoneId = ZoneId.systemDefault()
): List<Entry> = entries.filter { entry ->
    entry.on(day, zone) && (reminderEntryKey == null || entry.key == reminderEntryKey)
}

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
    fromQuickSettings: Boolean = false,
    entryDetailsInPopup: Boolean = false,
    showScrim: Boolean = true,
    initialTaskEditor: Boolean = false,
    onOpenTaskEditor: ((LocalDate) -> Unit)? = null,
    onRequestClose: ((() -> Unit)?) -> Unit
) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val sampledDate = now.date(zone)
    var today by remember(zone, sampledDate) { mutableStateOf(sampledDate) }
    LaunchedEffect(zone, sampledDate) {
        val midnight = sampledDate.plusDays(1).atStartOfDay(zone).toInstant()
        delay((midnight.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1L))
        today = LocalDate.now(zone)
    }

    val reminderPayload = (mode as? PopupMode.Reminder)?.payload
    val reminderEntry = reminderPayload?.entry
    val coordinatedEntrance = fromQuickSettings || reminderEntry != null
    val requestedDate = reminderEntry?.start?.date() ?: initialDate
    val targetFocusKey = reminderEntry?.key ?: focusEntryKey

    var selected by rememberSaveable(requestedDate) { mutableStateOf(requestedDate ?: today) }
    var slideDirection by remember { mutableIntStateOf(1) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var positioned by rememberSaveable(targetFocusKey) { mutableStateOf(false) }
    val revision = rememberCalendarRevision(app)
    var loadedMonth by remember { mutableStateOf<LocalDate?>(null) }

    val heightFraction = options.heightFraction()

    var pinned by rememberSaveable(reminderPayload?.alarmId ?: targetFocusKey) {
        mutableStateOf(focusEntryKey != null && reminderPayload == null)
    }
    var touching by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    var taskEditor by rememberSaveable { mutableStateOf(initialTaskEditor) }

    val plans by remember(app) { app.storage.observePlans() }.collectAsStateWithLifecycle(emptyList())
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycle by lifecycleOwner.lifecycle.currentStateAsState()
    val scope = rememberCoroutineScope()
    val list = rememberSaveable(selected, saver = LazyListState.Saver) { LazyListState() }
    val page = remember(selected, list) { AgendaPage(selected, list) }
    val activeList by rememberUpdatedState(list)

    val month = selected.withDayOfMonth(1)
    fun hasEntries(day: LocalDate) = loadedMonth?.let {
        day >= it.minusDays(14) && day < it.plusMonths(1).plusDays(14)
    } == true

    val loading = !hasEntries(selected)
    var sheetLaidOut by remember(motion) { mutableStateOf(false) }
    val agendaReady by rememberUpdatedState(!loading)
    if (coordinatedEntrance) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(motion) {
            snapshotFlow { sheetLaidOut }.first { it }
            if (fromQuickSettings) {
                snapshotFlow { lifecycle }.first { it == Lifecycle.State.RESUMED }
                coroutineScope {
                    // The shade still owns focus while it starts to collapse.
                    val collapseDelay = launch { delay(Motion.QS_POST_COLLAPSE_DELAY_MS) }
                    withTimeoutOrNull(450L) {
                        snapshotFlow { windowInfo.isWindowFocused }.first { it }
                    }
                    collapseDelay.join()
                }
            }
            val baseEnterMs = if (fromQuickSettings) Motion.QS_POPUP_ENTER_MS else Motion.POPUP_ENTER_MS
            val enterMs = Motion.duration(baseEnterMs, options, systemReduced)
            if (enterMs > 0) {
                if (!fromQuickSettings) {
                    withTimeoutOrNull(REMINDER_AGENDA_WAIT_MS) {
                        snapshotFlow { agendaReady }.first { it }
                    }
                }
                // Give the prepared agenda a layout pass before moving the sheet.
                withFrameNanos { }
            }
            motion.enter(enterMs)
        }
    }

    LaunchedEffect(month, options, revision, plans, reminderEntry) {
        val loaded = app.schedule.entries(month.minusDays(14), month.plusMonths(1).plusDays(14), options)
        val merged = if (reminderEntry != null && loaded.none { it.key == reminderEntry.key }) {
            orderedEntries(loaded + reminderEntry)
        } else {
            loaded
        }
        if (coordinatedEntrance && motion.phase == PopupPhase.Entering) {
            // A slow provider can update the agenda after the sheet settles.
            snapshotFlow { motion.phase }.first { it != PopupPhase.Entering }
        }
        if (reminderEntry != null && !positioned) {
            // Reminder mode renders only the focused occurrence, always at index zero.
            list.requestScrollToItem(0)
            positioned = true
        }
        entries = merged
        loadedMonth = month
    }

    val agenda = remember(loading, entries, selected, reminderEntry?.key) {
        if (loading) emptyList() else popupAgendaForDate(entries, selected, reminderEntry?.key)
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
    val showDetailsInPopup = entryDetailsInPopup && selectedEntry != null
    val closeDetails: () -> Unit = {
        detailKey = null
        interaction++
    }

    LaunchedEffect(loading, relevant?.key, targetFocusKey) {
        if (!loading && !positioned) {
            positioned = true
            val keyToShow = targetFocusKey ?: relevant?.key
            val index = agenda.indexOfFirst { it.key == keyToShow }
            if (index > 0) list.requestScrollToItem(index)
        }
    }

    val durationPref = if (reminderPayload != null) options["alert"] else options["popup"]
    val autoClose by rememberUpdatedState(options.enabled("auto") && durationPref != "Manual")
    val idleDuration by rememberUpdatedState(durationPref)
    val close by rememberUpdatedState(onRequestClose)
    val onDismiss by rememberUpdatedState(reminderPayload?.onDismiss)
    LaunchedEffect(motion, lifecycleOwner) {
        fun idleState() = PopupIdle(
            entered = motion.phase == PopupPhase.Visible,
            foreground = lifecycle == Lifecycle.State.RESUMED,
            paused = pinned || touching || motion.isDragging || activeList.isScrollInProgress ||
                detailKey != null || taskEditor,
            enabled = autoClose,
            duration = idleDuration
        )

        snapshotFlow { interaction to idleState() }.collectLatest { (startInteraction, idle) ->
            dismissWhenIdle(idle) {
                if (interaction == startInteraction && idle == idleState() &&
                    lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED) {
                    close(onDismiss)
                }
            }
        }
    }

    val change = dateFeedback { date ->
        interaction++
        if (date != selected) {
            slideDirection = if (date.isAfter(selected)) 1 else -1
            positioned = true
            selected = date
        }
    }
    val selectDate by rememberUpdatedState(change)
    val currentDate by rememberUpdatedState(selected)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = (maxHeight * heightFraction).coerceAtLeast(240.dp)
        val sheetHeightPx = with(density) { sheetHeight.toPx() }.coerceAtLeast(1f)
        val dismissDistancePx = with(density) { 24.dp.toPx() }
        val dismissVelocityPx = with(density) { 280.dp.toPx() }
        val swipeEnabled by rememberUpdatedState(!pinned && options.enabled("swipe"))
        val returnMs by rememberUpdatedState(Motion.duration(Motion.POPUP_SWIPE_RETURN_MS, options, systemReduced))
        val swipe = remember(motion, sheetHeightPx) {
            PopupSwipeSession(motion, sheetHeightPx) { swipeEnabled }
        }
        val togglePin: () -> Unit = {
            pinned = !pinned
            if (pinned) motion.resetDrag()
            interaction++
        }

        if (showScrim) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = .32f * (1f - motion.offsetFraction) * (1f - backProgress * 0.5f) }
                    .background(Color.Black)
                    .then(
                        if (options.enabled("outside")) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = "Close schedule",
                                onClick = { close(onDismiss) }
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
                .semantics { if (showDetailsInPopup) hideFromAccessibility() }
                .then(
                    if (coordinatedEntrance) Modifier.onGloballyPositioned { sheetLaidOut = true }
                    else Modifier
                )
                .testTag(if (motion.phase == PopupPhase.Visible && !loading) "dayPickPopupReady" else "dayPickPopup")
                // Pointer coordinates stay in the stationary parent space as the sheet translates.
                .pointerInput(swipe, dismissDistancePx, dismissVelocityPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    val velocity = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        swipe.startedInAgenda = false
                        swipe.movedFromAgenda = false
                        swipe.agendaScrolled = false
                        touching = true
                        interaction++
                        velocity.resetTracking()
                        velocity.addPosition(down.uptimeMillis, down.position)
                        var horizontal = false
                        var reversing = false
                        var dismissing = false
                        var latestMoveTime = down.uptimeMillis

                        try {
                            while (true) {
                                val change = awaitPointerEvent(PointerEventPass.Initial)
                                    .changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    val cancelled = change.isConsumed
                                    if (motion.isDragging && !swipe.startedInAgenda) change.consume()
                                    // Let the list finish its own release before settling the sheet.
                                    awaitPointerEvent(PointerEventPass.Final)
                                    if (!cancelled && !reversing && motion.isDragging &&
                                        swipeEnabled && motion.offsetFraction > 0f) {
                                        val speed = if (change.uptimeMillis - latestMoveTime <= 40L) {
                                            velocity.calculateVelocity().y
                                        } else {
                                            0f
                                        }
                                        val distance = motion.offsetFraction * sheetHeightPx
                                        if (distance >= maxOf(touchSlop * 2f, dismissDistancePx) || speed >= dismissVelocityPx) {
                                            dismissing = true
                                            close(onDismiss)
                                            return@awaitEachGesture
                                        }
                                    }
                                    break
                                }

                                val delta = change.position - change.previousPosition
                                if (delta != Offset.Zero) {
                                    velocity.addPosition(change.uptimeMillis, change.position)
                                    latestMoveTime = change.uptimeMillis
                                }
                                if (motion.isDragging && delta.y != 0f) reversing = delta.y < 0f
                                if (swipe.startedInAgenda || horizontal || !swipeEnabled ||
                                    motion.phase != PopupPhase.Visible) continue

                                if (motion.isDragging) {
                                    change.consume()
                                    motion.dragBy(delta.y, sheetHeightPx)
                                } else {
                                    val total = change.position - down.position
                                    if (abs(total.x) > touchSlop && abs(total.x) > abs(total.y)) {
                                        horizontal = true
                                    } else if (total.y > touchSlop && total.y > abs(total.x)) {
                                        motion.startDrag()
                                        change.consume()
                                        motion.dragBy(total.y - touchSlop, sheetHeightPx)
                                    }
                                }
                            }
                        } finally {
                            if (!dismissing) motion.returnFromDrag(scope, returnMs)
                            touching = false
                            interaction++
                        }
                    }
                }
                .graphicsLayer {
                    val fraction = motion.offsetFraction
                    translationY = sheetHeightPx * fraction +
                        (1f - fraction) * size.height * backProgress * 0.22f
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
                        .height(20.dp)
                        .semantics {
                        if (swipeEnabled) contentDescription = "Swipe down to dismiss schedule"
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(36.dp, 4.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    )
                }

                // Unified compact date header: 3 preceding + circular selected-date badge + 3 following
                val dateSwitchMs = Motion.duration(Motion.DATE_SWITCH_MS, options, systemReduced)
                UnifiedCompactDateHeader(
                    selected = selected,
                    today = today,
                    entries = entries,
                    hasEntries = { hasEntries(it) },
                    slideDirection = slideDirection,
                    dateSwitchMs = dateSwitchMs,
                    onSelect = change
                )

                DateArrows({ change(selected.minusDays(1)) }, { change(selected.plusDays(1)) }) {
                    Text(
                        selected.format(DateTimeFormatter.ofPattern("EEEE, MMMM uuuu")),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val agendaLabel = if (selected == today) {
                        "Today"
                    } else {
                        selected.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()))
                    }
                    TextButton(
                        onClick = { change(LocalDate.now()) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) { Text(agendaLabel) }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (pinned) {
                            Text(
                                "Auto-close paused",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (reminderPayload == null) {
                            PinButton(pinned = pinned, onToggle = togglePin)
                        }
                    }
                }

                // Scrollable agenda area with direction-aware transition
                AnimatedContent(
                    targetState = page,
                    contentKey = { it.date },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .nestedScroll(swipe)
                        .pointerInput(swipe) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                swipe.startedInAgenda = true
                            }
                        }
                        .pointerInput(Unit) {
                            var movement = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { movement = 0f },
                                onDragEnd = {
                                    if (movement > 48.dp.toPx()) selectDate(currentDate.minusDays(1))
                                    if (movement < -48.dp.toPx()) selectDate(currentDate.plusDays(1))
                                }
                            ) { _, delta -> movement += delta }
                        },
                    transitionSpec = {
                        if (dateSwitchMs == 0) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            val dir = slideDirection
                            (slideInHorizontally(tween(dateSwitchMs, easing = FastOutSlowInEasing)) { it / 3 * dir } +
                                fadeIn(tween(dateSwitchMs, easing = FastOutSlowInEasing)))
                                .togetherWith(
                                    slideOutHorizontally(tween(dateSwitchMs, easing = FastOutSlowInEasing)) { -it / 3 * dir } +
                                        fadeOut(tween(dateSwitchMs, easing = FastOutSlowInEasing))
                                )
                        }
                    },
                    label = "Popup agenda date"
                ) { agendaPage ->
                    val day = agendaPage.date
                    val dayLoading = !hasEntries(day)
                    val dayAgenda = remember(dayLoading, entries, day, reminderEntry?.key) {
                        if (dayLoading) emptyList() else popupAgendaForDate(entries, day, reminderEntry?.key)
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = agendaPage.list,
                        userScrollEnabled = day == selected,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 6.dp)
                    ) {
                        if (dayLoading) {
                            val pending = reminderPayload?.takeIf { it.entry.on(day) }
                            item {
                                if (pending == null) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                } else {
                                    ReminderHighlightCard(pending.entry, pending.kind, now)
                                }
                            }
                        } else if (dayAgenda.isEmpty()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = MaterialTheme.shapes.large,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (reminderPayload == null) "Nothing scheduled for this date." else "No reminder for this date.",
                                        Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        items(dayAgenda, key = { it.key }) { entry ->
                            if (reminderPayload != null && entry.key == reminderEntry?.key) {
                                ReminderHighlightCard(
                                    entry = entry,
                                    kind = reminderPayload.kind,
                                    now = now,
                                    onClick = { if (currentDate == day) detailKey = entry.key }
                                )
                            } else {
                                EntryCard(
                                    entry = entry,
                                    now = now,
                                    open = { if (currentDate == day) detailKey = entry.key },
                                    compact = true,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(Motion.duration(150, options, systemReduced)),
                                        fadeOutSpec = tween(Motion.duration(150, options, systemReduced))
                                    )
                                )
                            }
                        }

                        if (nextDateEntry != null && day == selected && day == today) {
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
                            onClick = { close(reminderPayload.onSnooze) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Snooze ${options.number("snooze")}m", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PinButton(
                            pinned = pinned,
                            onToggle = togglePin,
                            tonal = true
                        )
                        Button(
                            onClick = { close(reminderPayload.onDismiss) },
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
                        FilledTonalButton(onClick = {
                            onOpenTaskEditor?.invoke(selected) ?: run { taskEditor = true }
                        }) { Text("+ Task") }
                        FilledTonalButton(onClick = { context.openCalendar(selected) }) { Text("Calendar") }
                        TextButton(onClick = { close(null) }) { Text("Close") }
                    }
                }
            }
        }
    }

    if (showDetailsInPopup && fromQuickSettings) BackHandler(onBack = closeDetails)
    OpenEntry(selectedEntry, inPopup = entryDetailsInPopup, close = closeDetails)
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

private data class AgendaPage(val date: LocalDate, val list: LazyListState)

private class PopupSwipeSession(
    private val motion: PopupMotionController,
    private val sheetHeightPx: Float,
    private val enabled: () -> Boolean
) : NestedScrollConnection {
    var startedInAgenda = false
    var movedFromAgenda = false
    var agendaScrolled = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (!enabled() || source != NestedScrollSource.UserInput ||
            !movedFromAgenda || available.y >= 0f) return Offset.Zero
        return Offset(0f, motion.dragBy(available.y, sheetHeightPx))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (!enabled() || source != NestedScrollSource.UserInput ||
            !startedInAgenda || motion.phase != PopupPhase.Visible) return Offset.Zero
        // A gesture that has scrolled the list stays with the list even when it reaches the top.
        if (!movedFromAgenda && consumed.y != 0f) agendaScrolled = true
        if (agendaScrolled || available.y <= 0f) return Offset.Zero
        if (!movedFromAgenda) {
            movedFromAgenda = true
            motion.startDrag()
        }
        return Offset(0f, motion.dragBy(available.y, sheetHeightPx))
    }

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (movedFromAgenda && enabled()) Velocity(0f, available.y) else Velocity.Zero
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
private fun ReminderHighlightCard(entry: Entry, kind: String, now: Instant, onClick: (() -> Unit)? = null) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val statusText = reminderStatusLabel(kind, now, entry.start, entry.end)
    val content: @Composable () -> Unit = {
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
            CalendarSourceText(entry, MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.74f))
        }
    }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    if (onClick != null) {
        Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = shape,
            color = colors.primary, contentColor = colors.onPrimary, content = content)
    } else {
        Surface(modifier = Modifier.fillMaxWidth(), shape = shape,
            color = colors.primary, contentColor = colors.onPrimary, content = content)
    }
}

@Composable
private fun UnifiedCompactDateHeader(
    selected: LocalDate,
    today: LocalDate,
    entries: List<Entry>,
    hasEntries: (LocalDate) -> Boolean,
    slideDirection: Int,
    dateSwitchMs: Int,
    onSelect: (LocalDate) -> Unit
) {
    val currentSelection by rememberUpdatedState(selected)
    val selectDate by rememberUpdatedState(onSelect)
    val days = remember(selected) { (-3..3).map { selected.plusDays(it.toLong()) } }
    Row(
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) {
            var movement = 0f
            detectHorizontalDragGestures(
                onDragStart = { movement = 0f },
                onDragEnd = {
                    if (movement > 40.dp.toPx()) selectDate(currentSelection.minusDays(1))
                    if (movement < -40.dp.toPx()) selectDate(currentSelection.plusDays(1))
                }
            ) { _, delta -> movement += delta }
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        days.forEach { date ->
            val count = if (hasEntries(date)) entries.count { it.on(date) } else null
            val isSelected = date == selected
            val countText = when (count) {
                null -> if (isSelected) "?" else " "
                0 -> if (isSelected) "0 items" else " "
                1 -> "1 item"
                else -> "$count items"
            }
            if (isSelected) {
                Surface(
                    onClick = { onSelect(date) },
                    modifier = Modifier.size(64.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    AnimatedContent(
                        targetState = date,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            val enter = if (dateSwitchMs == 0) fadeIn(tween(0)) else {
                                slideInHorizontally(tween(dateSwitchMs, easing = FastOutSlowInEasing)) {
                                    it / 2 * slideDirection
                                } + fadeIn(tween(dateSwitchMs, easing = FastOutSlowInEasing))
                            }
                            // The previous selection is already represented among the surrounding dates.
                            enter togetherWith fadeOut(tween(0))
                        },
                        label = "Popup date number"
                    ) { day ->
                        if (day != date) return@AnimatedContent
                        Column(
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                countText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f),
                                maxLines = 1
                            )
                            Text(
                                day.dayOfMonth.toString(),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Surface(
                    onClick = { onSelect(date) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = if (date == today) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                        Text(
                            date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        Text(
                            countText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
