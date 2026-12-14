package com.daypick.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
}
