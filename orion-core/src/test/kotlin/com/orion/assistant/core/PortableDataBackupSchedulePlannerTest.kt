package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableDataBackupSchedulePlannerTest {
    private val now = 1_800_000_000_000L
    private val environment = PortableDataBackupEnvironment(
        network = PortableDataBackupNetwork.WIFI, batteryPercent = 90, charging = true,
        lowMemory = false, thermalSeverity = 0
    )
    private fun schedule(
        cadence: PortableDataBackupCadence = PortableDataBackupCadence.INTERVAL,
        created: Long = now - 2L * 60L * 60L * 1000L
    ) = PortableDataBackupSchedule(
        enabled = true, cadence = cadence, createdAtEpochMillis = created,
        intervalMinutes = 60, localTime = "03:00", zoneId = "UTC",
        wifiOnly = true, chargingOnly = true, minimumBatteryPercent = 25
    )

    @Test fun intervalScheduleBecomesDueAtConfiguredInterval() {
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(),
            PortableDataBackupRunState(), now, environment)
        assertEquals(PortableDataBackupScheduleStatus.RUN_NOW, decision.status)
        assertTrue(decision.shouldRun)
    }

    @Test fun successfulRunMovesIntervalForward() {
        val state = PortableDataBackupRunState(now - 30_000, now - 30_000)
        assertEquals(PortableDataBackupScheduleStatus.NOT_DUE,
            PortableDataBackupSchedulePlanner.decide(schedule(), state, now, environment).status)
    }

    @Test fun successfulCompletionMayBeLaterThanAttemptStart() {
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = now - 60_000,
            lastSuccessEpochMillis = now - 30_000,
            consecutiveFailures = 0
        )
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(), state, now, environment)
        assertEquals(PortableDataBackupScheduleStatus.NOT_DUE, decision.status)
    }

    @Test fun disabledScheduleNeverRuns() {
        val decision = PortableDataBackupSchedulePlanner.decide(schedule().copy(enabled = false),
            PortableDataBackupRunState(), now, environment)
        assertEquals(PortableDataBackupScheduleStatus.DISABLED, decision.status)
        assertFalse(decision.shouldRun)
    }

    @Test fun wifiAndUnknownBatteryBlockWhenRequired() {
        val noWifi = environment.copy(network = PortableDataBackupNetwork.CELLULAR)
        assertEquals(PortableDataBackupScheduleStatus.WAITING_FOR_CONSTRAINTS,
            PortableDataBackupSchedulePlanner.decide(schedule(), PortableDataBackupRunState(), now, noWifi).status)
        val unknownBattery = environment.copy(batteryPercent = null)
        assertEquals(PortableDataBackupScheduleStatus.WAITING_FOR_CONSTRAINTS,
            PortableDataBackupSchedulePlanner.decide(schedule(), PortableDataBackupRunState(), now, unknownBattery).status)
    }

    @Test fun chargingMemoryAndThermalConstraintsAreEnforced() {
        val unsafe = environment.copy(charging = false, lowMemory = true, thermalSeverity = 4)
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(), PortableDataBackupRunState(), now, unsafe)
        assertEquals(PortableDataBackupScheduleStatus.WAITING_FOR_CONSTRAINTS, decision.status)
        assertEquals(3, decision.reasons.size)
    }

    @Test fun failedAttemptsUseBoundedExponentialBackoff() {
        val state = PortableDataBackupRunState(lastAttemptEpochMillis = now - 60_000, consecutiveFailures = 3)
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(), state, now, environment)
        assertEquals(PortableDataBackupScheduleStatus.RETRY_BACKOFF, decision.status)
        assertTrue((decision.nextEligibleAtEpochMillis ?: 0L) > now)
    }

    @Test fun invalidScheduleAndStateFailClosed() {
        assertEquals(PortableDataBackupScheduleStatus.INVALID_SCHEDULE,
            PortableDataBackupSchedulePlanner.decide(schedule().copy(zoneId = "not/a-zone"),
                PortableDataBackupRunState(), now, environment).status)
        assertEquals(PortableDataBackupScheduleStatus.INVALID_STATE,
            PortableDataBackupSchedulePlanner.decide(schedule(),
                PortableDataBackupRunState(consecutiveFailures = 31), now, environment).status)
    }

    @Test fun dailyScheduleAcceptsExplicitLocalZone() {
        val zone = java.time.ZoneId.of("Africa/Kinshasa")
        val created = java.time.Instant.ofEpochMilli(now).atZone(zone).minusDays(2).toInstant().toEpochMilli()
        val configured = schedule(PortableDataBackupCadence.DAILY, created).copy(
            zoneId = "Africa/Kinshasa", localTime = "03:00", chargingOnly = false
        )
        val result = PortableDataBackupSchedulePlanner.decide(configured,
            PortableDataBackupRunState(), now, environment)
        assertTrue(result.status == PortableDataBackupScheduleStatus.RUN_NOW ||
            result.status == PortableDataBackupScheduleStatus.NOT_DUE)
    }

    @Test fun dailyScheduleSkipsMultipleMissedDaysAfterLastSuccess() {
        val zone = java.time.ZoneId.of("Africa/Kinshasa")
        val lastSuccess = java.time.Instant.ofEpochMilli(now).minusSeconds(3L * 24L * 60L * 60L)
        val local = lastSuccess.atZone(zone)
        val expectedDate = if (local.toLocalTime() < java.time.LocalTime.of(3, 0))
            local.toLocalDate() else local.toLocalDate().plusDays(1)
        val expected = expectedDate.atTime(3, 0).atZone(zone).toInstant().toEpochMilli()
        val configured = schedule(PortableDataBackupCadence.DAILY, now - 10L * 24L * 60L * 60L * 1000L)
            .copy(zoneId = zone.id, localTime = "03:00", chargingOnly = false)
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = lastSuccess.toEpochMilli() - 1_000,
            lastSuccessEpochMillis = lastSuccess.toEpochMilli()
        )
        val decision = PortableDataBackupSchedulePlanner.decide(configured, state, now, environment)
        assertEquals(expected, decision.dueAtEpochMillis)
    }

    @Test fun futureDatedRunStateIsRejected() {
        val futureState = PortableDataBackupRunState(lastAttemptEpochMillis = now + 60_000)
        assertEquals(PortableDataBackupScheduleStatus.INVALID_STATE,
            PortableDataBackupSchedulePlanner.decide(schedule(), futureState, now, environment).status)
    }

    @Test fun inconsistentPersistedRunStateIsRejected() {
        val failuresWithoutAttempt = PortableDataBackupRunState(consecutiveFailures = 2)
        assertEquals(PortableDataBackupScheduleStatus.INVALID_STATE,
            PortableDataBackupSchedulePlanner.decide(schedule(), failuresWithoutAttempt, now, environment).status)
        val snapshotWithoutSuccess = PortableDataBackupRunState(
            lastAttemptEpochMillis = now - 10_000,
            lastSnapshotId = "0123456789abcdef0123456789abcdef"
        )
        assertEquals(PortableDataBackupScheduleStatus.INVALID_STATE,
            PortableDataBackupSchedulePlanner.decide(schedule(), snapshotWithoutSuccess, now, environment).status)
    }

    @Test fun retentionLimitsMatchSupportedPlannerCapacity() {
        val invalid = schedule().copy(retentionMaxSnapshots = 257, retentionKeepLatest = 5)
        assertEquals(PortableDataBackupScheduleStatus.INVALID_SCHEDULE,
            PortableDataBackupSchedulePlanner.decide(invalid, PortableDataBackupRunState(), now, environment).status)
    }

    @Test fun reconfiguredIntervalDoesNotInheritOlderScheduleSuccess() {
        val created = now - 10L * 60L * 1000L
        val oldSuccess = now - 2L * 60L * 60L * 1000L
        val configured = schedule(created = created).copy(intervalMinutes = 60)
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = oldSuccess,
            lastSuccessEpochMillis = oldSuccess
        )
        val decision = PortableDataBackupSchedulePlanner.decide(configured, state, now, environment)
        assertEquals(PortableDataBackupScheduleStatus.NOT_DUE, decision.status)
        assertEquals(created + 60L * 60L * 1000L, decision.dueAtEpochMillis)
    }

    @Test fun reconfiguredDailyScheduleUsesCreationAsNewAnchor() {
        val zone = java.time.ZoneId.of("Africa/Kinshasa")
        val created = java.time.Instant.ofEpochMilli(now).minusSeconds(30L * 60L).toEpochMilli()
        val oldSuccess = java.time.Instant.ofEpochMilli(now).minusSeconds(3L * 24L * 60L * 60L).toEpochMilli()
        val configured = schedule(PortableDataBackupCadence.DAILY, created).copy(
            zoneId = zone.id, localTime = "03:00", chargingOnly = false
        )
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = oldSuccess,
            lastSuccessEpochMillis = oldSuccess
        )
        val expected = java.time.Instant.ofEpochMilli(created).atZone(zone).toLocalDate()
            .plusDays(1).atTime(3, 0).atZone(zone).toInstant().toEpochMilli()
        val decision = PortableDataBackupSchedulePlanner.decide(configured, state, now, environment)
        assertEquals(expected, decision.dueAtEpochMillis)
    }

    @Test fun weeklyScheduleUsesIsoDayAndAdvancesFromLastSuccess() {
        val zone = java.time.ZoneId.of("Africa/Kinshasa")
        val lastSuccess = java.time.Instant.ofEpochMilli(now).minusSeconds(10L * 24L * 60L * 60L)
        val configured = schedule(PortableDataBackupCadence.WEEKLY,
            now - 30L * 24L * 60L * 60L * 1000L).copy(
            zoneId = zone.id, dayOfWeekIso = 1, localTime = "03:00", chargingOnly = false
        )
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = lastSuccess.toEpochMilli() - 1_000,
            lastSuccessEpochMillis = lastSuccess.toEpochMilli()
        )
        val local = lastSuccess.atZone(zone)
        val days = (1 - local.dayOfWeek.value + 7) % 7
        var date = local.toLocalDate().plusDays(days.toLong())
        if (date.atTime(3, 0).atZone(zone).toInstant() <= lastSuccess) date = date.plusDays(7)
        val expected = date.atTime(3, 0).atZone(zone).toInstant().toEpochMilli()
        val decision = PortableDataBackupSchedulePlanner.decide(configured, state, now, environment)
        assertEquals(expected, decision.dueAtEpochMillis)
    }

    @Test fun daylightSavingGapResolvesToFirstValidLocalInstant() {
        val zone = java.time.ZoneId.of("America/New_York")
        val created = java.time.LocalDate.of(2026, 3, 7).atTime(12, 0).atZone(zone)
            .toInstant().toEpochMilli()
        val afterGap = java.time.LocalDate.of(2026, 3, 8).atTime(12, 0).atZone(zone)
            .toInstant().toEpochMilli()
        val configured = schedule(PortableDataBackupCadence.DAILY, created).copy(
            zoneId = zone.id, localTime = "02:30", chargingOnly = false
        )
        val decision = PortableDataBackupSchedulePlanner.decide(configured,
            PortableDataBackupRunState(), afterGap, environment)
        val expected = java.time.LocalDate.of(2026, 3, 8).atTime(3, 30).atZone(zone)
            .toInstant().toEpochMilli()
        assertEquals(expected, decision.dueAtEpochMillis)
    }

    @Test fun retryBackoffNeverExceedsTwentyFourHours() {
        val attempt = now - 60_000L
        val state = PortableDataBackupRunState(
            lastAttemptEpochMillis = attempt,
            consecutiveFailures = 30
        )
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(), state, now, environment)
        assertEquals(PortableDataBackupScheduleStatus.RETRY_BACKOFF, decision.status)
        assertEquals(attempt + 24L * 60L * 60L * 1000L, decision.nextEligibleAtEpochMillis)
    }

    @Test fun unknownThermalStateBlocksEvenWhenOtherConstraintsAreSafe() {
        val unknown = environment.copy(thermalSeverity = null)
        val decision = PortableDataBackupSchedulePlanner.decide(schedule(), PortableDataBackupRunState(), now, unknown)
        assertEquals(PortableDataBackupScheduleStatus.WAITING_FOR_CONSTRAINTS, decision.status)
        assertTrue(decision.reasons.any { it.contains("Thermal state is unavailable") })
    }

    @Test fun weeklyDayMustUseIsoRange() {
        assertEquals(PortableDataBackupScheduleStatus.INVALID_SCHEDULE,
            PortableDataBackupSchedulePlanner.decide(schedule(PortableDataBackupCadence.WEEKLY).copy(dayOfWeekIso = 8),
                PortableDataBackupRunState(), now, environment).status)
    }
}
