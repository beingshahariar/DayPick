package com.daypick.app

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

suspend fun exportPlans(app: DayPick, uri: Uri): Int = withContext(Dispatchers.IO) {
    val plans = app.storage.plans()
    val rows = JSONArray()
    for (plan in plans) rows.put(JSONObject().apply {
        put("title", plan.title); put("date", plan.date); put("start", plan.start); put("end", plan.end)
        put("days", plan.days); put("routine", plan.routine); put("active", plan.active)
        put("complete", plan.complete); put("offsets", plan.offsets); put("priority", plan.priority)
        put("category", plan.category); put("notes", plan.notes)
        put("allDay", plan.allDay); put("endDate", plan.endDate); put("timezone", plan.timezone)
        put("people", plan.people); put("meetingUrl", plan.meetingUrl); put("location", plan.location)
        put("repeatRule", plan.repeatRule); put("repeatEnd", plan.repeatEnd)
        put("allDayReminderTime", plan.allDayReminderTime)
    })
    val backup = JSONObject().put("version", 1).put("plans", rows).toString(2)
    requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(backup) }
    plans.size
}

suspend fun restorePlans(app: DayPick, uri: Uri): Int = withContext(Dispatchers.IO) {
    val limit = 8 * 1024 * 1024
    val bytes = requireNotNull(app.contentResolver.openInputStream(uri)).use { it.readNBytes(limit + 1) }
    require(bytes.size <= limit)
    val document = JSONObject(bytes.toString(Charsets.UTF_8))
    require(document.getInt("version") == 1)
    val rows = document.getJSONArray("plans")
    require(rows.length() <= 10_000)
    val plans = (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        val title = row.getString("title").trim()
        val date = LocalDate.parse(row.getString("date"))
        val start = LocalTime.parse(row.getString("start"))
        val end = LocalTime.parse(row.getString("end"))
        val days = row.getInt("days")
        val routine = row.getBoolean("routine")
        val offsets = row.getString("offsets")
        val priority = row.getString("priority")
        val category = row.getString("category")
        val notes = row.getString("notes")
        require(title.length in 1..180 && category.length <= 80 && notes.length <= 4000)
        require(priority in listOf("Low", "Normal", "High"))
        require(if (routine) days in 1..127 && start != end else days == 0)
        require(offsets.length <= 120 && (offsets.isBlank() || offsets.split(',').all { it.trim().toIntOrNull() in 0..10080 }))
        Plan(title = title, date = date.toString(), start = start.toString(), end = end.toString(),
            days = days, routine = routine, active = row.getBoolean("active"), complete = row.getBoolean("complete"),
            offsets = offsets, priority = priority, category = category, notes = notes,
            allDay = row.optBoolean("allDay", false),
            endDate = row.optString("endDate", ""),
            timezone = row.optString("timezone", ""),
            people = row.optString("people", "").take(500),
            meetingUrl = row.optString("meetingUrl", "").take(500),
            location = row.optString("location", "").take(300),
            repeatRule = row.optString("repeatRule", ""),
            repeatEnd = row.optString("repeatEnd", ""),
            allDayReminderTime = row.optString("allDayReminderTime", ""))
    }
    app.storage.importPlans(plans)
    plans.size
}
