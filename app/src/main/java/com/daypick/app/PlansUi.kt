package com.daypick.app

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.*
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
                            val description = if (routines) DayOfWeek.entries.filter {
                                plan.days and (1 shl (it.value - 1)) != 0
                            }.joinToString(" · ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) } +
                                "  ${plan.start}–${plan.end}"
                            else listOf(plan.date, plan.start, plan.priority, plan.category)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            Text(description, style = MaterialTheme.typography.bodySmall)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanEditor(routine: Boolean, existing: Plan?, initial: LocalDate, close: () -> Unit, save: (Plan) -> Unit) {
    val context = LocalContext.current
    val options = LocalOptions.current
    val use24 = options["clock"] == "24-hour" ||
        options["clock"] == "System" && android.text.format.DateFormat.is24HourFormat(context)
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var date by remember { mutableStateOf(existing?.date?.let(LocalDate::parse) ?: initial) }
    var start by remember { mutableStateOf(existing?.start?.let(LocalTime::parse) ?: LocalTime.of(9, 0)) }
    var end by remember { mutableStateOf(existing?.end?.let(LocalTime::parse) ?: LocalTime.of(10, 0)) }
    var days by remember { mutableIntStateOf(existing?.days ?: 31) }
    var offsets by remember { mutableStateOf(existing?.offsets.orEmpty()) }
    var priority by remember { mutableStateOf(existing?.priority ?: "Normal") }
    var category by remember { mutableStateOf(existing?.category.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    val offsetsValid = offsets.isBlank() || offsets.split(',').all { it.trim().toIntOrNull() in 0..10080 }
    fun timePicker(value: LocalTime, update: (LocalTime) -> Unit) {
        TimePickerDialog(context, { _, hour, minute -> update(LocalTime.of(hour, minute)) }, value.hour, value.minute, use24).show()
    }

    AlertDialog(onDismissRequest = close, title = { Text(
        (if (existing == null) "New " else "Edit ") + if (routine) "routine" else "task") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(title, { title = it.take(180) }, label = { Text("Title") }, singleLine = true)
            if (!routine) {
                FilledTonalButton(onClick = {
                    DatePickerDialog(context, { _, year, month, day -> date = LocalDate.of(year, month + 1, day) },
                        date.year, date.monthValue - 1, date.dayOfMonth).show()
                }) { Text("Due date · $date") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = { timePicker(start) { start = it } }) {
                    Text((if (routine) "Start" else "Due time") + " · $start")
                }
                if (routine) FilledTonalButton(onClick = { timePicker(end) { end = it } }) { Text("End · $end") }
            }
            if (routine) {
                Text("Repeats on")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    FilterChip(days == 127, { days = 127 }, label = { Text("Daily") })
                    FilterChip(days == 31, { days = 31 }, label = { Text("Weekdays") })
                    for (day in DayOfWeek.entries) {
                        val mask = 1 shl (day.value - 1)
                        FilterChip(days and mask != 0, { days = days xor mask },
                            label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) })
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (value in listOf("Low", "Normal", "High")) {
                        FilterChip(priority == value, { priority = value }, label = { Text(value) })
                    }
                }
                OutlinedTextField(category, { category = it.take(80) }, label = { Text("Category") }, singleLine = true)
            }
            OutlinedTextField(offsets, { offsets = it.take(120) }, label = { Text("Reminder minutes before") },
                supportingText = { Text("Separate offsets with commas. Use 0 for the start time.") }, isError = !offsetsValid)
            OutlinedTextField(notes, { notes = it.take(4000) }, label = { Text("Notes") }, minLines = 2)
        }
    }, confirmButton = {
        Button(enabled = title.isNotBlank() && offsetsValid && (!routine || days != 0 && start != end), onClick = {
            save(Plan(existing?.id ?: 0, title.trim(), date.toString(), start.toString(),
                (if (routine) end else start).toString(), if (routine) days else 0, routine,
                existing?.active ?: true, existing?.complete ?: false, offsets.trim(), priority, category.trim(), notes.trim()))
        }) { Text("Save") }
    }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
