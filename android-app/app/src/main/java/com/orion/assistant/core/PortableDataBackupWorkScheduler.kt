package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.work.workDataOf
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Persistent Android scheduler for portable-data snapshots.
 *
 * WorkManager owns process/reboot persistence. The worker re-checks the pure
 * CORE policy immediately before touching data/. No foreground service or
 * always-running process is required. Automatic scheduling is opt-in and is
 * disabled until configure() is explicitly called.
 */
class PortableDataBackupWorkScheduler private constructor(private val context: Context) {
    fun configure(schedule: PortableDataBackupSchedule): Boolean {
        if (PortableDataBackupSchedulePlanner.validate(schedule).isNotEmpty()) return false
        val saved = preferences(context).edit()
            .putString(KEY_SCHEDULE, encodeSchedule(schedule))
            .commit()
        if (!saved) return false
        if (!schedule.enabled) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            return true
        }
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        enqueueNext(context, schedule, readState(context), System.currentTimeMillis(), appendToRunningWork = false)
        return true
    }

    fun disable(): Boolean {
        val current = readSchedule(context) ?: return run {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            true
        }
        val saved = preferences(context).edit()
            .putString(KEY_SCHEDULE, encodeSchedule(current.copy(enabled = false)))
            .commit()
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        return saved
    }

    fun currentSchedule(): PortableDataBackupSchedule? = readSchedule(context)
    fun currentState(): PortableDataBackupRunState = readState(context)

    /** Requests one local snapshot immediately; it does not enable recurring backups. */
    fun requestBackupNow(): Boolean = runCatching {
        val request = OneTimeWorkRequestBuilder<PortableDataBackupWorker>()
            .setInputData(workDataOf(KEY_MANUAL_RUN to true))
            .addTag(WORK_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MANUAL_WORK_NAME, ExistingWorkPolicy.KEEP, request
        )
        true
    }.getOrDefault(false)

    fun cancelPendingBackupWork() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    companion object {
        private const val PREFS = "orion_portable_backup"
        private const val KEY_SCHEDULE = "schedule_v1"
        private const val KEY_STATE = "run_state_v1"
        private const val WORK_NAME = "orion.portable-data.backup.v1"
        private const val MANUAL_WORK_NAME = "orion.portable-data.backup.manual.v1"
        private const val KEY_MANUAL_RUN = "manual_run"
        private const val MAX_DELAY_MINUTES = 365L * 24L * 60L

        fun get(context: Context) = PortableDataBackupWorkScheduler(context.applicationContext)

        internal fun preferences(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        internal fun readSchedule(context: Context): PortableDataBackupSchedule? {
            val raw = preferences(context).getString(KEY_SCHEDULE, null) ?: return null
            return runCatching {
                val json = JSONObject(raw)
                PortableDataBackupSchedule(
                    enabled = json.getBoolean("enabled"),
                    cadence = PortableDataBackupCadence.valueOf(json.getString("cadence")),
                    createdAtEpochMillis = json.getLong("createdAt"),
                    intervalMinutes = json.getLong("intervalMinutes"),
                    dayOfWeekIso = json.getInt("dayOfWeekIso"),
                    localTime = json.getString("localTime"),
                    zoneId = json.getString("zoneId"),
                    wifiOnly = json.getBoolean("wifiOnly"),
                    chargingOnly = json.getBoolean("chargingOnly"),
                    minimumBatteryPercent = json.getInt("minimumBatteryPercent"),
                    pauseWhenLowMemory = json.getBoolean("pauseWhenLowMemory"),
                    maximumThermalSeverity = json.getInt("maximumThermalSeverity"),
                    maxEntries = json.getInt("maxEntries"),
                    maxSnapshotBytes = json.getLong("maxSnapshotBytes"),
                    retentionMaxSnapshots = json.getInt("retentionMaxSnapshots"),
                    retentionMaxBytes = json.getLong("retentionMaxBytes"),
                    retentionKeepLatest = json.getInt("retentionKeepLatest")
                ).takeIf { PortableDataBackupSchedulePlanner.validate(it).isEmpty() }
            }.getOrNull()
        }

        internal fun readState(context: Context): PortableDataBackupRunState {
            val raw = preferences(context).getString(KEY_STATE, null) ?: return PortableDataBackupRunState()
            return runCatching {
                val json = JSONObject(raw)
                PortableDataBackupRunState(
                    lastAttemptEpochMillis = json.optLong("lastAttempt", 0L).takeIf { it > 0L },
                    lastSuccessEpochMillis = json.optLong("lastSuccess", 0L).takeIf { it > 0L },
                    consecutiveFailures = json.optInt("failures", 0),
                    lastSnapshotId = json.optString("snapshotId").takeIf { it.isNotBlank() },
                    lastResultCode = json.optString("resultCode").takeIf { it.isNotBlank() }
                )
            }.getOrDefault(PortableDataBackupRunState(
                consecutiveFailures = 31,
                lastResultCode = "STATE_CORRUPT"
            ))
        }

        internal fun writeState(context: Context, state: PortableDataBackupRunState): Boolean {
            val json = JSONObject()
                .put("lastAttempt", state.lastAttemptEpochMillis ?: 0L)
                .put("lastSuccess", state.lastSuccessEpochMillis ?: 0L)
                .put("failures", state.consecutiveFailures)
                .put("snapshotId", state.lastSnapshotId ?: "")
                .put("resultCode", state.lastResultCode ?: "")
            return preferences(context).edit().putString(KEY_STATE, json.toString()).commit()
        }

        private fun encodeSchedule(schedule: PortableDataBackupSchedule): String =
            JSONObject()
                .put("enabled", schedule.enabled)
                .put("cadence", schedule.cadence.name)
                .put("createdAt", schedule.createdAtEpochMillis)
                .put("intervalMinutes", schedule.intervalMinutes)
                .put("dayOfWeekIso", schedule.dayOfWeekIso)
                .put("localTime", schedule.localTime)
                .put("zoneId", schedule.zoneId)
                .put("wifiOnly", schedule.wifiOnly)
                .put("chargingOnly", schedule.chargingOnly)
                .put("minimumBatteryPercent", schedule.minimumBatteryPercent)
                .put("pauseWhenLowMemory", schedule.pauseWhenLowMemory)
                .put("maximumThermalSeverity", schedule.maximumThermalSeverity)
                .put("maxEntries", schedule.maxEntries)
                .put("maxSnapshotBytes", schedule.maxSnapshotBytes)
                .put("retentionMaxSnapshots", schedule.retentionMaxSnapshots)
                .put("retentionMaxBytes", schedule.retentionMaxBytes)
                .put("retentionKeepLatest", schedule.retentionKeepLatest)
                .toString()

        private fun collectEnvironment(context: Context): PortableDataBackupEnvironment {
            val profile = runCatching { com.orion.assistant.AndroidOrionRuntimeProbe(context).snapshot() }.getOrNull()
            val connectivity = runCatching {
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            }.getOrNull()
            val active = runCatching { connectivity?.activeNetwork }.getOrNull()
            val capabilities = runCatching { active?.let { connectivity?.getNetworkCapabilities(it) } }.getOrNull()
            val network = when {
                capabilities == null -> PortableDataBackupNetwork.UNKNOWN
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> PortableDataBackupNetwork.WIFI
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> PortableDataBackupNetwork.CELLULAR
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> PortableDataBackupNetwork.ETHERNET
                else -> PortableDataBackupNetwork.OFFLINE
            }
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = when (batteryStatus) {
                BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
                BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
                else -> null
            }
            val totalRam = profile?.totalRamBytes ?: 0L
            val availableRam = profile?.availableRamBytes ?: 0L
            return PortableDataBackupEnvironment(
                network = network,
                batteryPercent = profile?.batteryPercent,
                charging = charging,
                lowMemory = profile == null || totalRam <= 0L ||
                    availableRam < maxOf(256L * 1024L * 1024L, totalRam / 8L),
                thermalSeverity = profile?.thermalStatus?.takeIf { it >= 0 }
            )
        }

        internal fun enqueueNext(
            context: Context,
            schedule: PortableDataBackupSchedule,
            state: PortableDataBackupRunState,
            now: Long,
            appendToRunningWork: Boolean = true
        ) {
            if (!schedule.enabled) return
            val environment = collectEnvironment(context)
            val decision = PortableDataBackupSchedulePlanner.decide(schedule, state, now, environment)
            val target = decision.nextEligibleAtEpochMillis ?: decision.dueAtEpochMillis ?: (now + 15L * 60L * 1000L)
            val delay = (target - now).coerceIn(0L, TimeUnit.MINUTES.toMillis(MAX_DELAY_MINUTES))
            val constraints = Constraints.Builder()
                .apply {
                    // UNMETERED avoids waking every 15 minutes on mobile data.
                    // The CORE still verifies the actual transport before capture.
                    if (schedule.wifiOnly) setRequiredNetworkType(NetworkType.UNMETERED)
                    if (schedule.chargingOnly) setRequiresCharging(true)
                    if (schedule.minimumBatteryPercent >= 15) setRequiresBatteryNotLow(true)
                }
                .build()
            val request = OneTimeWorkRequestBuilder<PortableDataBackupWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .addTag(WORK_NAME)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                if (appendToRunningWork) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}

/** Worker that captures one immutable local snapshot, then schedules the next check. */
class PortableDataBackupWorker(
    context: Context,
    parameters: WorkerParameters
) : Worker(context, parameters) {

    override fun doWork(): Result {
        val context = applicationContext
        val manual = inputData.getBoolean("manual_run", false)
        val configuredSchedule = PortableDataBackupWorkScheduler.readSchedule(context)
        if (!manual && (configuredSchedule == null || !configuredSchedule.enabled)) return Result.success()
        val now = System.currentTimeMillis()
        val automaticSchedule = configuredSchedule?.takeIf { it.enabled }
        val schedule = if (manual) {
            PortableDataBackupSchedule(
                enabled = true,
                cadence = PortableDataBackupCadence.INTERVAL,
                createdAtEpochMillis = now - 15L * 60L * 1000L,
                intervalMinutes = 15,
                wifiOnly = false,
                chargingOnly = false,
                minimumBatteryPercent = 20,
                pauseWhenLowMemory = true,
                maximumThermalSeverity = 2
            )
        } else automaticSchedule ?: return Result.success()
        var state = PortableDataBackupWorkScheduler.readState(context)
        var recoveredFound = false
        val pendingAttemptAt = state.lastAttemptEpochMillis
        val lastRecordedSuccessAt = state.lastSuccessEpochMillis
        if (pendingAttemptAt != null &&
            (lastRecordedSuccessAt == null || lastRecordedSuccessAt < pendingAttemptAt)) {
            val dataRootForRecovery = context.filesDir.toPath().resolve("data")
            if (java.nio.file.Files.isDirectory(dataRootForRecovery, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                !java.nio.file.Files.isSymbolicLink(dataRootForRecovery)) {
                val root = context.filesDir.toPath()
                val store = runCatching { PortableDataSnapshotStore(root) }.getOrNull()
                val history = store?.listSnapshots()?.sortedBy { it.generation }
                val latest = history?.lastOrNull()
                if (store != null && history != null && latest != null &&
                    latest.createdAtEpochMillis >= pendingAttemptAt) {
                    // A hash-valid manifest is not a trusted backup. Recovery may
                    // finish the interrupted signing step for this exact pending
                    // attempt, but it must never bless an unsigned ancestor.
                    val keys = AndroidPortableDataKeyManager(context)
                    val signatures = runCatching { keys.createSnapshotSignatureStore(root) }.getOrNull()
                    val ancestorsValid = signatures != null && history.dropLast(1).all { ancestor ->
                        signatures.verifySnapshot(ancestor.snapshotId) &&
                            store.verifySnapshot(ancestor.snapshotId)
                    }
                    val previousAnchorValid = signatures != null && runCatching {
                        val prior = history.dropLast(1)
                        val priorIds = prior.map { it.snapshotId }
                        val priorGeneration = prior.lastOrNull()?.generation ?: 0L
                        if (prior.isEmpty()) {
                            // First-ever backup may have committed its manifest just
                            // before process death, before the initial anchor existed.
                            // Bootstrap only when no anchor file exists; a present but
                            // invalid anchor must never be silently reset.
                            val anchorFile = java.io.File(
                                java.io.File(context.noBackupFilesDir, "orion-trust"),
                                "snapshot-history.v1"
                            )
                            !anchorFile.exists()
                        } else {
                            signatures.verifyHistory(priorIds, priorGeneration)
                        }
                    }.getOrDefault(false)
                    val newestPayloadValid = store.verifySnapshot(latest.snapshotId)
                    val newestSignatureValid = signatures?.verifySnapshot(latest.snapshotId) == true ||
                        (signatures != null && ancestorsValid && previousAnchorValid &&
                            runCatching { keys.signSnapshot(root, latest.snapshotId) }.getOrDefault(false) &&
                            signatures.verifySnapshot(latest.snapshotId))
                    val fullChainRecorded = newestSignatureValid && ancestorsValid &&
                        runCatching {
                            keys.recordVerifiedSnapshotHistory(
                                root, history.map { it.snapshotId }, latest.generation
                            )
                        }.getOrDefault(false)
                    if (newestPayloadValid && fullChainRecorded) {
                        state = state.copy(
                            lastSuccessEpochMillis = latest.createdAtEpochMillis,
                            consecutiveFailures = 0,
                            lastSnapshotId = latest.snapshotId,
                            lastResultCode = "RECOVERED_COMMITTED_SNAPSHOT"
                        )
                        recoveredFound = true
                        if (!PortableDataBackupWorkScheduler.writeState(context, state)) return Result.retry()
                    }
                }
            }
        }
        if (manual && recoveredFound) {
            if (automaticSchedule != null) {
                PortableDataBackupWorkScheduler.enqueueNext(context, automaticSchedule, state, now)
            }
            return Result.success()
        }
            val environment = collectEnvironment(context)

        val policyState = if (manual) PortableDataBackupRunState() else state
        val decision = PortableDataBackupSchedulePlanner.decide(schedule, policyState, now, environment)
        if (!decision.shouldRun) {
            if (!manual && decision.status != PortableDataBackupScheduleStatus.INVALID_STATE &&
                decision.status != PortableDataBackupScheduleStatus.INVALID_SCHEDULE) {
                PortableDataBackupWorkScheduler.enqueueNext(context, schedule, state, now)
            } else if (manual && automaticSchedule != null) {
                PortableDataBackupWorkScheduler.enqueueNext(context, automaticSchedule, state, now)
            }
            return Result.success()
        }

        val attempted = state.copy(lastAttemptEpochMillis = now, lastResultCode = "RUNNING")
        if (!PortableDataBackupWorkScheduler.writeState(context, attempted)) {
            if (!manual) {
                PortableDataBackupWorkScheduler.enqueueNext(context, schedule, state, now + 15L * 60L * 1000L)
            } else if (automaticSchedule != null) {
                PortableDataBackupWorkScheduler.enqueueNext(context, automaticSchedule, state, now + 15L * 60L * 1000L)
            }
            return Result.success()
        }

        val dataRoot = context.filesDir.toPath().resolve("data")
        val snapshot = runCatching {
            when {
                !java.nio.file.Files.exists(dataRoot, java.nio.file.LinkOption.NOFOLLOW_LINKS) ->
                    PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.DATA_ROOT_MISSING,
                        detail = "Portable data/ directory does not exist."
                    )
                java.nio.file.Files.isSymbolicLink(dataRoot) ||
                    !java.nio.file.Files.isDirectory(dataRoot, java.nio.file.LinkOption.NOFOLLOW_LINKS) ->
                    PortableDataSnapshotResult(
                        PortableDataSnapshotStatus.INVALID_DATA_TREE,
                        detail = "Portable data/ is not a safe directory."
                    )
                else -> {
                    val estimatedBytes = estimateDataBytes(dataRoot, schedule.maxEntries, schedule.maxSnapshotBytes)
                        ?: return@runCatching PortableDataSnapshotResult(
                            PortableDataSnapshotStatus.INVALID_DATA_TREE,
                            detail = "Data tree scan failed, contains unsafe entries, or exceeds configured quotas."
                        )
                    val freeBytes = android.os.StatFs(context.filesDir.absolutePath).availableBytes
                    val reserve = 128L * 1024L * 1024L
                    if (freeBytes < estimatedBytes + reserve) {
                        PortableDataSnapshotResult(
                            PortableDataSnapshotStatus.QUOTA_EXCEEDED,
                            detail = "Insufficient free storage for a safe snapshot and reserve."
                        )
                    } else PortableDataSnapshotStore(context.filesDir.toPath()).createSnapshot(
                        createdAtEpochMillis = System.currentTimeMillis(),
                        maxEntries = schedule.maxEntries,
                        maxTotalBytes = schedule.maxSnapshotBytes
                    )
                }
            }
        }.getOrElse {
            PortableDataSnapshotResult(
                PortableDataSnapshotStatus.IO_FAILURE,
                detail = "Snapshot worker failed safely: ${it.javaClass.simpleName}."
            )
        }

        // Trust existing history before extending it. Never retroactively sign
        // an unsigned ancestor: doing so would bless data whose origin was never
        // authenticated. Only the manifest created by this exact attempt may be
        // signed after the prior chain and its independent anchor are verified.
        val snapshotTrusted = if (snapshot?.created == true) runCatching {
            val root = context.filesDir.toPath()
            val store = PortableDataSnapshotStore(root)
            val keys = AndroidPortableDataKeyManager(context)
            val history = store.listSnapshots()?.sortedBy { it.generation }
                ?: error("Snapshot history is unavailable.")
            val newest = history.lastOrNull()
                ?: error("Snapshot history is empty.")
            check(newest.snapshotId == snapshot.manifest?.snapshotId &&
                newest.createdAtEpochMillis >= attempted.lastAttemptEpochMillis!!) {
                "Newest snapshot does not belong to this backup attempt."
            }
            val prior = history.dropLast(1)
            val signatures = keys.createSnapshotSignatureStore(root)
            check(prior.all { manifest ->
                signatures.verifySnapshot(manifest.snapshotId) && store.verifySnapshot(manifest.snapshotId)
            }) { "An ancestor snapshot is unsigned or its payload is invalid." }
            val priorIds = prior.map { it.snapshotId }
            val priorGeneration = prior.lastOrNull()?.generation ?: 0L
            val anchorFile = java.io.File(
                java.io.File(context.noBackupFilesDir, "orion-trust"),
                "snapshot-history.v1"
            )
            val priorHistoryTrusted = if (prior.isEmpty()) {
                !anchorFile.exists()
            } else {
                signatures.verifyHistory(priorIds, priorGeneration)
            }
            check(priorHistoryTrusted) { "Previous snapshot history anchor is missing or invalid." }
            check(store.verifySnapshot(newest.snapshotId)) { "Newest snapshot payload is invalid." }
            check(keys.signSnapshot(root, newest.snapshotId) &&
                signatures.verifySnapshot(newest.snapshotId)) {
                "Newest snapshot manifest signature could not be created and verified."
            }
            check(keys.recordVerifiedSnapshotHistory(
                root, history.map { it.snapshotId }, newest.generation
            )) { "Protected snapshot history anchor could not be advanced." }
            true
        }.getOrDefault(false) else false

        val completedAt = System.currentTimeMillis()
        val updated = if (snapshot?.created == true && snapshotTrusted) {
            attempted.copy(
                lastSuccessEpochMillis = completedAt,
                consecutiveFailures = 0,
                lastSnapshotId = snapshot.manifest?.snapshotId,
                lastResultCode = "CREATED"
            )
        } else {
            attempted.copy(
                consecutiveFailures = (attempted.consecutiveFailures + 1).coerceAtMost(30),
                lastResultCode = if (snapshot?.created == true && !snapshotTrusted) {
                    "SNAPSHOT_SIGNATURE_OR_TRUST_ANCHOR_FAILED"
                } else snapshot?.status?.name ?: "SNAPSHOT_EXCEPTION"
            )
        }
        val statePersisted = PortableDataBackupWorkScheduler.writeState(context, updated)
        if (!statePersisted) return Result.retry()
        notifyBackupResult(context, snapshot.created && snapshotTrusted, updated.lastResultCode ?: "UNKNOWN")
        if (!manual && schedule.enabled) {
            PortableDataBackupWorkScheduler.enqueueNext(context, schedule, updated, completedAt)
        } else if (manual && automaticSchedule != null) {
            PortableDataBackupWorkScheduler.enqueueNext(context, automaticSchedule, updated, completedAt)
        }
        return Result.success()
    }

    private fun notifyBackupResult(context: Context, success: Boolean, resultCode: String) {
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "orion_backup_status"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                manager.getNotificationChannel(channelId) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "Sauvegardes ORION", NotificationManager.IMPORTANCE_LOW)
                )
            }
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(if (success) "Sauvegarde ORION terminée" else "Sauvegarde ORION non effectuée")
                .setContentText(resultCode)
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    if (success) "Snapshot local créé et vérifié : $resultCode"
                    else "Aucun snapshot réussi. Résultat : $resultCode"
                ))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            NotificationManagerCompat.from(context).notify(0x4F52494F, notification)
        }
    }

    private fun estimateDataBytes(root: java.nio.file.Path, maxEntries: Int, maxBytes: Long): Long? {
        var entries = 0
        var total = 0L
        var invalidTree = false
        return try {
            java.nio.file.Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes):
                    java.nio.file.FileVisitResult {
                    if (java.nio.file.Files.isSymbolicLink(dir) || !attrs.isDirectory) {
                        invalidTree = true
                        return java.nio.file.FileVisitResult.TERMINATE
                    }
                    return java.nio.file.FileVisitResult.CONTINUE
                }

                override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes):
                    java.nio.file.FileVisitResult {
                    entries++
                    if (entries > maxEntries || java.nio.file.Files.isSymbolicLink(file) || !attrs.isRegularFile ||
                        attrs.size() < 0L || total > maxBytes - attrs.size()) {
                        invalidTree = true
                        return java.nio.file.FileVisitResult.TERMINATE
                    }
                    total += attrs.size()
                    return java.nio.file.FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: java.nio.file.Path, exc: java.io.IOException):
                    java.nio.file.FileVisitResult {
                    invalidTree = true
                    return java.nio.file.FileVisitResult.TERMINATE
                }
            })
            if (invalidTree || entries > maxEntries || total > maxBytes) null else total
        } catch (_: Exception) { null }
    }
}
