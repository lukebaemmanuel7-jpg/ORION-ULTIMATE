package com.orion.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OrionReminderSchedulerTest {
    @Test fun reminderIsPersistedEncryptedAndCanBeCancelled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = AndroidEncryptedOrionPreferences(
            File(context.filesDir, "data/preferences/settings.enc")
        )
        val key = "android.reminders.v1"
        preferences.remove(key)
        val scheduler = OrionReminderScheduler(context)
        try {
            val reminder = scheduler.schedule("ORION test reminder", 15)
            assertEquals(1, scheduler.pending().size)
            assertEquals(reminder.id, scheduler.pending().single().id)

            scheduler.restorePending()
            scheduler.restorePending()
            assertEquals(1, scheduler.pending().size)

            assertTrue(scheduler.cancel(reminder.id))
            assertTrue(scheduler.pending().isEmpty())
            assertTrue(!scheduler.consume(reminder.id))
            assertTrue(!scheduler.cancel(reminder.id))
        } finally {
            scheduler.pending().forEach { scheduler.cancel(it.id) }
            preferences.remove(key)
        }
    }

    @Test fun rejectsBlankTitlesAndOutOfRangeDelays() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scheduler = OrionReminderScheduler(context)
        try {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                scheduler.schedule("  ", 5)
            }
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                scheduler.schedule("Too soon", 0)
            }
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                scheduler.schedule("Too late", 525_601)
            }
        } finally {
            scheduler.pending().forEach { scheduler.cancel(it.id) }
        }
    }
}
