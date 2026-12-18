package com.orion.assistant.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PortableDataBackupWorkSchedulerTest {
    @Test fun schedulePersistsAndDisableCancelsUniqueChain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scheduler = PortableDataBackupWorkScheduler.get(context)
        val schedule = PortableDataBackupSchedule(
            enabled = true,
            cadence = PortableDataBackupCadence.INTERVAL,
            createdAtEpochMillis = System.currentTimeMillis(),
            intervalMinutes = 24L * 60L,
            wifiOnly = false,
            chargingOnly = false,
            minimumBatteryPercent = 0,
            pauseWhenLowMemory = true,
            maximumThermalSeverity = 2
        )
        try {
            assertTrue(scheduler.configure(schedule))
            assertEquals(schedule, scheduler.currentSchedule())
            assertTrue(scheduler.disable())
            assertFalse(scheduler.currentSchedule()?.enabled ?: true)
            WorkManager.getInstance(context).cancelUniqueWork("orion.portable-data.backup.v1")
                .result.get(10, TimeUnit.SECONDS)
        } finally {
            scheduler.disable()
        }
    }


    @Test fun manualBackupUsesItsOwnUniqueWorkChain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scheduler = PortableDataBackupWorkScheduler.get(context)
        val schedule = PortableDataBackupSchedule(
            enabled = true,
            cadence = PortableDataBackupCadence.INTERVAL,
            createdAtEpochMillis = System.currentTimeMillis(),
            intervalMinutes = 24L * 60L,
            wifiOnly = false,
            chargingOnly = false,
            minimumBatteryPercent = 0,
            pauseWhenLowMemory = true,
            maximumThermalSeverity = 2
        )
        val workManager = WorkManager.getInstance(context)
        try {
            assertTrue(scheduler.configure(schedule))
            assertTrue(scheduler.requestBackupNow())
            val manual = workManager.getWorkInfosForUniqueWork("orion.portable-data.backup.manual.v1")
                .get(10, TimeUnit.SECONDS)
            val automatic = workManager.getWorkInfosForUniqueWork("orion.portable-data.backup.v1")
                .get(10, TimeUnit.SECONDS)
            assertTrue(manual.isNotEmpty())
            assertTrue(automatic.isNotEmpty())
            assertTrue(automatic.any { !it.state.isFinished })
        } finally {
            workManager.cancelUniqueWork("orion.portable-data.backup.manual.v1")
            scheduler.disable()
        }
    }

    @Test fun invalidScheduleIsRejectedWithoutReplacingSavedSchedule() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scheduler = PortableDataBackupWorkScheduler.get(context)
        val before = scheduler.currentSchedule()
        val invalid = PortableDataBackupSchedule(
            enabled = true,
            cadence = PortableDataBackupCadence.INTERVAL,
            createdAtEpochMillis = 1L,
            intervalMinutes = 1L,
            wifiOnly = false,
            chargingOnly = false,
            minimumBatteryPercent = 0,
            maximumThermalSeverity = 2
        )
        assertFalse(scheduler.configure(invalid))
        assertEquals(before, scheduler.currentSchedule())
    }
}
