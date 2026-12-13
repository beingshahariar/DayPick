package com.daypick.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.*
import kotlin.coroutines.coroutineContext

data class CalendarSource(val id: Long, val name: String, val account: String)
interface ScheduleSource {
    suspend fun entries(from: LocalDate, until: LocalDate, options: Options): List<Entry>
}

internal class CalendarReadUnavailable(cause: Throwable? = null) : Exception(cause)

class DeviceCalendar(private val context: Context) : ScheduleSource {
    val granted get() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    private val resolver get() = context.contentResolver

    suspend fun sources(): List<CalendarSource> = withContext(Dispatchers.IO) {
        if (!granted) return@withContext emptyList()
        runCatching {
            resolver.query(Calendars.CONTENT_URI,
                arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME),
                null, null, Calendars.CALENDAR_DISPLAY_NAME)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(CalendarSource(cursor.getLong(0),
                        cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty()))
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun entries(from: LocalDate, until: LocalDate, options: Options): List<Entry> =
        withContext(Dispatchers.IO) {
            if (!granted) return@withContext emptyList()
            try {
                load(from, until, options)
            } catch (failure: SecurityException) {
                if (granted) throw CalendarReadUnavailable(failure)
                emptyList()
            } catch (failure: SQLiteException) {
                throw CalendarReadUnavailable(failure)
            } catch (failure: IllegalArgumentException) {
                throw CalendarReadUnavailable(failure)
            } catch (failure: IllegalStateException) {
                throw CalendarReadUnavailable(failure)
            }
        }

    private suspend fun load(from: LocalDate, until: LocalDate, options: Options): List<Entry> {
        val zone = ZoneId.systemDefault()
        val startOfWindow = from.instant(zone)
        val endOfWindow = until.instant(zone)
        val calendars = mutableMapOf<Long, String>()
        resolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) calendars[cursor.getLong(0)] = cursor.getString(1).orEmpty()
        } ?: throw CalendarReadUnavailable()
        val uri = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, from.minusDays(1).instant(zone).toEpochMilli())
        ContentUris.appendId(uri, until.plusDays(1).instant(zone).toEpochMilli())
        val columns = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Events.TITLE,
            Events.ALL_DAY, Events.EVENT_LOCATION, Events.CALENDAR_ID, Events.DESCRIPTION, Events.HAS_ALARM,
            Events.ORIGINAL_ID)
        val context = coroutineContext
        val instances: List<ProviderInstance> = resolver.query(uri.build(), columns, "${Events.STATUS} IS NULL OR ${Events.STATUS} != ?",
            arrayOf(Events.STATUS_CANCELED.toString()), Instances.BEGIN)?.use { cursor ->
            buildList<ProviderInstance> {
                while (cursor.moveToNext()) {
                    context.ensureActive()
                    val calendar = cursor.getLong(6)
                    if (!options.calendar(calendar)) continue
                    val id = cursor.getLong(0)
                    val rawStart = cursor.getLong(1)
                    val rawEnd = cursor.getLong(2)
                    val allDay = cursor.getInt(4) == 1
                    val starts = calendarInstant(rawStart, allDay, zone)
                    val ends = calendarInstant(rawEnd, allDay, zone).coerceAtLeast(starts.plusSeconds(1))
                    if (starts >= endOfWindow || ends <= startOfWindow) continue
                    val entry = Entry("calendar:$id:$rawStart", cursor.getString(3)?.ifBlank { null } ?: "Untitled event",
                        starts, ends, allDay, cursor.getString(5).orEmpty(), calendars[calendar].orEmpty().ifBlank { "Calendar" },
                        cursor.getString(7).orEmpty(), emptyList(), id, rawStart, rawEnd)
                    add(ProviderInstance(entry, cursor.getInt(8) == 1,
                        if (cursor.isNull(9)) null else cursor.getLong(9)))
                }
            }
        } ?: throw CalendarReadUnavailable()
        val withAlarms = instances.filter { it.hasAlarm }
        val rows = readOffsets(withAlarms.flatMap { listOfNotNull(it.entry.eventId, it.originalId) }.distinct())
        return instances.map { item ->
            if (!item.hasAlarm) item.entry else item.entry.copy(offsets =
                instanceOffsets(item.entry.eventId?.let(rows::get), item.originalId?.let(rows::get)))
        }
    }

    private suspend fun readOffsets(ids: List<Long>): Map<Long, List<Int>> {
        val offsets = mutableMapOf<Long, MutableList<Int>>()
        for (chunk in ids.chunked(300)) {
            coroutineContext.ensureActive()
            val where = "${Reminders.EVENT_ID} IN (${chunk.joinToString(",") { "?" }})"
            resolver.query(Reminders.CONTENT_URI, arrayOf(Reminders.EVENT_ID, Reminders.MINUTES, Reminders.METHOD),
                where, chunk.map(Long::toString).toTypedArray(), null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val reminders = offsets.getOrPut(cursor.getLong(0)) { mutableListOf() }
                    val method = cursor.getInt(2)
                    val minutes = cursor.getInt(1)
                    if (minutes >= 0 && method in listOf(Reminders.METHOD_ALERT, Reminders.METHOD_DEFAULT)) reminders.add(minutes)
                }
            } ?: throw CalendarReadUnavailable()
        }
        return offsets
    }
}

private data class ProviderInstance(val entry: Entry, val hasAlarm: Boolean, val originalId: Long?)

internal fun calendarInstant(value: Long, allDay: Boolean, zone: ZoneId): Instant =
    Instant.ofEpochMilli(value).let { if (allDay) it.date(ZoneOffset.UTC).instant(zone) else it }

internal fun instanceOffsets(direct: List<Int>?, original: List<Int>?): List<Int> =
    (direct ?: original).orEmpty().distinct().sortedDescending()

class Schedule(private val calendar: ScheduleSource, private val plans: suspend () -> List<Plan>) : ScheduleSource {
    override suspend fun entries(from: LocalDate, until: LocalDate, options: Options): List<Entry> {
        val device = try {
            calendar.entries(from, until, options)
        } catch (_: CalendarReadUnavailable) {
            emptyList()
        }
        return orderedEntries(device + localEntries(from, until))
    }

    internal suspend fun localEntries(from: LocalDate, until: LocalDate): List<Entry> = withContext(Dispatchers.Default) {
        val zone = ZoneId.systemDefault()
        val rangeStart = from.instant(zone)
        val rangeEnd = until.instant(zone)
        buildList {
            for (plan in plans()) {
                ensureActive()
                val isRepeating = plan.routine || (plan.repeatRule.isNotBlank() && plan.repeatRule != "NONE")
                if (isRepeating) {
                    if (!plan.active || plan.complete) continue
                    val first = maxOf(from.minusDays(1), LocalDate.parse(plan.date))
                    for (day in generateSequence(first) { it.plusDays(1) }.takeWhile { it < until }) {
                        val entry = plan.occurrence(day, zone) ?: continue
                        if (entry.end > rangeStart) add(entry)
                    }
                } else {
                    val day = LocalDate.parse(plan.date)
                    if (day >= from.minusDays(1) && day < until) {
                        val entry = plan.occurrence(day, zone) ?: continue
                        if (entry.start < rangeEnd && entry.end > rangeStart) add(entry)
                    }
                }
            }
        }
    }

    suspend fun next(options: Options, now: Instant = Instant.now()): Entry? =
        entries(now.date(), now.date().plusDays(31), options).firstOrNull { it.start >= now }
}

internal fun orderedEntries(entries: List<Entry>): List<Entry> =
    entries.distinctBy { it.key }.sortedWith(compareBy<Entry> { it.start }.thenBy { it.title }.thenBy { it.key })
