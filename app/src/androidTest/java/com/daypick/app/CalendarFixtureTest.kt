package com.daypick.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CalendarFixtureTest {
    @Test fun readsRealCalendarProviderInstancesOffsetsAndFilters() = runBlocking {
        val device = DeviceCalendar(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("Requires calendar consent on the isolated QA emulator", device.granted)
        val secondary = device.sources().firstOrNull { it.name == "Day Pick QA Secondary" }
        assumeTrue("Requires the isolated disposable calendar fixture", secondary != null)
        val date = LocalDate.now()
        val until = date.plusDays(9)
        val entries = device.entries(date, until, Options())
        val timed = entries.single { it.title == "QA timed upcoming" }
        assertEquals(listOf(30, 5, 0), timed.offsets)
        assertEquals("QA fixture room", timed.location)
        assertEquals(3, entries.count { it.title == "QA daily occurrence" })
        assertEquals(2, entries.count { it.title == "QA weekly occurrence" })
        val allDay = entries.single { it.title == "QA all-day span" }
        assertTrue(allDay.allDay)
        assertTrue(allDay.on(date))
        assertTrue(allDay.on(date.plusDays(1)))
        assertFalse(allDay.on(date.plusDays(2)))
        val filtered = device.entries(date, until, Options(mapOf("calendar.${checkNotNull(secondary).id}" to "false")))
        assertFalse(filtered.any { it.title in listOf("QA weekly occurrence", "QA all-day span") })
        assertTrue(filtered.any { it.title == "QA timed upcoming" })
        Unit
    }

    @Test fun eventSourcesFollowCalendarAccountsAndFallBackToDisplayName() = runBlocking {
        val device = DeviceCalendar(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("Requires calendar consent on the isolated QA emulator", device.granted)
        assumeTrue("Requires the multi-account calendar fixture",
            device.sources().any { it.account == "daypick.primary@example.com" })
        val date = LocalDate.now()
        val entries = device.entries(date, date.plusDays(2), Options())
        assertEquals("daypick.primary@example.com",
            entries.single { it.title == "QA timed upcoming" }.calendarSourceLabel)
        assertEquals("daypick.secondary@example.com",
            entries.single { it.title == "QA weekly occurrence" }.calendarSourceLabel)
        assertEquals("Day Pick QA Local",
            entries.single { it.title == "QA calendar name fallback" }.calendarSourceLabel)
    }
}
