package com.daypick.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class DeviceFlowsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun calendarFilterGoesStraightToSourceSettings() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Calendar").performClick()
            compose.onNodeWithText("Calendar sources").performClick()
            compose.onNodeWithText("Calendar access").assertIsDisplayed()
        }
    }

    @Test fun popupNavigatesAcrossLeapDayAndPreservesDateOnRecreation() {
        val preferences = Preferences(context)
        val original = runBlocking { preferences.state.first()["popup"] }
        runBlocking { preferences.set("popup", "Manual") }
        val feb28 = LocalDate.of(2028, 2, 28)
        try {
            ActivityScenario.launch<PopupActivity>(PopupActivity.intent(context, feb28)).use { scenario ->
                val format = DateTimeFormatter.ofPattern("EEEE, MMMM uuuu")
                compose.onNodeWithText(feb28.format(format)).assertIsDisplayed()
                compose.waitUntil(10000) {
                    compose.onAllNodesWithTag("dayPickPopupReady").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription("Next date").performClick()
                compose.onNodeWithText(feb28.plusDays(1).format(format)).assertIsDisplayed()
                compose.onNodeWithContentDescription("Next date").performClick()
                val march = feb28.plusDays(2).format(format)
                compose.onNodeWithText(march).assertIsDisplayed()
                scenario.recreate()
                compose.onNodeWithText(march).assertIsDisplayed()
                compose.onNodeWithContentDescription("Previous date").performClick()
                compose.onNodeWithText(feb28.plusDays(1).format(format)).assertIsDisplayed()
                compose.onNodeWithText("Today").performClick()
                compose.onNodeWithText(LocalDate.now().format(format)).assertIsDisplayed()
                compose.onNodeWithText("Close").performClick()
                compose.onNodeWithText("Close").assertDoesNotExist()
            }
        } finally {
            runBlocking { preferences.set("popup", original) }
        }
    }

    @Test fun localTaskCanBeCreatedCompletedAndDeletedThroughUi() {
        val title = "Day Pick QA ${System.nanoTime()}"
        val app = context.applicationContext as DayPick
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithText("Tasks").performClick()
                compose.onNodeWithContentDescription("Add to schedule").performClick()
                compose.onNode(hasSetTextAction() and hasText("Add title")).performTextInput(title)
                compose.onNodeWithText("Save").performClick()
                val checkbox = hasContentDescription("Task completion for $title")
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNode(checkbox).assertIsOff().performClick()
                compose.onNodeWithText("Completed").assertIsDisplayed()
                compose.onNode(checkbox).assertIsOn()
                compose.onNodeWithContentDescription("Delete $title").performClick()
                compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()
                }
            }
        } finally {
            runBlocking {
                app.storage.plans().filter { it.title == title }.forEach { app.storage.remove(it) }
                app.refresh()
            }
        }
    }

    @Test fun reminderCardSwipeRespectsPinAndDismissesAfterUnpin() {
        val preferences = Preferences(context)
        val original = runBlocking { preferences.state.first() }
        val configured = mapOf("alert" to "3", "auto" to "true", "swipe" to "true", "popupHeight" to "65")
        try {
            runBlocking { configured.forEach { (key, value) -> preferences.set(key, value) } }
            val day = LocalDate.now().plusMonths(6)
            val start = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
            val preview = PopupActivity.previewReminderIntent(context, "snooze", 10)
                .putExtra("date", day.toString())
                .putExtra("entryStart", start.toEpochMilli())
                .putExtra("entryEnd", start.plusSeconds(3600).toEpochMilli())
            ActivityScenario.launch<PopupActivity>(preview).use { scenario ->
                val popup = compose.onNodeWithTag("dayPickPopupReady")
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("dayPickPopupReady").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Pin").performClick()
                val card = compose.onNodeWithText("Sample · Design Review (Preview)")
                val previousDate = compose.onNodeWithContentDescription("Previous date")
                val sheetTop = previousDate.getUnclippedBoundsInRoot().top
                val cardBounds = card.getUnclippedBoundsInRoot()
                val popupBounds = popup.getUnclippedBoundsInRoot()
                val height = popupBounds.bottom - popupBounds.top
                val localY = (cardBounds.top + cardBounds.bottom) / 2f - popupBounds.top
                popup.performTouchInput {
                    swipe(Offset(center.x, localY.toPx()), Offset(center.x, (localY + 44.dp).toPx()), 360)
                }
                assertEquals(sheetTop, previousDate.getUnclippedBoundsInRoot().top)
                val pinnedBounds = popup.getUnclippedBoundsInRoot()
                assertEquals(height, pinnedBounds.bottom - pinnedBounds.top)
                compose.mainClock.advanceTimeBy(3_500)
                popup.assertIsDisplayed()
                compose.onNodeWithText("Unpin").performClick()
                popup.performTouchInput {
                    swipe(Offset(center.x, localY.toPx()), Offset(center.x, (localY + 44.dp).toPx()), 360)
                }
                compose.waitUntil(2_000) { scenario.state == Lifecycle.State.DESTROYED }
                assertEquals("65", runBlocking { preferences.state.first()["popupHeight"] })
            }
        } finally {
            runBlocking { configured.keys.forEach { key -> preferences.set(key, original[key]) } }
        }
    }
}
