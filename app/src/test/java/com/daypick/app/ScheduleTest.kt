package com.daypick.app

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ScheduleTest {
    @Test fun sundayOvernightRoutineBelongsToBothDays() {
        val sunday = LocalDate.of(2026, 12, 13)
        val routine = Plan(title = "Study", date = sunday.toString(), start = "23:00", end = "01:00",
            days = 64, routine = true, offsets = "30, 30, 0")
        val entry = requireNotNull(routine.occurrence(sunday, ZoneOffset.UTC))
        assertTrue(entry.on(sunday, ZoneOffset.UTC))
        assertTrue(entry.on(sunday.plusDays(1), ZoneOffset.UTC))
        assertFalse(entry.on(sunday.plusDays(2), ZoneOffset.UTC))
        assertNull(routine.occurrence(sunday.plusDays(1), ZoneOffset.UTC))
        assertEquals(listOf(30, 0), entry.offsets)
        assertNull(routine.copy(active = false).occurrence(sunday, ZoneOffset.UTC))
    }

    @Test fun reminderIdentityIncludesOccurrenceAndOffset() {
        val day = LocalDate.of(2026, 12, 14)
        val task = Plan(id = 7, title = "Study", date = day.toString(), start = "11:11", end = "11:11",
            offsets = "60,30,5,5")
        val entry = requireNotNull(task.occurrence(day, ZoneOffset.UTC))
        val alarms = records(entry)
        assertEquals(3, alarms.map { it.id }.toSet().size)
        assertEquals(listOf("10:11:00Z", "10:41:00Z", "11:06:00Z"),
            alarms.map { Instant.ofEpochMilli(it.due).toString().substringAfter('T') })
        assertEquals(alarms, records(entry))
        assertNotEquals(alarms.first().id, records(entry.copy(start = entry.start.plusSeconds(3600))).first().id)
    }

    @Test fun datesCrossYearAndAccountForDaylightSaving() {
        val zone = ZoneId.of("America/New_York")
        val midnight = LocalDate.of(2026, 12, 31).plusDays(1)
        assertEquals(LocalDate.of(2027, 1, 1), midnight.instant(zone).date(zone))
        val date = LocalDate.of(2026, 3, 8)
        assertEquals(23L, Duration.between(date.instant(zone), date.plusDays(1).instant(zone)).toHours())
    }

    @Test fun allDayBoundaryIsExclusive() {
        val day = LocalDate.of(2026, 12, 14)
        val entry = Entry("all-day", "Holiday", day.instant(ZoneOffset.UTC),
            day.plusDays(1).instant(ZoneOffset.UTC), true, "", "Calendar", "", emptyList())
        assertTrue(entry.on(day, ZoneOffset.UTC))
        assertFalse(entry.on(day.plusDays(1), ZoneOffset.UTC))
    }

    @Test fun scheduleGapsUseEndOfOverlappingBlock() {
        fun event(key: String, start: Long, end: Long) =
            Entry(key, key, Instant.ofEpochSecond(start), Instant.ofEpochSecond(end),
                false, "", "Calendar", "", emptyList())
        assertEquals(DaySummary(1, listOf(5L)), summarize(listOf(
            event("a", 0, 600), event("b", 120, 180), event("c", 900, 1200))))
    }

    @Test fun customPalettesGenerateAccessibleDistinctRoles() {
        val seed = 0xff297c82.toInt()
        for (dark in listOf(false, true)) {
            val schemes = Palettes.map { colors(seed, it, dark) }
            assertEquals(9, schemes.size)
            assertTrue(schemes.map { it.primary to it.tertiary }.toSet().size >= 6)
            for (scheme in schemes) {
                val foreground = scheme.onPrimary.luminance()
                val background = scheme.primary.luminance()
                assertTrue((maxOf(foreground, background) + 0.05f) /
                    (minOf(foreground, background) + 0.05f) >= 4.5f)
            }
        }
    }

    @Test fun optionsKeepDefaultPermissionAndTimerBehavior() {
        val defaults = Options()
        assertEquals(5, defaults.number("popup"))
        assertTrue(defaults.enabled("outside"))
        assertFalse(defaults.enabled("overlay"))
        assertTrue(defaults.calendar(9))
        val configured = Options(mapOf("auto" to "false", "calendar.9" to "false", "popup" to "Manual"))
        assertFalse(configured.enabled("auto"))
        assertFalse(configured.calendar(9))
        assertEquals("Manual", configured["popup"])
    }

    @Test fun softDarkTonalSurfacesLiftNearBlackWhilePreservingAmoledAndHierarchy() {
        val base = colors(0xff297c82.toInt(), "Tonal Spot", dark = true)
        val softened = softenDarkTonalSurfaces(base, dark = true, amoled = false)
        assertTrue(softened.surface.luminance() > base.surface.luminance())
        assertTrue(softened.surfaceContainerHigh.luminance() > softened.surfaceContainer.luminance())
        assertTrue(softened.surfaceContainer.luminance() > softened.surface.luminance())

        val amoled = softenDarkTonalSurfaces(base, dark = true, amoled = true)
        assertEquals(androidx.compose.ui.graphics.Color.Black, amoled.surface)
        assertEquals(androidx.compose.ui.graphics.Color.Black, amoled.background)
    }
}
