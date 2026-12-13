package com.daypick.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageTest {
    @Test fun appearancePreferencesAreReadBackByAnotherRepository() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val writer = Preferences(context)
        val initial = writer.state.first()["theme"]
        try {
            writer.set("theme", "Dark")
            assertEquals("Dark", Preferences(context).state.first()["theme"])
            writer.set("theme", "Light")
            assertEquals("Light", Preferences(context).state.first()["theme"])
        } finally {
            writer.set("theme", initial)
        }
        Unit
    }

    @Test fun localPlanSurvivesReopeningAndAlarmCanBeClaimedOnlyOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "storage-instrumentation.db"
        context.deleteDatabase(name)
        try {
            val plan = Plan(title = "Local task", date = "2026-12-14", start = "09:00", end = "09:00")
            val first = Room.databaseBuilder(context, DayDatabase::class.java, name).build()
            try {
                first.storage().save(plan)
            } finally {
                first.close()
            }
            val reopened = Room.databaseBuilder(context, DayDatabase::class.java, name).build()
            try {
                val storage = reopened.storage()
                assertEquals(plan.title, storage.plans().single().title)
                val alarm = AlarmRecord("id", "local:1:2026-12-14", 1000, 900)
                storage.saveAlarm(alarm)
                assertEquals(1, storage.claim("id"))
                assertEquals(0, storage.claim("id"))
                assertTrue(storage.alarm("id")!!.delivered)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
