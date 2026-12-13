package com.daypick.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val PresetOffsets = listOf(
    0 to "At start time",
    5 to "5 minutes before",
    10 to "10 minutes before",
    15 to "15 minutes before",
    30 to "30 minutes before",
    60 to "1 hour before",
    120 to "2 hours before",
    1440 to "1 day before"
)

fun formatReminderOffset(minutes: Int): String = when {
    minutes == 0 -> "At start time"
    minutes == 60 -> "1 hour before"
    minutes == 1440 -> "1 day before"
    minutes % 1440 == 0 && minutes > 0 -> "${minutes / 1440} days before"
    minutes % 60 == 0 && minutes > 0 -> "${minutes / 60} hours before"
    else -> "$minutes minutes before"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderOffsetSelector(
    offsets: List<Int>,
    advance5Enabled: Boolean,
    onChange: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var customOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (offsets.isEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { editingIndex = null; pickerOpen = true }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    Icons.Rounded.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Add notification",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            offsets.forEachIndexed { index, minutes ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editingIndex = index; pickerOpen = true }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(
                        Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = if (index == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Text(
                        formatReminderOffset(minutes),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    IconButton(
                        onClick = { onChange(offsets.filterIndexed { i, _ -> i != index }) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove ${formatReminderOffset(minutes)}",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { editingIndex = null; pickerOpen = true }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Add reminder",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (advance5Enabled && 5 !in offsets) {
            Text(
                "Automatic 5-minute advance reminder is also active for timed items.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 40.dp, bottom = 4.dp)
            )
        }
    }

    fun applySelection(minutes: Int) {
        val clamped = minutes.coerceIn(0, 10080)
        val updated = if (editingIndex != null) {
            offsets.toMutableList().apply { set(editingIndex!!, clamped) }
        } else {
            offsets + clamped
        }
        onChange(updated.distinct().sortedDescending())
        pickerOpen = false
        customOpen = false
        editingIndex = null
    }

    if (pickerOpen && !customOpen) {
        AlertDialog(
            onDismissRequest = { pickerOpen = false; editingIndex = null },
            title = { Text(if (editingIndex != null) "Edit reminder" else "Add reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PresetOffsets.forEach { (mins, label) ->
                        val already = mins in offsets && editingIndex?.let { offsets.getOrNull(it) != mins } ?: true
                        Surface(
                            onClick = { if (!already) applySelection(mins) },
                            shape = MaterialTheme.shapes.medium,
                            color = if (already) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    label,
                                    color = if (already) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                )
                                if (already) Text("Added", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    Surface(
                        onClick = { customOpen = true },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        Text(
                            "Custom…",
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerOpen = false; editingIndex = null }) { Text("Cancel") }
            }
        )
    }

    if (customOpen) {
        var amount by remember { mutableStateOf("15") }
        var unit by remember { mutableStateOf("Minutes") }
        val num = amount.toIntOrNull()
        val totalMinutes = when (unit) {
            "Hours" -> num?.times(60)
            "Days" -> num?.times(1440)
            else -> num
        }
        val valid = totalMinutes != null && totalMinutes in 0..10080
        AlertDialog(
            onDismissRequest = { customOpen = false; pickerOpen = false; editingIndex = null },
            title = { Text("Custom reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it.filter(Char::isDigit).take(4) },
                        label = { Text("Value") },
                        singleLine = true,
                        isError = !valid,
                        supportingText = { if (!valid) Text("Enter 0 to 10,080 minutes (7 days max).") }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Minutes", "Hours", "Days").forEach { option ->
                            FilterChip(
                                selected = unit == option,
                                onClick = { unit = option },
                                label = { Text(option) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = valid, onClick = { applySelection(totalMinutes!!) }) { Text("Done") }
            },
            dismissButton = {
                TextButton(onClick = { customOpen = false }) { Text("Back") }
            }
        )
    }
}
