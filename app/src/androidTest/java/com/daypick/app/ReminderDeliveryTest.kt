package com.daypick.app

import android.app.Notification
import android.app.NotificationManager
import android.app.KeyguardManager
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class ReminderDeliveryTest {
    @Test fun supportedOffsetsAndAutomaticFiveMinutesDeliverNativeNotifications() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DayPick
        assumeTrue("Requires notification and exact-alarm access on the isolated emulator", app.reminders.canNotify && app.reminders.exact)
        val notifications = app.getSystemService(NotificationManager::class.java)
        val original = app.options.state.first()
        val settings = mapOf("overlay" to "false", "followCalendar" to "false", "advance5" to "true", "atStart" to "true")
        val prefix = "QA delivery ${System.nanoTime()}"
        val offsets = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 7)
        val due = Instant.now().plusSeconds(25).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val zone = ZoneId.systemDefault()
        val titles = offsets.map { "$prefix $it" }.toSet() + listOf("$prefix advance", "$prefix start")
        try {
            settings.forEach { (key, value) -> app.options.set(key, value) }
            suspend fun save(title: String, from: Instant, minutes: String) {
                val start = from.atZone(zone)
                app.storage.save(Plan(title = title, date = start.toLocalDate().toString(),
                    start = start.toLocalTime().toString(), end = start.toLocalTime().toString(),
                    timezone = zone.id, offsets = minutes))
            }
            for (offset in offsets) save("$prefix $offset", due.plusSeconds(offset * 60L), offset.toString())
            save("$prefix advance", due.plusSeconds(300), "")
            save("$prefix start", due, "")
            app.reminders.reconcile()
            val plans = app.storage.plans().filter { it.title in titles }
            val ids = plans.map { "local:${it.id}:${it.date}" }.toSet()
            val records = app.storage.alarms().filter { it.entryKey in ids && it.due == due.toEpochMilli() }
            assertEquals(titles.size, records.size)
            assertEquals(1, records.count { it.kind == "advance5" })
            withTimeout(55_000) {
                while (notifications.activeNotifications.count {
                    it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() in titles
                } != titles.size) delay(250)
            }
            assertTrue(records.all { app.storage.alarm(it.id)?.delivered == true })
        } finally {
            app.storage.plans().filter { it.title in titles }.forEach { app.storage.remove(it) }
            settings.keys.forEach { key -> app.options.set(key, original[key]) }
            app.reminders.reconcile()
            notifications.activeNotifications.filter {
                it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() in titles
            }.forEach { notifications.cancel(it.tag, it.id) }
        }
    }

    @Test fun eventStartShowsAnOverlayAtTheScheduledTime() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as DayPick
        val power = app.getSystemService(PowerManager::class.java)
        assumeTrue("Requires notification, overlay and exact-alarm access on an unlocked test device",
            app.reminders.canNotify && app.reminders.exact && Settings.canDrawOverlays(app) && power.isInteractive &&
                !app.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText() }

        val original = app.options.state.first()
        val settings = mapOf("overlay" to "true", "advance5" to "false", "atStart" to "true",
            "alert" to "5", "auto" to "true", "keepNotification" to "false")
        val title = "QA at start ${System.nanoTime()}"
        val start = Instant.now().plusSeconds(22).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).atZone(ZoneId.systemDefault())
        val expected = start.toInstant().toEpochMilli()
        try {
            settings.forEach { (key, value) -> app.options.set(key, value) }
            app.storage.save(Plan(title = title, date = start.toLocalDate().toString(),
                start = start.toLocalTime().toString(), end = start.toLocalTime().toString(), timezone = start.zone.id))
            app.reminders.reconcile()
            val plan = app.storage.plans().single { it.title == title }
            val due = app.storage.alarms().single { it.entryKey == "local:${plan.id}:${plan.date}" }
            assertEquals(expected, due.due)
            assertTrue(!due.delivered)
            withTimeout(50_000) {
                while (app.storage.alarm(due.id)?.delivered != true ||
                    !shell("dumpsys window windows").contains("Day Pick reminder")) delay(200)
            }
            val delayMillis = System.currentTimeMillis() - expected
            assertTrue("Overlay observed $delayMillis ms after start", delayMillis in 0..5_000)
        } finally {
            app.storage.plans().filter { it.title == title }.forEach { app.storage.remove(it) }
            settings.keys.forEach { key -> app.options.set(key, original[key]) }
            app.reminders.reconcile()
        }
    }
}
