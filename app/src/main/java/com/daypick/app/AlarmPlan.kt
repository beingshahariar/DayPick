package com.daypick.app

import java.time.Duration
import java.util.UUID

private val History = Duration.ofDays(7).toMillis()
private val LateReminder = Duration.ofMinutes(5).toMillis()
private val LateSnooze = Duration.ofHours(1).toMillis()

internal data class AlarmPlan(
    val arm: List<AlarmRecord>,
    val cancel: List<AlarmRecord>,
    val defer: List<AlarmRecord>
)

internal fun effectiveOffsets(
    entry: Entry,
    followCalendar: Boolean = true,
    advance5: Boolean = false,
    atStart: Boolean = false
): List<Int> {
    val base = configuredOffsets(entry, followCalendar)
    val automatic = if (entry.allDay) emptyList() else buildList {
        if (advance5) add(5)
        if (atStart) add(0)
    }
    return (base + automatic).distinct().sortedDescending()
}

private fun configuredOffsets(entry: Entry, followCalendar: Boolean) =
    if (followCalendar || entry.eventId == null) entry.offsets else emptyList()

internal fun planAlarms(
    entries: List<Entry>,
    existing: List<AlarmRecord>,
    now: Long,
    capacity: Int = 350,
    calendarUnavailable: Boolean = false,
    followCalendar: Boolean = true,
    advance5: Boolean = false,
    atStart: Boolean = false
): AlarmPlan {
    val saved = existing.associateBy { it.id }
    val byEntry = entries.associateBy { it.key }
    val current = entries.flatMap { entry ->
        records(entry, followCalendar, advance5, atStart).filter { record ->
            val old = saved[record.id]
            old?.delivered != true && (record.due >= now || old != null && eligible(record, entry, now, followCalendar, advance5, atStart))
        }
    }
    val retained = existing.filter {
        !it.delivered && (when {
            calendarUnavailable && it.entryKey.startsWith("calendar:") -> it.due >= now - LateSnooze
            it.kind == "snooze" || it.kind == "test" -> eligible(it, byEntry[it.entryKey], now, followCalendar, advance5, atStart)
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

internal fun eligible(
    record: AlarmRecord,
    entry: Entry?,
    now: Long,
    followCalendar: Boolean = true,
    advance5: Boolean = false,
    atStart: Boolean = false
): Boolean {
    if (record.kind == "test") return now <= record.due + LateReminder
    if (entry?.key != record.entryKey || entry.start.toEpochMilli() != record.start) return false
    return when (record.kind) {
        "snooze" -> now <= record.due + LateSnooze
        else -> records(entry, followCalendar, advance5, atStart).any { it.id == record.id } &&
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

fun records(
    entry: Entry,
    followCalendar: Boolean = true,
    advance5: Boolean = false,
    atStart: Boolean = false
): List<AlarmRecord> {
    if (entry.allDay && entry.eventId == null && entry.reminderAnchor == null) {
        return emptyList()
    }
    val start = entry.start.toEpochMilli()
    val anchor = (entry.reminderAnchor ?: entry.start).toEpochMilli()
    val configured = configuredOffsets(entry, followCalendar)
    return effectiveOffsets(entry, followCalendar, advance5, atStart).map { offset ->
        val due = anchor - offset * 60_000L
        val kind = if (offset == 5 && offset !in configured) "advance5" else "event"
        AlarmRecord("${entry.key}:$offset:$due", entry.key, start, due, kind)
    }
}

internal fun reminderImportance(floatingShown: Boolean) =
    if (floatingShown) android.app.NotificationManager.IMPORTANCE_LOW else android.app.NotificationManager.IMPORTANCE_HIGH
