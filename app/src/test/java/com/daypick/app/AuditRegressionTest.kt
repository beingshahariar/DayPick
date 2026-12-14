package com.daypick.app

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.*

@OptIn(ExperimentalCoroutinesApi::class)
class AuditRegressionTest {
    private val start = Instant.parse("2026-12-14T11:11:00Z")
    private fun event(key: String = "calendar:7", time: Instant = start, offsets: List<Int> = listOf(60, 30, 5)) =
        Entry(key, key, time, time.plusSeconds(3600), false, "", "Calendar", "", offsets, 7)

    @Test fun reminderPopupShowsOnlyItsOwnOccurrenceWhileAgendaKeepsTheFullDay() {
        val day = start.date(ZoneOffset.UTC)
        val earlier = event("calendar:7:earlier", start.minusSeconds(900))
        val target = event("calendar:7:target")
        val other = event("calendar:8:other", start.plusSeconds(300)).copy(title = target.title)
        val nextDay = event("calendar:7:next", start.plusSeconds(86400))
        val entries = listOf(earlier, target, other, nextDay)

        assertEquals(listOf(earlier, target, other),
            popupAgendaForDate(entries, day, null, ZoneOffset.UTC))
        assertEquals(listOf(target),
            popupAgendaForDate(entries, day, target.key, ZoneOffset.UTC))
        assertTrue(popupAgendaForDate(entries, day.plusDays(1), target.key, ZoneOffset.UTC).isEmpty())
        assertEquals(listOf(nextDay),
            popupAgendaForDate(entries, day.plusDays(1), null, ZoneOffset.UTC))
        assertTrue(popupAgendaForDate(entries, day, "missing", ZoneOffset.UTC).isEmpty())
    }

    @Test fun reminderPreviewExcludesRealOngoingEntriesAndKeepsItsSyntheticEntry() {
        val day = start.date(ZoneOffset.UTC)
        val actual = event("calendar:7:real")
        val preview = event("preview:snooze", start.plusSeconds(300)).copy(eventId = null)
        assertEquals(listOf(preview),
            popupAgendaForDate(listOf(actual, preview), day, preview.key, ZoneOffset.UTC))
    }

    @Test fun automaticStartReminderUsesTheEventTimeWithoutDuplicatingAnExplicitOffset() {
        val calendar = event(offsets = listOf(30, 0))
        assertEquals(listOf(30, 5, 0), effectiveOffsets(calendar, advance5 = true, atStart = true))
        assertEquals(listOf(0), effectiveOffsets(calendar, followCalendar = false, atStart = true))
        assertTrue(records(calendar.copy(allDay = true, offsets = emptyList()), atStart = true).isEmpty())
        val local = calendar.copy(key = "local:7:2026-12-14", eventId = null, offsets = listOf(5, 0))
        assertEquals(listOf(5, 0), effectiveOffsets(local, followCalendar = false, atStart = true))
        val unconfigured = calendar.copy(offsets = emptyList())
        val atStart = records(unconfigured, atStart = true).single()
        assertEquals(start.toEpochMilli(), atStart.due)
        assertFalse(eligible(atStart, unconfigured, atStart.due))
        assertTrue(eligible(atStart, unconfigured, atStart.due, atStart = true))
    }

    @Test fun eventStartPresentationKeepsAdvanceAndSnoozedLabels() {
        val entry = event(offsets = listOf(10, 0))
        val (advance, atStart) = records(entry)
        assertEquals("event", reminderDisplayKind(advance, entry))
        assertEquals("start", reminderDisplayKind(atStart, entry))
        assertEquals("event", reminderDisplayKind(atStart, entry.copy(allDay = true)))
        assertEquals("snooze", reminderDisplayKind(snoozedAlarm(advance, atStart.due), entry))
        assertEquals("STARTING NOW", reminderStatusLabel("start", start, start, entry.end))
        assertEquals("IN PROGRESS", reminderStatusLabel("start", start.plusSeconds(20), start, entry.end))
        assertEquals("ENDED", reminderStatusLabel("start", entry.end, start, entry.end))
        assertEquals("5-MIN REMINDER · 5 MIN LEFT",
            reminderStatusLabel("advance5", start.minusSeconds(300), start, entry.end))
        assertEquals("SNOOZED · IN PROGRESS", reminderStatusLabel("snooze", start, start, entry.end))
    }

    @Test fun deliveredOffsetsDoNotOccupyThePendingBudget() {
        val entry = event()
        val alarms = records(entry)
        val now = start.minusSeconds(90 * 60).toEpochMilli()
        val plan = planAlarms(listOf(entry), listOf(alarms.first().copy(delivered = true)), now, 2)
        assertEquals(alarms.drop(1), plan.arm)
        assertTrue(plan.cancel.isEmpty())
    }

    @Test fun editedDeletedAndDisabledOccurrencesCancelObsoleteRecords() {
        val original = event()
        val old = records(original)
        val edited = original.copy(start = start.plusSeconds(1800))
        val snooze = snoozedAlarm(old.first(), start.toEpochMilli())
        val now = start.minusSeconds(7200).toEpochMilli()
        val plan = planAlarms(listOf(edited), old + snooze, now)
        assertEquals(old + snooze, plan.cancel)
        assertEquals(records(edited), plan.arm)
        val routine = Plan(id = 42, title = "Routine", date = "2026-12-14", start = "11:11",
            end = "12:11", days = 1, routine = true, offsets = "5")
        val pending = records(routine.occurrence(LocalDate.parse(routine.date), ZoneOffset.UTC)!!).single()
        val disabled = listOfNotNull(routine.copy(active = false).occurrence(LocalDate.parse(routine.date), ZoneOffset.UTC))
        assertEquals(listOf(pending), planAlarms(disabled, listOf(pending), now).cancel)
    }

    @Test fun simultaneousEventsKeepSeparateAlarmIdentities() {
        val entries = listOf(event("one", offsets = listOf(0, 0)), event("two", offsets = listOf(0)))
        val plan = planAlarms(entries, emptyList(), start.minusSeconds(60).toEpochMilli())
        assertEquals(listOf("one", "two"), plan.arm.map { it.entryKey })
        assertEquals(2, plan.arm.map { it.id }.toSet().size)
    }

    @Test fun pastDueRegistrationIsRetainedOnlyWhenPreviouslyRequested() {
        val entry = event(offsets = listOf(0))
        val old = records(entry).single()
        val now = start.plusSeconds(30).toEpochMilli()
        assertTrue(planAlarms(listOf(entry), emptyList(), now).arm.isEmpty())
        assertEquals(listOf(old), planAlarms(listOf(entry), listOf(old), now).arm)
        assertEquals(listOf(old), planAlarms(listOf(entry), listOf(old), start.plusSeconds(7200).toEpochMilli()).cancel)
    }

    @Test fun staleTestAlarmIsDiscardedAndRepeatedSnoozeKeepsAnIdentity() {
        val now = start.toEpochMilli()
        val old = AlarmRecord("test:old", "", now - 600_000, now - 600_000, "test")
        val plan = planAlarms(emptyList(), listOf(old), now)
        assertTrue(plan.arm.isEmpty())
        assertEquals(listOf(old), plan.cancel)
        val original = records(event()).first().copy(delivered = true)
        val one = snoozedAlarm(original, now + 600_000)
        val repeatedTap = snoozedAlarm(original, now + 602_000)
        assertEquals(one.id, repeatedTap.id)
        assertNotEquals(one.id, snoozedAlarm(one, now + 1_200_000).id)
        assertTrue(eligible(one, event(), now))
        assertFalse(eligible(one, event(time = start.plusSeconds(60)), now))
    }

    @Test fun aDeferredOneShotKeepsItsPersistentRecord() {
        val now = start.toEpochMilli()
        val oneShot = AlarmRecord("test:waiting", "", now + 30_000, now + 30_000, "test")
        val plan = planAlarms(emptyList(), listOf(oneShot), now, 0)
        assertTrue(plan.arm.isEmpty())
        assertTrue(plan.cancel.isEmpty())
        assertEquals(listOf(oneShot), plan.defer)
    }

    @Test fun exactAccessChangeRequiresRegistrationButEqualRequestsDoNot() {
        val record = records(event()).first()
        assertEquals(registrationFor(record, true), registrationFor(record.copy(), true))
        assertNotEquals(registrationFor(record, true), registrationFor(record, false))
        assertNotEquals(registrationFor(record, true), registrationFor(record.copy(due = record.due + 1), true))
    }

    @Test fun nextEventUsesSortedExpandedOccurrencesAndCalendarFilters() = runTest {
        val later = event("later", start.plusSeconds(86400))
        val sooner = event("sooner", start.plusSeconds(1200))
        val past = event("past", start.minusSeconds(3600))
        val source = object : ScheduleSource {
            override suspend fun entries(from: LocalDate, until: LocalDate, options: Options) =
                if (options.calendar(55)) listOf(later, sooner, past, later) else emptyList()
        }
        val schedule = Schedule(source) { emptyList() }
        val date = start.date()
        assertEquals(listOf(past, sooner, later), schedule.entries(date.minusDays(1), date.plusDays(3), Options()))
        assertEquals(sooner, schedule.next(Options(), start))
        assertNull(schedule.next(Options(mapOf("calendar.55" to "false")), start))
    }

    @Test fun transientCalendarFailureKeepsLocalUiAndCannotBeMistakenForDeletion() = runTest {
        val provider = object : ScheduleSource {
            override suspend fun entries(from: LocalDate, until: LocalDate, options: Options): List<Entry> =
                throw CalendarReadUnavailable()
        }
        val plan = Plan(id = 7, title = "Offline task", date = "2026-02-28", start = "11:00", end = "11:00")
        val schedule = Schedule(provider) { listOf(plan) }
        val date = LocalDate.parse(plan.date)
        assertEquals("Offline task", schedule.entries(date, date.plusDays(1), Options()).single().title)
        val localEntries = schedule.localEntries(date, date.plusDays(1))
        val providerAlarm = records(event()).first()
        val now = start.minusSeconds(7200).toEpochMilli()
        val reconciled = planAlarms(localEntries, listOf(providerAlarm), now, calendarUnavailable = true)
        assertEquals(listOf(providerAlarm), reconciled.arm)
        assertTrue(reconciled.cancel.isEmpty())
    }

    @Test fun allDayProviderDatesAndExceptionReminderOverridesKeepTheirMeaning() {
        val crossYear = Instant.parse("2026-12-31T00:00:00Z").toEpochMilli()
        val west = ZoneId.of("America/Los_Angeles")
        val east = ZoneId.of("Asia/Dhaka")
        assertEquals(LocalDate.of(2026, 12, 31), calendarInstant(crossYear, true, west).date(west))
        assertEquals(LocalDate.of(2026, 12, 31), calendarInstant(crossYear, true, east).date(east))
        assertEquals(Instant.ofEpochMilli(crossYear), calendarInstant(crossYear, false, west))
        assertEquals(listOf(60, 5), instanceOffsets(null, listOf(5, 60, 5)))
        assertEquals(emptyList<Int>(), instanceOffsets(emptyList(), listOf(60)))
        assertEquals(listOf(30), instanceOffsets(listOf(30), listOf(60)))
    }

    @Test fun leapDayAndYearNavigationUseRealCalendarBoundaries() {
        val feb = LocalDate.of(2028, 2, 28)
        assertEquals(LocalDate.of(2028, 2, 29), feb.plusDays(1))
        assertEquals(LocalDate.of(2028, 3, 1), feb.plusDays(2))
        assertEquals(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31).plusDays(1))
    }

    @Test fun calendarNamedTaskRetainsItsEndTimeAndOverlapRole() {
        val entry = event().copy(source = "Task")
        assertFalse(entry.isLocalTask)
        assertEquals("11:11 – 12:11", entry.time("24-hour", true, ZoneOffset.UTC))
        assertEquals(1, summarize(listOf(entry, entry.copy(key = "other"))).overlaps)
    }

    @Test fun everyAutomaticDurationStartsAfterEntranceAndManualNeverDismisses() = runTest {
        for (seconds in listOf(3, 4, 5, 10, 15, 30)) {
            var dismissed = false
            val state = PopupIdle(false, true, false, true, seconds.toString())
            dismissWhenIdle(state) { dismissed = true }
            assertFalse(dismissed)
            val job = launch { dismissWhenIdle(state.copy(entered = true)) { dismissed = true } }
            runCurrent()
            advanceTimeBy(seconds * 1000L - 1)
            assertFalse(dismissed)
            advanceTimeBy(1)
            runCurrent()
            assertTrue(dismissed)
            job.join()
        }
        dismissWhenIdle(PopupIdle(true, true, false, true, "Manual")) { fail("Manual mode dismissed") }
    }

    @Test fun interactionBackgroundPinAndReopeningResetTheCountdown() = runTest {
        var dismissed = 0
        val active = PopupIdle(true, true, false, true, "5")
        val states = MutableStateFlow(active)
        val job = backgroundScope.launch { states.collectLatest { dismissWhenIdle(it) { dismissed++ } } }
        runCurrent()
        advanceTimeBy(4500)
        states.value = active.copy(paused = true)
        runCurrent()
        advanceTimeBy(30_000)
        assertEquals(0, dismissed)
        states.value = active.copy(foreground = false)
        runCurrent()
        advanceTimeBy(30_000)
        assertEquals(0, dismissed)
        states.value = active.copy(entered = false)
        runCurrent()
        states.value = active
        runCurrent()
        advanceTimeBy(4999)
        assertEquals(0, dismissed)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, dismissed)
        job.cancel()
    }

    @Test fun automaticFiveMinuteAdvanceReminderAddsDeduplicatesAndSkipsAllDay() {
        val timed = event(offsets = listOf(60, 30))
        val withAdvance = records(timed, followCalendar = true, advance5 = true)
        assertEquals(listOf("event", "event", "advance5"), withAdvance.map { it.kind })
        assertEquals(3, withAdvance.size)

        val alreadyFive = event(offsets = listOf(60, 5))
        val deduped = records(alreadyFive, followCalendar = true, advance5 = true)
        assertEquals(listOf("event", "event"), deduped.map { it.kind })
        assertEquals(2, deduped.size)

        val allDay = Entry("allday", "Holiday", start, start.plusSeconds(86400), true, "", "Calendar", "", emptyList())
        assertTrue(records(allDay, followCalendar = true, advance5 = true).isEmpty())

        val disabledAdvance = records(timed, followCalendar = true, advance5 = false)
        assertEquals(listOf("event", "event"), disabledAdvance.map { it.kind })
    }

    @Test fun motionProfilesAndNewDefaultsWorkAsExpected() {
        val defaults = Options()
        assertEquals(50, defaults.number("popupHeight"))
        assertEquals(0.50f, defaults.heightFraction(), 0.001f)
        assertEquals("Smooth", defaults["motionProfile"])
        assertEquals("Event", defaults["tileDisplay"])
        assertTrue(defaults.enabled("advance5"))
        assertTrue(defaults.enabled("followCalendar"))
        assertTrue(defaults.enabled("autoClearTest"))
        assertFalse(defaults.enabled("keepNotification"))

        val fast = Options(mapOf("motionProfile" to "Fast"))
        val relaxed = Options(mapOf("motionProfile" to "Relaxed"))
        val reduced = Options(mapOf("motionProfile" to "Reduced Motion"))
        assertTrue(Motion.duration(350, fast) < Motion.duration(350, defaults))
        assertTrue(Motion.duration(350, relaxed) > Motion.duration(350, defaults))
        assertEquals(0, Motion.duration(350, reduced))
        assertEquals(0, Motion.duration(350, defaults, systemReduced = true))
    }

    @Test fun calendarSourceUsesTheAccountWithANameFallbackAndSkipsLocalTasks() {
        val emailEvent = Entry("e1", "Class", start, start.plusSeconds(3600), false, "", "Classes",
            "", emptyList(), eventId = 1, calendarAccount = "student@example.com")
        val localTask = Entry("local:1:2026-12-14", "Read", start, start.plusSeconds(60), false, "", "Task", "", emptyList())
        assertEquals("student@example.com", emailEvent.calendarSourceLabel)
        assertEquals("Classes", emailEvent.copy(calendarAccount = null).calendarSourceLabel)
        assertEquals("", localTask.calendarSourceLabel)
    }

    @Test fun reminderCountdownLabelsAreAccurate() {
        assertEquals("30 MIN LEFT", reminderCountdownLabel(start.minusSeconds(30 * 60), start, start.plusSeconds(3600)))
        assertEquals("IN PROGRESS", reminderCountdownLabel(start.plusSeconds(600), start, start.plusSeconds(3600)))
        assertEquals("ENDED", reminderCountdownLabel(start.plusSeconds(4000), start, start.plusSeconds(3600)))
    }
}
