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