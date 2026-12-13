package com.daypick.app

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun PlansScreen(plans: List<Plan>, routines: Boolean, edit: (Plan) -> Unit, save: (Plan) -> Unit, remove: (Plan) -> Unit) {
    var confirm by remember { mutableStateOf<Plan?>(null) }
    val shown = plans.filter { it.routine == routines }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shown.isEmpty()) item {
            EmptyAgenda(if (routines) "Create a routine to add repeating blocks to your schedule."
                else "Create a task to track something you need to do.")
        }
        val groups = if (routines) listOf("Routines" to shown)
            else listOf("Pending" to shown.filterNot { it.complete }, "Completed" to shown.filter { it.complete })
        for ((label, group) in groups) {
            if (group.isEmpty()) continue
            item { Text(label, style = MaterialTheme.typography.titleMedium) }
            items(group, key = { it.id }) { plan ->
                Surface(onClick = { edit(plan) }, modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (routines) Switch(plan.active, { save(plan.copy(active = it)) },
                            modifier = Modifier.semantics { contentDescription = "Routine activation for ${plan.title}" })
                        else Checkbox(plan.complete, { save(plan.copy(complete = it)) },
                            modifier = Modifier.semantics { contentDescription = "Task completion for ${plan.title}" })
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(plan.title, style = MaterialTheme.typography.titleMedium)
                            val description = if (routines) {
                                val daysText = DayOfWeek.entries.filter {
                                    plan.days and (1 shl (it.value - 1)) != 0
                                }.joinToString(" · ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
                                if (plan.allDay) "$daysText · All day" else "$daysText  ${plan.start}–${plan.end}"
                            } else {
                                listOf(
                                    plan.date,
                                    if (plan.allDay) "All day" else plan.start,
                                    plan.location,
                                    plan.category
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                            }
                            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { confirm = plan },
                            modifier = Modifier.semantics { contentDescription = "Delete ${plan.title}" }) { Text("Delete") }
                    }
                }
            }
        }
    }
    confirm?.let { plan ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Delete ${plan.title}?") },
            confirmButton = { TextButton(onClick = { remove(plan); confirm = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlanEditor(routine: Boolean, existing: Plan?, initial: LocalDate, close: () -> Unit, save: (Plan) -> Unit) {
    val context = LocalContext.current
    val options = LocalOptions.current
    val use24 = options["clock"] == "24-hour" ||
        options["clock"] == "System" && android.text.format.DateFormat.is24HourFormat(context)
    val timeFormatter = remember(use24) { DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a") }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d, uuuu") }

    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var allDay by remember { mutableStateOf(existing?.allDay ?: false) }
    var startDate by remember { mutableStateOf(existing?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: initial) }
    var startTime by remember { mutableStateOf(existing?.start?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(9, 0)) }
    var hasEndTime by remember { mutableStateOf(routine || (existing != null && (existing.end != existing.start || existing.endDate.isNotBlank()))) }
    var endDate by remember { mutableStateOf(existing?.endDate?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: startDate) }
    var endTime by remember { mutableStateOf(existing?.end?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(10, 0)) }
    var allDayReminderTime by remember {
        mutableStateOf(existing?.allDayReminderTime?.takeIf { it.isNotBlank() }?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(9, 0))
    }
    var timezone by remember { mutableStateOf(existing?.timezone?.takeIf { it.isNotBlank() } ?: ZoneId.systemDefault().id) }

    val initialRepeat = existing?.repeatRule?.takeIf { it.isNotBlank() } ?: when {
        existing?.routine == true && existing.days == 127 -> "DAILY"
        existing?.routine == true -> "CUSTOM"
        routine -> "CUSTOM"
        else -> "NONE"
    }
    var repeatRule by remember { mutableStateOf(initialRepeat) }
    var days by remember { mutableIntStateOf(existing?.days?.takeIf { it != 0 } ?: if (routine) 31 else (1 shl (startDate.dayOfWeek.value - 1))) }
    var repeatEnd by remember { mutableStateOf(existing?.repeatEnd.orEmpty()) }

    var people by remember { mutableStateOf(existing?.people.orEmpty()) }
    var meetingUrl by remember { mutableStateOf(existing?.meetingUrl.orEmpty()) }
    var location by remember { mutableStateOf(existing?.location.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category.orEmpty()) }
    var offsets by remember { mutableStateOf(existing?.minutes().orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }

    var showTimezoneDialog by remember { mutableStateOf(false) }
    var showRepeatDialog by remember { mutableStateOf(false) }

    fun pickDate(current: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }
    fun pickTime(current: LocalTime, onPick: (LocalTime) -> Unit) {
        TimePickerDialog(context, { _, h, min -> onPick(LocalTime.of(h, min)) }, current.hour, current.minute, use24).show()
    }

    val isRepeating = routine || repeatRule != "NONE"
    val validEnd = allDay || !hasEndTime || isRepeating ||
        endDate.isAfter(startDate) || (endDate == startDate && !endTime.isBefore(startTime))
    val canSave = title.isNotBlank() && validEnd && (!isRepeating || repeatRule != "CUSTOM" || days != 0)

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Top bar: Cancel (X) and Save
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = close) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel")
                    }
                    Text(
                        if (existing == null) (if (routine) "New routine" else "New task")
                        else (if (routine) "Edit routine" else "Edit task"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        enabled = canSave,
                        onClick = {
                            val effectiveDays = when (repeatRule) {
                                "DAILY" -> 127
                                "WEEKLY" -> 1 shl (startDate.dayOfWeek.value - 1)
                                "CUSTOM" -> days
                                else -> if (routine) days else 0
                            }
                            val effectiveEndTime = if (allDay) startTime else if (hasEndTime) endTime else startTime
                            val effectiveEndDate = if (!allDay && hasEndTime && !isRepeating && endDate != startDate) endDate.toString() else ""
                            save(
                                Plan(
                                    id = existing?.id ?: 0,
                                    title = title.trim(),
                                    date = startDate.toString(),
                                    start = startTime.toString(),
                                    end = effectiveEndTime.toString(),
                                    days = effectiveDays,
                                    routine = routine || repeatRule != "NONE",
                                    active = existing?.active ?: true,
                                    complete = existing?.complete ?: false,
                                    offsets = offsets.joinToString(","),
                                    priority = existing?.priority ?: "Normal",
                                    category = category.trim(),
                                    notes = notes.trim(),
                                    allDay = allDay,
                                    endDate = effectiveEndDate,
                                    timezone = timezone,
                                    people = people.trim(),
                                    meetingUrl = meetingUrl.trim(),
                                    location = location.trim(),
                                    repeatRule = if (routine && repeatRule == "NONE") "CUSTOM" else repeatRule,
                                    repeatEnd = repeatEnd.trim(),
                                    allDayReminderTime = if (allDay && offsets.isNotEmpty()) allDayReminderTime.toString() else ""
                                )
                            )
                        }
                    ) { Text("Save") }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Scrollable Google Calendar-style icon rows
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // 1. Prominent Title
                    TextField(
                        value = title,
                        onValueChange = { title = it.take(180) },
                        placeholder = { Text("Add title", style = MaterialTheme.typography.headlineSmall) },
                        textStyle = MaterialTheme.typography.headlineSmall,
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    )

                    // 2. All-day toggle
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(Icons.Rounded.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("All-day", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = allDay, onCheckedChange = { allDay = it })
                    }

                    // 3 & 4. Start date and Start time / Due time (or explicit All-day reminder time)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Spacer(Modifier.size(24.dp))
                        Text(
                            startDate.format(dateFormatter),
                            Modifier.weight(1f).clickable {
                                pickDate(startDate) { picked ->
                                    startDate = picked
                                    if (endDate.isBefore(picked)) endDate = picked
                                }
                            }.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (!allDay) {
                            Text(
                                startTime.format(timeFormatter),
                                Modifier.clickable { pickTime(startTime) { startTime = it } }.padding(vertical = 8.dp, horizontal = 6.dp),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (allDay && offsets.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Spacer(Modifier.size(24.dp))
                            Text("All-day reminder time", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                allDayReminderTime.format(timeFormatter),
                                Modifier.clickable { pickTime(allDayReminderTime) { allDayReminderTime = it } }.padding(vertical = 6.dp, horizontal = 6.dp),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // 5. Optional end date and time
                    AnimatedVisibility(visible = !allDay) {
                        Column {
                            if (!hasEndTime) {
                                TextButton(
                                    onClick = { hasEndTime = true; endDate = startDate },
                                    modifier = Modifier.padding(start = 32.dp)
                                ) { Text("+ Add end time") }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Spacer(Modifier.size(24.dp))
                                    Text(
                                        if (isRepeating) "Ends at" else endDate.format(dateFormatter),
                                        Modifier.weight(1f).then(
                                            if (!isRepeating) Modifier.clickable { pickDate(endDate) { endDate = it } } else Modifier
                                        ).padding(vertical = 8.dp),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (!validEnd) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        endTime.format(timeFormatter),
                                        Modifier.clickable { pickTime(endTime) { endTime = it } }.padding(vertical = 8.dp, horizontal = 6.dp),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (!validEnd) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (!routine) {
                                        IconButton(onClick = { hasEndTime = false }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove end time", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. Timezone
                    EditorIconRow(Icons.Rounded.Info, timezone) { showTimezoneDialog = true }

                    // 7. Repeat schedule
                    val repeatLabel = when (repeatRule) {
                        "DAILY" -> "Daily"
                        "WEEKLY" -> "Weekly"
                        "MONTHLY" -> "Monthly"
                        "CUSTOM" -> "Custom · " + DayOfWeek.entries.filter { days and (1 shl (it.value - 1)) != 0 }
                            .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }.ifBlank { "Select days" }
                        else -> "Does not repeat"
                    }
                    EditorIconRow(Icons.Rounded.Refresh, repeatLabel) { showRepeatDialog = true }

                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    // 8. Add people
                    EditorInputRow(
                        icon = Icons.Rounded.Person,
                        value = people,
                        onChange = { people = it.take(500) },
                        placeholder = "Add people",
                        supporting = if (people.isNotBlank()) "Saved locally on this device (no invitations sent)" else null
                    )

                    // 9. Add video meeting link
                    EditorInputRow(
                        icon = Icons.Rounded.PlayArrow,
                        value = meetingUrl,
                        onChange = { meetingUrl = it.take(500) },
                        placeholder = "Add video meeting link (Meet, Zoom, Teams)"
                    )

                    // 10. Add location
                    EditorInputRow(
                        icon = Icons.Rounded.LocationOn,
                        value = location,
                        onChange = { location = it.take(300) },
                        placeholder = "Add location"
                    )

                    // 11. Category
                    EditorInputRow(
                        icon = Icons.Rounded.Star,
                        value = category,
                        onChange = { category = it.take(80) },
                        placeholder = "Category"
                    )

                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    // 12. Google Calendar-style ReminderOffsetSelector
                    ReminderOffsetSelector(
                        offsets = offsets,
                        advance5Enabled = !allDay && options.enabled("advance5"),
                        onChange = { offsets = it }
                    )

                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    // 13. Notes
                    EditorInputRow(
                        icon = Icons.Rounded.Edit,
                        value = notes,
                        onChange = { notes = it.take(4000) },
                        placeholder = "Add description or notes",
                        singleLine = false
                    )
                }
            }
        }
    }

    if (showTimezoneDialog) {
        val commonZones = remember {
            listOf(
                ZoneId.systemDefault().id,
                "Asia/Dhaka",
                "UTC",
                "America/New_York",
                "America/Los_Angeles",
                "Europe/London",
                "Asia/Singapore",
                "Asia/Tokyo"
            ).distinct()
        }
        AlertDialog(
            onDismissRequest = { showTimezoneDialog = false },
            title = { Text("Select timezone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    commonZones.forEach { zoneId ->
                        Surface(
                            onClick = { timezone = zoneId; showTimezoneDialog = false },
                            shape = MaterialTheme.shapes.medium,
                            color = if (timezone == zoneId) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(zoneId, Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTimezoneDialog = false }) { Text("Close") } }
        )
    }

    if (showRepeatDialog) {
        AlertDialog(
            onDismissRequest = { showRepeatDialog = false },
            title = { Text("Repeat schedule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "NONE" to "Does not repeat",
                        "DAILY" to "Daily",
                        "WEEKLY" to "Weekly",
                        "MONTHLY" to "Monthly",
                        "CUSTOM" to "Custom"
                    ).forEach { (rule, label) ->
                        Surface(
                            onClick = { repeatRule = rule },
                            shape = MaterialTheme.shapes.medium,
                            color = if (repeatRule == rule) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                        }
                    }
                    if (repeatRule == "CUSTOM") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (day in DayOfWeek.entries) {
                                val mask = 1 shl (day.value - 1)
                                FilterChip(
                                    selected = days and mask != 0,
                                    onClick = { days = days xor mask },
                                    label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
                                )
                            }
                        }
                    }
                    if (repeatRule != "NONE") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(if (repeatEnd.isBlank()) "No end date" else "Ends $repeatEnd", style = MaterialTheme.typography.bodyMedium)
                            Row {
                                TextButton(onClick = {
                                    val base = repeatEnd.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: startDate.plusMonths(1)
                                    pickDate(base) { repeatEnd = it.toString() }
                                }) { Text(if (repeatEnd.isBlank()) "Set end" else "Change") }
                                if (repeatEnd.isNotBlank()) {
                                    TextButton(onClick = { repeatEnd = "" }) { Text("Clear") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRepeatDialog = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun EditorIconRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun EditorInputRow(
    icon: ImageVector,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    supporting: String? = null,
    singleLine: Boolean = true
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = if (singleLine) Modifier else Modifier.padding(top = 14.dp)
            )
            TextField(
                value = value,
                onValueChange = onChange,
                placeholder = { Text(placeholder) },
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 2,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
        }
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 40.dp, bottom = 4.dp)
            )
        }
    }
}
