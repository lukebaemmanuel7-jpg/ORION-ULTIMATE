package com.orion.assistant.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

enum class PortableDataBackupCadence { INTERVAL, DAILY, WEEKLY }
enum class PortableDataBackupNetwork { WIFI, CELLULAR, ETHERNET, OFFLINE, UNKNOWN }

data class PortableDataBackupSchedule(
    val enabled: Boolean,
    val cadence: PortableDataBackupCadence,
    val createdAtEpochMillis: Long,
    val intervalMinutes: Long = 24L * 60L,
    val dayOfWeekIso: Int = 1,
    val localTime: String = "03:00",
    val zoneId: String = "UTC",
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val minimumBatteryPercent: Int = 25,
    val pauseWhenLowMemory: Boolean = true,
    val maximumThermalSeverity: Int = 2,
    val maxEntries: Int = 4096,
    val maxSnapshotBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
    val retentionMaxSnapshots: Int = 20,
    val retentionMaxBytes: Long = PortableDataPathPolicy.MAX_BUNDLE_BYTES,
    val retentionKeepLatest: Int = 5
)

data class PortableDataBackupRunState(
    val lastAttemptEpochMillis: Long? = null,
    val lastSuccessEpochMillis: Long? = null,
    val consecutiveFailures: Int = 0,
    val lastSnapshotId: String? = null,
    val lastResultCode: String? = null
)

data class PortableDataBackupEnvironment(
    val network: PortableDataBackupNetwork,
    val batteryPercent: Int?,
    val charging: Boolean?,
    val lowMemory: Boolean,
    val thermalSeverity: Int?
)

enum class PortableDataBackupScheduleStatus {
    RUN_NOW, DISABLED, NOT_DUE, WAITING_FOR_CONSTRAINTS, RETRY_BACKOFF, INVALID_SCHEDULE, INVALID_STATE
}

data class PortableDataBackupScheduleDecision(
    val status: PortableDataBackupScheduleStatus,
    val dueAtEpochMillis: Long? = null,
    val nextEligibleAtEpochMillis: Long? = null,
    val reasons: List<String> = emptyList()
) {
    val shouldRun: Boolean get() = status == PortableDataBackupScheduleStatus.RUN_NOW
}

/**
 * Pure scheduling policy shared by Android WorkManager and other runtimes.
 * It decides whether a backup may start; it does not access files or alter state.
 * Unknown capabilities fail closed whenever the schedule requires them.
 */
object PortableDataBackupSchedulePlanner {
    private val timePattern = Regex("(?:[01]\\d|2[0-3]):[0-5]\\d")

    fun validate(schedule: PortableDataBackupSchedule): List<String> {
        val errors = mutableListOf<String>()
        if (schedule.createdAtEpochMillis <= 0L) errors += "Schedule creation timestamp must be positive."
        if (schedule.intervalMinutes !in 15L..(365L * 24L * 60L)) errors += "Interval must be between 15 minutes and one year."
        if (schedule.dayOfWeekIso !in 1..7) errors += "Weekly day must use ISO-8601 range 1..7."
        if (!timePattern.matches(schedule.localTime)) errors += "Local time must use canonical HH:mm format."
        if (schedule.zoneId.isBlank() || runCatching { ZoneId.of(schedule.zoneId) }.isFailure) errors += "Time zone must be a valid IANA zone."
        if (schedule.minimumBatteryPercent !in 0..100) errors += "Minimum battery percentage must be between 0 and 100."
        if (schedule.maximumThermalSeverity !in 0..6) errors += "Maximum thermal severity must be between 0 and 6."
        if (schedule.maxEntries !in 1..4096) errors += "Maximum entry count must be between 1 and 4096."
        if (schedule.maxSnapshotBytes !in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) errors += "Snapshot byte budget is outside supported bounds."
        if (schedule.retentionMaxSnapshots !in 1..256) errors += "Retention snapshot count is outside supported bounds."
        if (schedule.retentionMaxBytes !in 1..PortableDataPathPolicy.MAX_BUNDLE_BYTES) errors += "Retention byte budget is outside supported bounds."
        if (schedule.retentionKeepLatest !in 0..schedule.retentionMaxSnapshots) errors += "Keep-latest count must fit the retention count."
        return errors
    }

    fun decide(
        schedule: PortableDataBackupSchedule,
        state: PortableDataBackupRunState,
        nowEpochMillis: Long,
        environment: PortableDataBackupEnvironment
    ): PortableDataBackupScheduleDecision {
        if (!schedule.enabled) return decision(PortableDataBackupScheduleStatus.DISABLED, "Automatic backups are disabled.")
        val errors = validate(schedule)
        if (errors.isNotEmpty()) return PortableDataBackupScheduleDecision(
            PortableDataBackupScheduleStatus.INVALID_SCHEDULE, reasons = errors
        )
        if (nowEpochMillis <= 0L || schedule.createdAtEpochMillis > nowEpochMillis ||
            state.consecutiveFailures !in 0..30 ||
            listOfNotNull(state.lastAttemptEpochMillis, state.lastSuccessEpochMillis).any {
                it <= 0L || it > nowEpochMillis
            } ||
            (state.consecutiveFailures > 0 && state.lastAttemptEpochMillis == null) ||
            (state.lastSuccessEpochMillis != null && state.lastAttemptEpochMillis == null) ||
            (state.lastSnapshotId != null && state.lastSuccessEpochMillis == null) ||
            (state.lastSnapshotId != null && !state.lastSnapshotId.matches(Regex("[a-f0-9]{32}")))) {
            return decision(PortableDataBackupScheduleStatus.INVALID_STATE, "Persisted backup state is inconsistent.")
        }

        val dueAt = scheduledDueAt(schedule, state, nowEpochMillis)
            ?: return decision(PortableDataBackupScheduleStatus.NOT_DUE, "The next scheduled backup has not arrived.")
        if (dueAt > nowEpochMillis) return PortableDataBackupScheduleDecision(
            PortableDataBackupScheduleStatus.NOT_DUE, dueAtEpochMillis = dueAt,
            nextEligibleAtEpochMillis = dueAt,
            reasons = listOf("Waiting for the configured backup time.")
        )

        val retryAt = retryEligibleAt(state)
        if (retryAt != null && nowEpochMillis < retryAt) return PortableDataBackupScheduleDecision(
            PortableDataBackupScheduleStatus.RETRY_BACKOFF, dueAtEpochMillis = dueAt,
            nextEligibleAtEpochMillis = retryAt,
            reasons = listOf("A previous attempt failed; bounded exponential backoff is active.")
        )

        val blockers = constraintFailures(schedule, environment)
        if (blockers.isNotEmpty()) return PortableDataBackupScheduleDecision(
            PortableDataBackupScheduleStatus.WAITING_FOR_CONSTRAINTS,
            dueAtEpochMillis = dueAt,
            nextEligibleAtEpochMillis = safePlus(nowEpochMillis, 15L * 60L * 1000L),
            reasons = blockers
        )
        return PortableDataBackupScheduleDecision(
            PortableDataBackupScheduleStatus.RUN_NOW, dueAtEpochMillis = dueAt,
            nextEligibleAtEpochMillis = nowEpochMillis,
            reasons = listOf("Schedule is due and all configured resource constraints are satisfied.")
        )
    }

    private fun scheduledDueAt(schedule: PortableDataBackupSchedule, state: PortableDataBackupRunState, now: Long): Long? {
        val zone = ZoneId.of(schedule.zoneId)
        val created = Instant.ofEpochMilli(schedule.createdAtEpochMillis)
        val lastSuccess = state.lastSuccessEpochMillis?.let(Instant::ofEpochMilli)
        if (schedule.cadence == PortableDataBackupCadence.INTERVAL) {
            // A newly configured schedule must not inherit an older schedule's
            // overdue timestamp and fire immediately. The newest of creation
            // and last successful completion is the interval anchor.
            val anchor = maxOf(created, lastSuccess ?: created)
            return safePlus(anchor.toEpochMilli(), schedule.intervalMinutes * 60_000L)
        }

        val localTime = LocalTime.parse(schedule.localTime, DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT))
        val nowZoned = Instant.ofEpochMilli(now).atZone(zone)
        val today = nowZoned.toLocalDate()
        val offsetDays = if (schedule.cadence == PortableDataBackupCadence.DAILY) 0L
            else ((today.dayOfWeek.value - schedule.dayOfWeekIso + 7) % 7).toLong()
        var date = today.minusDays(offsetDays)
        var candidate = resolveLocal(date, localTime, zone)
        if (candidate.toInstant().toEpochMilli() > now) {
            date = date.minusDays(if (schedule.cadence == PortableDataBackupCadence.DAILY) 1 else 7)
            candidate = resolveLocal(date, localTime, zone)
        }
        var due = candidate.toInstant().toEpochMilli()
        if (due < created.toEpochMilli()) {
            val createdDate = created.atZone(zone).toLocalDate()
            val firstDate = if (schedule.cadence == PortableDataBackupCadence.DAILY) createdDate
                else createdDate.plusDays(((schedule.dayOfWeekIso - createdDate.dayOfWeek.value + 7) % 7).toLong())
            val first = resolveLocal(firstDate, localTime, zone)
            due = if (first.toInstant().toEpochMilli() < created.toEpochMilli()) {
                resolveLocal(firstDate.plusDays(if (schedule.cadence == PortableDataBackupCadence.DAILY) 1 else 7),
                    localTime, zone).toInstant().toEpochMilli()
            } else first.toInstant().toEpochMilli()
        }
        if (lastSuccess != null) {
            // Preserve a prior successful run when it belongs to this schedule,
            // but never let a success from an older schedule predate createdAt.
            val anchor = maxOf(created, lastSuccess)
            val anchorDate = anchor.atZone(zone).toLocalDate()
            val daysToConfiguredDay = if (schedule.cadence == PortableDataBackupCadence.DAILY) 0L
                else ((schedule.dayOfWeekIso - anchorDate.dayOfWeek.value + 7) % 7).toLong()
            var nextDate = anchorDate.plusDays(daysToConfiguredDay)
            var next = resolveLocal(nextDate, localTime, zone).toInstant()
            if (next <= anchor) {
                nextDate = nextDate.plusDays(if (schedule.cadence == PortableDataBackupCadence.DAILY) 1 else 7)
                next = resolveLocal(nextDate, localTime, zone).toInstant()
            }
            due = next.toEpochMilli()
        }
        return due
    }

    private fun resolveLocal(date: LocalDate, time: LocalTime, zone: ZoneId): ZonedDateTime = date.atTime(time).atZone(zone)

    private fun retryEligibleAt(state: PortableDataBackupRunState): Long? {
        val attempt = state.lastAttemptEpochMillis ?: return null
        val success = state.lastSuccessEpochMillis
        if (success != null && success >= attempt) return null
        if (state.consecutiveFailures <= 0) return null
        val exponent = (state.consecutiveFailures - 1).coerceIn(0, 10)
        val delay = minOf(24L * 60L * 60L * 1000L, 15L * 60L * 1000L * (1L shl exponent))
        return safePlus(attempt, delay)
    }

    private fun constraintFailures(schedule: PortableDataBackupSchedule, environment: PortableDataBackupEnvironment): List<String> {
        val blockers = mutableListOf<String>()
        if (schedule.wifiOnly && environment.network != PortableDataBackupNetwork.WIFI)
            blockers += "Wi-Fi is required; cellular, offline and unknown networks are not accepted."
        if (schedule.chargingOnly && environment.charging != true)
            blockers += "Charging is required or its state is unknown."
        if (environment.batteryPercent == null || environment.batteryPercent !in 0..100) {
            if (schedule.minimumBatteryPercent > 0) blockers += "Battery level is unavailable."
        } else if (environment.batteryPercent < schedule.minimumBatteryPercent) {
            blockers += "Battery level is below the configured minimum."
        }
        if (schedule.pauseWhenLowMemory && environment.lowMemory)
            blockers += "Backup is paused because the device reports low memory."
        if (environment.thermalSeverity == null)
            blockers += "Thermal state is unavailable; resource-safe execution cannot be confirmed."
        else if (environment.thermalSeverity > schedule.maximumThermalSeverity)
            blockers += "Device thermal severity exceeds the configured limit."
        return blockers
    }

    private fun safePlus(value: Long, delta: Long): Long? =
        if (delta < 0L || value > Long.MAX_VALUE - delta) null else value + delta

    private fun decision(status: PortableDataBackupScheduleStatus, reason: String) =
        PortableDataBackupScheduleDecision(status, reasons = listOf(reason))
}
