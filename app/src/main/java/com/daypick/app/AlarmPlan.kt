package com.daypick.app

import java.time.Duration
import java.time.Instant
import java.util.UUID

private val History = Duration.ofDays(7).toMillis()
private val LateReminder = Duration.ofMinutes(5).toMillis()
private val LateSnooze = Duration.ofHours(1).toMillis()

internal data class AlarmPlan(
    val arm: List<AlarmRecord>,
    val cancel: List<AlarmRecord>,
    val defer: List<AlarmRecord>
)

internal fun planAlarms(
    entries: List<Entry>,
    existing: List<AlarmRecord>,
    now: Long,
    capacity: Int = 350,
    calendarUnavailable: Boolean = false
): AlarmPlan {
    val saved = existing.associateBy { it.id }
    val byEntry = entries.associateBy { it.key }
    val current = entries.flatMap { entry ->
        records(entry).filter { record ->
            val old = saved[record.id]
            old?.delivered != true && (record.due >= now || old != null && eligible(record, entry, now))
        }
    }
    val retained = existing.filter {
        !it.delivered && (when {
            calendarUnavailable && it.entryKey.startsWith("calendar:") -> it.due >= now - LateSnooze
            it.kind != "event" -> eligible(it, byEntry[it.entryKey], now)
            else -> false
        })
    }
    val arm = (current + retained).sortedWith(compareBy<AlarmRecord> { it.due }.thenBy { it.id }).take(capacity)
    val kept = arm.mapTo(mutableSetOf()) { it.id }
    val deferred = retained.filter { it.id !in kept }
    deferred.mapTo(kept) { it.id }
    val cancel = existing.filter { record ->
        when {
            record.delivered -> record.due < now - History
            record.id in kept -> false
            else -> true
        }
    }
    return AlarmPlan(arm, cancel, deferred)
}

internal fun eligible(record: AlarmRecord, entry: Entry?, now: Long): Boolean {
    if (record.kind == "test") return now <= record.due + LateReminder
    if (entry?.key != record.entryKey || entry.start.toEpochMilli() != record.start) return false
    return when (record.kind) {
        "snooze" -> now <= record.due + LateSnooze
        else -> records(entry).any { it.id == record.id } &&
            (now < entry.end.toEpochMilli() || now <= record.due + LateReminder)
    }
}

internal fun snoozedAlarm(record: AlarmRecord, due: Long) = record.copy(
    id = "snooze:${UUID.nameUUIDFromBytes(record.id.toByteArray(Charsets.UTF_8))}",
    due = due,
    kind = if (record.kind == "test") "test" else "snooze",
    delivered = false
)

internal data class AlarmRegistration(val due: Long, val exactRequested: Boolean)

internal fun registrationFor(record: AlarmRecord, exact: Boolean) = AlarmRegistration(record.due, exact)

fun records(entry: Entry): List<AlarmRecord> = entry.offsets.distinct().map { offset ->
    val start = entry.start.toEpochMilli()
    val due = start - offset * 60_000L
    AlarmRecord("${entry.key}:$offset:$due", entry.key, start, due)
}

internal fun reminderImportance(floatingShown: Boolean) =
    if (floatingShown) android.app.NotificationManager.IMPORTANCE_LOW else android.app.NotificationManager.IMPORTANCE_HIGH
