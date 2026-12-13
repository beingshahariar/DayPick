package com.daypick.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.*
import java.time.format.DateTimeFormatter

private val Context.preferences by preferencesDataStore("daypick")
class Preferences(private val context: Context) {
    val state = context.preferences.data.map { values ->
        Options(values.asMap().mapKeys { it.key.name }.mapValues { it.value.toString() })
    }
    suspend fun set(key: String, value: String) {
        context.preferences.edit { it[stringPreferencesKey(key)] = value }
    }
}
data class Options(val values: Map<String, String> = emptyMap()) {
    operator fun get(key: String): String = values[key] ?: when (key) {
        "theme", "clock" -> "System"
        "palette" -> "Tonal Spot"
        "seed" -> "297C82"
        "popup", "alert" -> "5"
        "popupHeight" -> "50"
        "motionProfile" -> "Smooth"
        "tileDisplay" -> "Event"
        "snooze" -> "10"
        "corner" -> "24"
        "font", "speed" -> "100"
        "position" -> "Bottom"
        "icons" -> "Rounded"
        else -> ""
    }
    fun enabled(key: String): Boolean = values[key]?.toBooleanStrictOrNull()
        ?: (key in listOf(
            "dynamic", "auto", "swipe", "outside", "haptic", "sound", "vibrate", "private",
            "advance5", "followCalendar", "autoClearTest"
        ))
    fun number(key: String): Int = get(key).toIntOrNull() ?: when (key) {
        "popupHeight" -> 50
        "snooze" -> 10
        "corner" -> 24
        "font", "speed" -> 100
        else -> 5
    }
    fun heightFraction(): Float = (number("popupHeight").coerceIn(35, 85)) / 100f
    fun calendar(id: Long) = !values["calendar.$id"].equals("false")
}

@Entity
data class Plan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val date: String,
    val start: String,
    val end: String,
    val days: Int = 0,
    val routine: Boolean = false,
    val active: Boolean = true,
    val complete: Boolean = false,
    val offsets: String = "",
    val priority: String = "Normal",
    val category: String = "",
    val notes: String = ""
) {
    fun minutes() = offsets.split(',').mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 0..10080 }.distinct().sortedDescending()

    fun occurrence(day: LocalDate, zone: ZoneId): Entry? {
        if (routine) {
            if (!active || day < LocalDate.parse(date) || days and (1 shl (day.dayOfWeek.value - 1)) == 0) return null
        } else if (complete || day.toString() != date) return null
        val from = LocalTime.parse(start)
        val until = LocalTime.parse(end)
        val begins = day.atTime(from).atZone(zone).toInstant()
        val lastDay = if (routine && until < from) day.plusDays(1) else day
        val ends = lastDay.atTime(until).atZone(zone).toInstant().coerceAtLeast(begins.plusSeconds(60))
        return Entry("local:$id:$day", title, begins, ends, false, "", if (routine) "Routine" else "Task",
            notes, minutes())
    }
}

data class Entry(
    val key: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val location: String,
    val source: String,
    val notes: String,
    val offsets: List<Int>,
    val eventId: Long? = null,
    val originalStart: Long = start.toEpochMilli(),
    val originalEnd: Long = end.toEpochMilli()
) {
    val isLocalTask: Boolean get() = eventId == null && key.startsWith("local:") && source == "Task"

    fun time(clock: String, system24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        if (allDay) return "All day"
        val pattern = if (clock == "24-hour" || clock == "System" && system24) "HH:mm" else "h:mm a"
        val formatter = DateTimeFormatter.ofPattern(pattern).withZone(zone)
        return formatter.format(start) + if (isLocalTask) "" else " – " + formatter.format(end)
    }

    fun compactSource(): String {
        if (source.isBlank()) return ""
        return if ('@' in source) "Calendar" else source
    }
}

@Entity
data class AlarmRecord(
    @PrimaryKey val id: String,
    val entryKey: String,
    val start: Long,
    val due: Long,
    val kind: String = "event",
    val delivered: Boolean = false
)

@Dao
interface Storage {
    @Query("SELECT * FROM Plan ORDER BY date, start, id") fun observePlans(): Flow<List<Plan>>
    @Query("SELECT * FROM Plan ORDER BY date, start, id") suspend fun plans(): List<Plan>
    @Upsert suspend fun save(plan: Plan)
    @Insert suspend fun importPlans(plans: List<Plan>)
    @Delete suspend fun remove(plan: Plan)
    @Query("SELECT * FROM AlarmRecord") suspend fun alarms(): List<AlarmRecord>
    @Query("SELECT * FROM AlarmRecord WHERE id = :id") suspend fun alarm(id: String): AlarmRecord?
    @Upsert suspend fun saveAlarm(record: AlarmRecord)
    @Query("DELETE FROM AlarmRecord WHERE id = :id") suspend fun removeAlarm(id: String)
    @Query("UPDATE AlarmRecord SET delivered = 1 WHERE id = :id AND delivered = 0")
    suspend fun claim(id: String): Int
}

@Database(entities = [Plan::class, AlarmRecord::class], version = 1, exportSchema = true)
abstract class DayDatabase : RoomDatabase() {
    abstract fun storage(): Storage
}

fun Instant.date(zone: ZoneId = ZoneId.systemDefault()): LocalDate = atZone(zone).toLocalDate()
fun LocalDate.instant(zone: ZoneId = ZoneId.systemDefault()): Instant = atStartOfDay(zone).toInstant()
fun Entry.on(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()) =
    start < day.plusDays(1).instant(zone) && end > day.instant(zone)

fun remaining(now: Instant, start: Instant): String {
    val minutes = (Duration.between(now, start).seconds.coerceAtLeast(0) + 59) / 60
    return when {
        minutes == 0L -> "Now"
        minutes < 60 -> "In $minutes min"
        minutes < 1440 -> "In ${minutes / 60}h ${minutes % 60}m"
        else -> "In ${minutes / 1440}d ${minutes % 1440 / 60}h"
    }
}

fun reminderCountdownLabel(now: Instant, start: Instant, end: Instant): String {
    if (now >= end) return "ENDED"
    if (now >= start) return "IN PROGRESS"
    val minutes = (Duration.between(now, start).seconds.coerceAtLeast(0) + 59) / 60
    return when {
        minutes <= 0L -> "NOW"
        minutes < 60L -> "$minutes MIN LEFT"
        minutes < 1440L -> {
            val h = minutes / 60
            val m = minutes % 60
            if (m == 0L) "${h}H LEFT" else "${h}H ${m}M LEFT"
        }
        else -> "${minutes / 1440}D LEFT"
    }
}

data class DaySummary(val overlaps: Int, val gaps: List<Long>)
fun summarize(items: List<Entry>): DaySummary {
    var conflicts = 0
    val gaps = mutableListOf<Long>()
    var lastEnd: Instant? = null
    for (item in items.filterNot { it.allDay || it.isLocalTask }.sortedBy { it.start }) {
        val previous = lastEnd
        if (previous != null) {
            if (item.start < previous) conflicts++
            else Duration.between(previous, item.start).toMinutes().takeIf { it > 0 }?.let(gaps::add)
        }
        lastEnd = maxOf(previous ?: item.end, item.end)
    }
    return DaySummary(conflicts, gaps)
}
