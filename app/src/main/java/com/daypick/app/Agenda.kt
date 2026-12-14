package com.daypick.app

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.flow.collect
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun Context.openCalendar(day: LocalDate, entry: Entry? = null, add: Boolean = false) {
    val intent = when {
        add -> Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        entry?.eventId != null -> Intent(Intent.ACTION_VIEW,
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, entry.eventId))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, entry.originalStart)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, entry.originalEnd)
        else -> Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            .appendPath(day.instant().toEpochMilli().toString()).build())
    }
    if (this !is android.app.Activity || this is PopupActivity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }.onFailure {
        Toast.makeText(this, "No compatible calendar app is available", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun dateFeedback(change: (LocalDate) -> Unit): (LocalDate) -> Unit {
    val options = LocalOptions.current
    val haptic = LocalHapticFeedback.current
    return { day ->
        if (options.enabled("haptic")) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        change(day)
    }
}

@Composable
fun DateStrip(day: LocalDate, today: LocalDate, entries: List<Entry>, change: (LocalDate) -> Unit,
    scrolling: (Boolean) -> Unit = {}) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    val colorMs = Motion.duration(Motion.DATE_SWITCH_MS, options, systemReduced)
    val first = today.minusDays(3650)
    val last = today.plusDays(3650)
    val state = rememberLazyListState((day.toEpochDay() - first.toEpochDay()).toInt().coerceIn(3, 7300) - 3)
    LaunchedEffect(day) {
        val index = (day.toEpochDay() - first.toEpochDay()).toInt().coerceIn(0, 7300)
        if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            if (colorMs == 0) state.scrollToItem((index - 3).coerceAtLeast(0))
            else state.animateScrollToItem((index - 3).coerceAtLeast(0))
        }
    }
    val onScrolling by rememberUpdatedState(scrolling)
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { onScrolling(it) }
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items((last.toEpochDay() - first.toEpochDay()).toInt() + 1, key = { first.toEpochDay() + it }) { index ->
            val date = first.plusDays(index.toLong())
            val selected = date == day
            val count = entries.count { it.on(date) }
            val containerColor by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                animationSpec = tween(colorMs, easing = FastOutSlowInEasing),
                label = "dateStripContainer"
            )
            val contentColor by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                animationSpec = tween(colorMs, easing = FastOutSlowInEasing),
                label = "dateStripContent"
            )
            val countColor by animateColorAsState(
                targetValue = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(colorMs, easing = FastOutSlowInEasing),
                label = "dateStripCount"
            )
            Surface(onClick = { change(date) }, shape = MaterialTheme.shapes.large,
                color = containerColor,
                contentColor = contentColor,
                border = if (date == today && !selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null) {
                Column(Modifier.widthIn(min = 48.dp).padding(vertical = 7.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall)
                    Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
                    Text(if (count == 0) " " else if (count == 1) "1 item" else "$count items",
                        style = MaterialTheme.typography.labelSmall,
                        color = countColor)
                }
            }
        }
    }
}

@Composable
fun DateArrows(previous: () -> Unit, next: () -> Unit, center: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = previous) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous date") }
        center()
        IconButton(onClick = next) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next date") }
    }
}

@Composable
fun EntryCard(entry: Entry, now: Instant, open: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val options = LocalOptions.current
    val context = LocalContext.current
    val ongoing = !entry.allDay && now >= entry.start && now < entry.end
    val timeText = entry.time(options["clock"], android.text.format.DateFormat.is24HourFormat(context))
    val metaLine = if (entry.eventId == null && entry.source.isNotBlank()) "$timeText · ${entry.source}" else timeText
    val containerColor = when {
        ongoing -> MaterialTheme.colorScheme.primary
        compact -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val titleColor = if (ongoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val metaColor = if (ongoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f) else MaterialTheme.colorScheme.onSurfaceVariant
    val sourceColor = if (ongoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.74f) else MaterialTheme.colorScheme.onSurfaceVariant
    val barColor = if (ongoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else if (entry.eventId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    Surface(onClick = open, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = containerColor, contentColor = titleColor) {
        Row(Modifier.padding(if (compact) 12.dp else 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(if (compact) 36.dp else 42.dp).background(barColor, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, color = titleColor, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                Text(metaLine, style = MaterialTheme.typography.bodyMedium, color = metaColor)
                if (entry.location.isNotBlank()) Text(entry.location, style = MaterialTheme.typography.bodySmall, color = metaColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                CalendarSourceText(entry, sourceColor)
            }
            if (ongoing) Text("Now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
internal fun CalendarSourceText(entry: Entry, color: Color) {
    val label = entry.calendarSourceLabel
    if (label.isNotBlank()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryDetails(entry: Entry, inPopup: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current
    val options = LocalOptions.current
    val detailText: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(entry.start.date().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")))
            Text(entry.time(options["clock"], android.text.format.DateFormat.is24HourFormat(context)))
            Text(entry.source)
            if (entry.location.isNotBlank()) Text(entry.location)
            if (entry.people.isNotBlank()) Text("People · ${entry.people}")
            if (entry.meetingUrl.isNotBlank()) {
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(entry.meetingUrl)).apply {
                            if (context is PopupActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }.onFailure {
                        Toast.makeText(context, "Unable to open meeting link", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Join meeting") }
            }
            if (entry.offsets.isNotEmpty()) Text("Reminders · " + entry.offsets.joinToString(" · ") {
                if (it == 0) "At start" else "$it min before"
            })
            if (entry.notes.isNotBlank()) Text(entry.notes)
        }
    }
    val done: @Composable () -> Unit = { TextButton(onClick = close) { Text("Done") } }
    val openCalendar: (@Composable () -> Unit)? = if (entry.eventId != null) {
        { TextButton(onClick = { context.openCalendar(entry.start.date(), entry) }) { Text("Open in Calendar") } }
    } else null

    if (inPopup) {
        // A tile dialog or reminder overlay cannot host another application window.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = "Close item details",
                        onClick = close
                    )
            )
            Surface(
                modifier = Modifier.safeDrawingPadding()
                    .padding(24.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .semantics { paneTitle = "Item details" }
                    .pointerInput(Unit) {
                        // Block the backdrop without consuming the content's scroll or click gestures.
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    },
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                contentColor = AlertDialogDefaults.textContentColor
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.headlineSmall,
                        color = AlertDialogDefaults.titleContentColor)
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.weight(1f, fill = false)) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, detailText)
                    }
                    Spacer(Modifier.height(16.dp))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        openCalendar?.invoke()
                        done()
                    }
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = close,
            title = { Text(entry.title) },
            text = detailText,
            confirmButton = done,
            dismissButton = openCalendar
        )
    }
}

@Composable
fun EmptyAgenda(text: String = "Nothing scheduled for this date.") {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun rememberNow(): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        while (true) {
            now = Instant.now()
            kotlinx.coroutines.delay(15_000)
        }
    }
    return now
}

@Composable
fun OpenEntry(entry: Entry?, inPopup: Boolean = false, close: () -> Unit) {
    if (entry != null) EntryDetails(entry, inPopup, close)
}

