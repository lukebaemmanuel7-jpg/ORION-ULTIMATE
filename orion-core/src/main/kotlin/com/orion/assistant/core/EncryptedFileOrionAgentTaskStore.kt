package com.orion.assistant.core

import java.io.*
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.withLock

/**
 * Encrypted durable store. The host supplies an AES key from Android Keystore
 * or another OS-protected key store; this class never persists key material.
 * File locking serializes multiple instances and processes.
 */
class EncryptedFileOrionAgentTaskStore(
    directory: Path,
    private val key: SecretKey,
    private val maxTasks: Int = 256,
    private val staleRunningAfterMillis: Long = 600_000L,
    private val maxAttempts: Int = 3,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val archiveEnabled: Boolean = true
) : OrionAgentTaskStore {
    private val root: Path
    private val file: Path
    private val lockFile: Path
    private val processLock: ReentrantLock
    private val maxFileBytes: Long get() = if (archiveEnabled) 8L * 1024 * 1024 else 32L * 1024 * 1024
    private var archiveStore: EncryptedFileOrionAgentTaskStore? = null

    init {
        require(key.algorithm.equals("AES", ignoreCase = true))
        require(maxTasks in 1..2048)
        require(staleRunningAfterMillis in 1_000L..86_400_000L)
        require(maxAttempts in 1..10)
        val requested = directory.toAbsolutePath().normalize()
        var cursor: Path? = requested
        while (cursor != null) {
            require(!Files.isSymbolicLink(cursor)) { "Symbolic links are not allowed in the task-store path." }
            cursor = cursor.parent
        }
        Files.createDirectories(requested)
        root = requested.toRealPath()
        file = root.resolve("agent-tasks.enc")
        lockFile = root.resolve(".agent-tasks.lock")
        processLock = JVM_LOCKS.computeIfAbsent(root) { ReentrantLock() }
        if (archiveEnabled) {
            archiveStore = EncryptedFileOrionAgentTaskStore(
                directory = root.resolve("archive"),
                key = key,
                maxTasks = 512,
                staleRunningAfterMillis = staleRunningAfterMillis,
                maxAttempts = maxAttempts,
                nowEpochMillis = nowEpochMillis,
                archiveEnabled = false
            )
        }
    }

    override fun enqueue(task: OrionPersistedAgentTask): Boolean = enqueueBatch(listOf(task))

    override fun enqueueBatch(tasksToAdd: List<OrionPersistedAgentTask>): Boolean = exclusive {
        runCatching {
            if (tasksToAdd.isEmpty() || tasksToAdd.size > 3 ||
                tasksToAdd.any { !valid(it) || it.status != OrionAgentTaskStatus.QUEUED || it.attempt != 0 } ||
                tasksToAdd.map { it.id }.distinct().size != tasksToAdd.size
            ) return@runCatching false
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            if (tasksToAdd.any { it.id in tasks } || tasks.size + tasksToAdd.size > maxTasks) {
                return@runCatching false
            }
            if (tasksToAdd.any { child ->
                val parentId = child.parentTaskId ?: return@any false
                val parent = tasks[parentId] ?: return@any true
                (parent.teamId != child.teamId && child.teamId != "qa-01") ||
                    parent.status !in setOf(OrionAgentTaskStatus.RUNNING, OrionAgentTaskStatus.COMPLETED)
            }) return@runCatching false
            tasksToAdd.forEach { tasks[it.id] = it }
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    override fun archiveTerminalMissions(olderThanEpochMillis: Long, maxMissions: Int): Int = exclusive {
        require(olderThanEpochMillis > 0)
        require(maxMissions in 1..100)
        val archive = archiveStore ?: return@exclusive 0
        val active = readAll().associateBy { it.id }.toMutableMap()
        if (active.isEmpty()) return@exclusive 0
        val terminal = setOf(
            OrionAgentTaskStatus.COMPLETED,
            OrionAgentTaskStatus.FAILED,
            OrionAgentTaskStatus.BLOCKED,
            OrionAgentTaskStatus.SUSPENDED
        )
        fun rootId(task: OrionPersistedAgentTask): String? {
            var cursor = task
            val visited = mutableSetOf<String>()
            while (true) {
                val parentId = cursor.parentTaskId ?: break
                if (!visited.add(cursor.id)) return null
                cursor = active[parentId] ?: return null
            }
            return cursor.id
        }
        val groups = active.values.mapNotNull { task -> rootId(task)?.let { it to task } }
            .groupBy({ it.first }, { it.second })
            .values
            .filter { group ->
                group.isNotEmpty() &&
                    group.all { it.status in terminal && it.updatedAtEpochMillis <= olderThanEpochMillis } &&
                    group.all { task -> task.parentTaskId == null || group.any { parent -> parent.id == task.parentTaskId } }
            }
            .sortedBy { group -> group.maxOf { it.updatedAtEpochMillis } }
        var archivedMissions = 0
        for (group in groups) {
            if (archivedMissions >= maxMissions) break
            val committed = runCatching {
                archive.exclusive {
                    val archived = archive.readAll().associateBy { it.id }.toMutableMap()
                    if (group.any { task -> archived[task.id]?.let { it != task } == true }) {
                        false
                    } else if (archived.size + group.count { it.id !in archived } > archive.maxTasks) {
                        false
                    } else {
                        group.forEach { archived.putIfAbsent(it.id, it) }
                        archive.writeAll(archived.values.toList())
                        true
                    }
                }.also { copied ->
                    if (copied) {
                        group.forEach { active.remove(it.id) }
                        writeAll(active.values.toList())
                    }
                }
            }.getOrDefault(false)
            if (committed) archivedMissions += 1
        }
        archivedMissions
    }

    override fun archivedSnapshot(limit: Int): List<OrionPersistedAgentTask> {
        if (limit <= 0) return emptyList()
        // A damaged archive must not take down active mission reads. The archive remains
        // untouched; callers receive no entries until the archive is repaired or restored.
        return runCatching { archiveStore?.snapshot().orEmpty() }
            .getOrDefault(emptyList())
            .takeLast(limit.coerceAtMost(512))
    }

    override fun claimNext(nowEpochMillis: Long): OrionPersistedAgentTask? = exclusive {
        require(nowEpochMillis > 0)
        val tasks = readAll().associateBy { it.id }.toMutableMap()
        var dirty = false
        tasks.values.toList().filter {
            it.status == OrionAgentTaskStatus.RUNNING &&
                nowEpochMillis >= it.updatedAtEpochMillis &&
                nowEpochMillis - it.updatedAtEpochMillis >= staleRunningAfterMillis
        }.forEach { stale ->
            tasks[stale.id] = if (stale.attempt >= maxAttempts) {
                stale.copy(status = OrionAgentTaskStatus.FAILED,
                    errorCode = "agent_execution_interrupted", updatedAtEpochMillis = nowEpochMillis)
            } else {
                val recovered = OrionAgentTaskTransition(
                    fromStatus = OrionAgentTaskStatus.RUNNING,
                    toStatus = OrionAgentTaskStatus.QUEUED,
                    atEpochMillis = nowEpochMillis,
                    reasonCode = "worker_recovery"
                )
                stale.copy(
                    status = OrionAgentTaskStatus.QUEUED,
                    errorCode = "agent_execution_interrupted",
                    updatedAtEpochMillis = nowEpochMillis,
                    transitions = (stale.transitions + recovered).takeLast(MAX_TRANSITIONS)
                )
            }
            dirty = true
        }
        dirty = reconcileWaitingParents(tasks, nowEpochMillis) || dirty;

        val next = tasks.values.filter { it.status == OrionAgentTaskStatus.QUEUED }
            .minWithOrNull(compareBy<OrionPersistedAgentTask> { it.createdAtEpochMillis }.thenBy { it.id })
        if (next == null) {
            if (dirty) writeAll(tasks.values.toList())
            return@exclusive null
        }
        val recoveredInSameTransaction = next.transitions.lastOrNull()?.let {
            it.fromStatus == OrionAgentTaskStatus.RUNNING &&
                it.toStatus == OrionAgentTaskStatus.QUEUED &&
                it.reasonCode == "worker_recovery" &&
                it.atEpochMillis == nowEpochMillis
        } == true
        val claimTransition = if (recoveredInSameTransaction) {
            OrionAgentTaskTransition(
                fromStatus = OrionAgentTaskStatus.QUEUED,
                toStatus = OrionAgentTaskStatus.RUNNING,
                atEpochMillis = nowEpochMillis,
                reasonCode = "worker_reclaimed_after_recovery"
            )
        } else null
        val claimed = next.copy(
            status = OrionAgentTaskStatus.RUNNING,
            attempt = next.attempt + 1,
            errorCode = null,
            updatedAtEpochMillis = nowEpochMillis,
            transitions = if (claimTransition == null) next.transitions
                else (next.transitions + claimTransition).takeLast(MAX_TRANSITIONS)
        )
        tasks[claimed.id] = claimed
        writeAll(tasks.values.toList())
        claimed
    }

    override fun awaitChildren(taskId: String): Boolean = exclusive {
        runCatching {
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.RUNNING) return@runCatching false
            val children = tasks.values.filter { it.parentTaskId == taskId }
            if (children.isEmpty()) return@runCatching false
            tasks[taskId] = current.copy(
                status = OrionAgentTaskStatus.WAITING_CHILDREN,
                output = null,
                errorCode = null,
                updatedAtEpochMillis = nowEpochMillis()
            )
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    override fun complete(taskId: String, output: String): Boolean = exclusive {
        runCatching {
            require(output.isNotBlank() && output.length <= MAX_OUTPUT)
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.RUNNING) return@runCatching false
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(status = OrionAgentTaskStatus.COMPLETED,
                output = output, errorCode = null, updatedAtEpochMillis = now)
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    override fun fail(taskId: String, errorCode: String, blocked: Boolean): Boolean = exclusive {
        runCatching {
            require(errorCode.matches(ERROR_PATTERN))
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.RUNNING) return@runCatching false
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(
                status = if (blocked) OrionAgentTaskStatus.BLOCKED else OrionAgentTaskStatus.FAILED,
                errorCode = errorCode, updatedAtEpochMillis = now)
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    /**
     * QA-01 BLOCKED is an explicit suspension, not a destructive failure:
     * preserve the reviewed output and persist a bounded reason code.
     */
    override fun suspendCompleted(taskId: String, reasonCode: String): Boolean = exclusive {
        runCatching {
            require(reasonCode.matches(ERROR_PATTERN))
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.COMPLETED) return@runCatching false
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(
                status = OrionAgentTaskStatus.SUSPENDED,
                errorCode = reasonCode,
                updatedAtEpochMillis = now
            )
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    /** Resume a suspended deliverable with a caller-supplied revised instruction. */
    override fun resumeSuspended(taskId: String, revisedPrompt: String): Boolean = exclusive {
        runCatching {
            if (revisedPrompt.isBlank() || revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.SUSPENDED) return@runCatching false
            val priorOutput = current.output.orEmpty().take(4_000)
            val contextHeader = "CONTEXTE DE REPRISE QA-01\nMotif : ${current.errorCode}\nLivrable précédent :\n"
            val prefix = contextHeader + priorOutput + "\n\nInstructions révisées :\n"
            if (prefix.length + revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val resumedPrompt = prefix + revisedPrompt
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(
                status = OrionAgentTaskStatus.QUEUED,
                prompt = resumedPrompt,
                attempt = 0,
                output = null,
                errorCode = null,
                updatedAtEpochMillis = now
            )
            reopenFailedAncestors(tasks, current.parentTaskId, now)
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    /** Retry a failed leaf task after explicit revised instructions; BLOCKED is never bypassed. */
    override fun retryFailed(taskId: String, revisedPrompt: String): Boolean = exclusive {
        runCatching {
            if (revisedPrompt.isBlank() || revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            if (current.status != OrionAgentTaskStatus.FAILED ||
                current.errorCode == "child_task_failed" ||
                tasks.values.any { it.parentTaskId == taskId }
            ) return@runCatching false
            val prefix = "REPRISE APRÈS ÉCHEC\nErreur précédente : ${current.errorCode}\nInstructions précédentes :\n" +
                current.prompt.take(4_000) + "\n\nInstructions révisées :\n"
            if (prefix.length + revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(
                status = OrionAgentTaskStatus.QUEUED,
                prompt = prefix + revisedPrompt,
                attempt = 0,
                output = null,
                errorCode = null,
                updatedAtEpochMillis = now
            )
            reopenFailedAncestors(tasks, current.parentTaskId, now)
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    /**
     * Re-evaluate a blocked leaf only for known permission/provider conditions.
     * The task is returned to the normal queue; authorization is checked again by CORE.
     */
    override fun retryBlocked(taskId: String, revisedPrompt: String): Boolean = exclusive {
        runCatching {
            if (revisedPrompt.isBlank() || revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val tasks = readAll().associateBy { it.id }.toMutableMap()
            val current = tasks[taskId] ?: return@runCatching false
            val retryableBlock = current.errorCode in setOf(
                "authorization_denied",
                "delegation_unavailable"
            )
            if (current.status != OrionAgentTaskStatus.BLOCKED ||
                !retryableBlock ||
                tasks.values.any { it.parentTaskId == taskId }
            ) return@runCatching false
            val prefix = "RÉÉVALUATION APRÈS BLOCAGE\nMotif précédent : ${current.errorCode}\n" +
                "Les contrôles d'autorisation doivent être vérifiés à nouveau.\nInstructions révisées :\n"
            if (prefix.length + revisedPrompt.length > MAX_PROMPT) return@runCatching false
            val now = nowEpochMillis()
            tasks[taskId] = current.copy(
                status = OrionAgentTaskStatus.QUEUED,
                prompt = prefix + revisedPrompt,
                attempt = 0,
                output = null,
                errorCode = null,
                updatedAtEpochMillis = now
            )
            reopenFailedAncestors(tasks, current.parentTaskId, now)
            reconcileWaitingParents(tasks, now)
            writeAll(tasks.values.toList())
            true
        }.getOrDefault(false)
    }

    private fun reopenFailedAncestors(
        tasks: MutableMap<String, OrionPersistedAgentTask>,
        firstParentId: String?,
        nowEpochMillis: Long
    ) {
        var ancestorId = firstParentId
        val visited = mutableSetOf<String>()
        while (ancestorId != null && visited.add(ancestorId)) {
            val ancestor = tasks[ancestorId] ?: break
            if (ancestor.status == OrionAgentTaskStatus.FAILED &&
                ancestor.errorCode == "child_task_failed"
            ) {
                tasks[ancestor.id] = ancestor.copy(
                    status = OrionAgentTaskStatus.WAITING_CHILDREN,
                    output = null,
                    errorCode = null,
                    updatedAtEpochMillis = nowEpochMillis
                )
                ancestorId = ancestor.parentTaskId
            } else {
                break
            }
        }
    }

    /**
     * Resolve waiting parent missions in the same durable transaction as a child
     * reaches a terminal state. This avoids relying on an extra worker wake-up.
     */
    private fun reconcileWaitingParents(
        tasks: MutableMap<String, OrionPersistedAgentTask>,
        nowEpochMillis: Long
    ): Boolean {
        var changed = false
        var passChanged: Boolean
        // A leaf completion may unlock a child mission and, in turn, its parent.
        // A later QA suspension can also invalidate an already completed aggregate.
        // Iterate to a fixed point so nested hierarchies settle in this same transaction.
        do {
            passChanged = false
            tasks.values.filter {
                it.status == OrionAgentTaskStatus.WAITING_CHILDREN ||
                    it.status == OrionAgentTaskStatus.COMPLETED
            }.toList().forEach { parent ->
                val children = tasks.values.filter { it.parentTaskId == parent.id }
                if (children.isNotEmpty() && children.all {
                        it.status in setOf(
                            OrionAgentTaskStatus.COMPLETED,
                            OrionAgentTaskStatus.FAILED,
                            OrionAgentTaskStatus.BLOCKED,
                            OrionAgentTaskStatus.SUSPENDED
                        )
                    }) {
                    val failed = children.filter { it.status != OrionAgentTaskStatus.COMPLETED }
                    val reconciled = when {
                        failed.isNotEmpty() -> parent.copy(
                            status = OrionAgentTaskStatus.FAILED,
                            output = null,
                            errorCode = "child_task_failed",
                            updatedAtEpochMillis = nowEpochMillis
                        )
                        parent.status == OrionAgentTaskStatus.WAITING_CHILDREN -> {
                            val summary = children.sortedBy { it.createdAtEpochMillis }
                                .joinToString("\n") { "• ${it.title}: ${it.output.orEmpty().take(4_000)}" }
                                .take(MAX_OUTPUT)
                            parent.copy(
                                status = OrionAgentTaskStatus.COMPLETED,
                                output = "Travaux délégués terminés (${children.size}/${children.size}).\n$summary",
                                errorCode = null,
                                updatedAtEpochMillis = nowEpochMillis
                            )
                        }
                        else -> null
                    }
                    if (reconciled != null) {
                        tasks[parent.id] = reconciled
                        changed = true
                        passChanged = true
                    }
                }
            }
        } while (passChanged)
        return changed
    }

    /** Diagnostic snapshot. The on-disk representation remains encrypted. */
    fun snapshot(): List<OrionPersistedAgentTask> = exclusive {
        readAll().sortedBy { it.createdAtEpochMillis }
    }

    private fun <T> exclusive(action: () -> T): T = processLock.withLock {
        require(!Files.isSymbolicLink(lockFile))
        FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
            channel.lock().use { action() }
        }
    }

    private fun readAll(): List<OrionPersistedAgentTask> {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        require(!Files.isSymbolicLink(file) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
        val size = Files.size(file)
        require(size in 44L..maxFileBytes)
        val input = DataInputStream(ByteArrayInputStream(Files.readAllBytes(file)))
        val magic = ByteArray(MAGIC.size).also(input::readFully)
        require(magic.contentEquals(MAGIC))
        val fileVersion = input.readInt()
        require(fileVersion in 1..VERSION)
        val nonce = ByteArray(12).also(input::readFully)
        val encrypted = ByteArray(input.available()).also(input::readFully)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC + ByteBuffer.allocate(4).putInt(fileVersion).array())
        val payload = DataInputStream(ByteArrayInputStream(cipher.doFinal(encrypted)))
        val count = payload.readInt()
        require(count in 0..maxTasks)
        val result = ArrayList<OrionPersistedAgentTask>(count)
        repeat(count) {
            val task = OrionPersistedAgentTask(
                id = payload.readText(64), teamId = payload.readText(64),
                agentId = payload.readText(64), title = payload.readText(160),
                prompt = payload.readText(MAX_PROMPT), createdAtEpochMillis = payload.readLong(),
                status = OrionAgentTaskStatus.valueOf(payload.readText(16)), attempt = payload.readInt(),
                output = if (payload.readBoolean()) payload.readText(MAX_OUTPUT) else null,
                errorCode = if (payload.readBoolean()) payload.readText(64) else null,
                updatedAtEpochMillis = payload.readLong(),
                parentTaskId = if (fileVersion >= 2 && payload.readBoolean()) payload.readText(64) else null,
                transitions = if (fileVersion >= 3) {
                    val transitionCount = payload.readInt()
                    require(transitionCount in 0..MAX_TRANSITIONS)
                    List(transitionCount) {
                        val from = if (payload.readBoolean()) OrionAgentTaskStatus.valueOf(payload.readText(16)) else null
                        val to = OrionAgentTaskStatus.valueOf(payload.readText(16))
                        val at = payload.readLong()
                        val reason = payload.readText(64)
                        OrionAgentTaskTransition(from, to, at, reason)
                    }
                } else emptyList()
            )
            require(valid(task))
            result += task
        }
        require(payload.available() == 0 && result.map { it.id }.distinct().size == result.size)
        return result
    }

    private fun writeAll(tasks: List<OrionPersistedAgentTask>) {
        require(tasks.size <= maxTasks && tasks.all(::valid))
        require(tasks.map { it.id }.distinct().size == tasks.size)
        // Compare against the prior durable snapshot to capture every status transition,
        // including recovery and nested-parent reconciliation, without logging prompts.
        val previous = if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) readAll().associateBy { it.id } else emptyMap()
        val audited = tasks.map { task ->
            val old = previous[task.id]
            if (old == null && !archiveEnabled) {
                task.copy(transitions = task.transitions.takeLast(MAX_TRANSITIONS))
            } else if (old == null || old.status != task.status) {
                val event = OrionAgentTaskTransition(
                    fromStatus = old?.status,
                    toStatus = task.status,
                    atEpochMillis = task.updatedAtEpochMillis,
                    reasonCode = when {
                        old == null -> "task_enqueued"
                        task.errorCode == "agent_execution_interrupted" -> "worker_recovery"
                        task.errorCode == "child_task_failed" -> "child_reconciliation"
                        task.status == OrionAgentTaskStatus.RUNNING -> "worker_claimed"
                        task.status == OrionAgentTaskStatus.WAITING_CHILDREN -> "delegation_wait"
                        task.status == OrionAgentTaskStatus.COMPLETED -> "task_completed"
                        task.status == OrionAgentTaskStatus.SUSPENDED -> "qa_suspended"
                        task.status == OrionAgentTaskStatus.BLOCKED -> "task_blocked"
                        task.status == OrionAgentTaskStatus.FAILED -> "task_failed"
                        else -> "task_requeued"
                    }
                )
                task.copy(transitions = (old?.transitions.orEmpty() + task.transitions + event).distinct().takeLast(MAX_TRANSITIONS))
            } else task.copy(transitions = (old.transitions + task.transitions).distinct().takeLast(MAX_TRANSITIONS))
        }
        require(audited.all(::valid))
        val plain = ByteArrayOutputStream()
        DataOutputStream(plain).use { out ->
            out.writeInt(audited.size)
            audited.sortedBy { it.createdAtEpochMillis }.forEach { task ->
                out.writeText(task.id, 64); out.writeText(task.teamId, 64)
                out.writeText(task.agentId, 64); out.writeText(task.title, 160)
                out.writeText(task.prompt, MAX_PROMPT); out.writeLong(task.createdAtEpochMillis)
                out.writeText(task.status.name, 16); out.writeInt(task.attempt)
                out.writeBoolean(task.output != null); task.output?.let { out.writeText(it, MAX_OUTPUT) }
                out.writeBoolean(task.errorCode != null); task.errorCode?.let { out.writeText(it, 64) }
                out.writeLong(task.updatedAtEpochMillis)
                out.writeBoolean(task.parentTaskId != null)
                task.parentTaskId?.let { out.writeText(it, 64) }
                out.writeInt(task.transitions.size)
                task.transitions.forEach { event ->
                    out.writeBoolean(event.fromStatus != null)
                    event.fromStatus?.let { out.writeText(it.name, 16) }
                    out.writeText(event.toStatus.name, 16)
                    out.writeLong(event.atEpochMillis)
                    out.writeText(event.reasonCode, 64)
                }
            }
        }
        val nonce = ByteArray(12).also(RANDOM::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC + ByteBuffer.allocate(4).putInt(VERSION).array())
        val encrypted = cipher.doFinal(plain.toByteArray())
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.write(MAGIC); out.writeInt(VERSION); out.write(nonce); out.write(encrypted)
            }
        }.toByteArray()
        require(bytes.size.toLong() <= maxFileBytes)
        val temporary = root.resolve(".agent-tasks." + UUID.randomUUID() + ".tmp")
        try {
            FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            runCatching { FileChannel.open(root, StandardOpenOption.READ).use { it.force(true) } }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun valid(task: OrionPersistedAgentTask): Boolean =
        task.id.matches(ID_PATTERN) && task.teamId.matches(ID_PATTERN) && task.agentId.matches(ID_PATTERN) &&
            task.title.isNotBlank() && task.title.length <= 160 &&
            task.prompt.isNotBlank() && task.prompt.length <= MAX_PROMPT &&
            task.createdAtEpochMillis > 0 && task.updatedAtEpochMillis >= task.createdAtEpochMillis &&
            task.attempt in 0..10 &&
            (task.parentTaskId == null || task.parentTaskId.matches(ID_PATTERN)) &&
            (task.output == null || (task.output.isNotBlank() && task.output.length <= MAX_OUTPUT)) &&
            (task.errorCode == null || task.errorCode.matches(ERROR_PATTERN)) &&
            task.transitions.size <= MAX_TRANSITIONS &&
            task.transitions.all { event -> event.atEpochMillis > 0 && event.reasonCode.matches(ERROR_PATTERN) && (event.fromStatus == null || event.fromStatus != event.toStatus) } &&
            when (task.status) {
                OrionAgentTaskStatus.QUEUED -> task.output == null
                OrionAgentTaskStatus.RUNNING -> task.output == null && task.attempt > 0
                OrionAgentTaskStatus.WAITING_CHILDREN -> task.output == null && task.errorCode == null && task.attempt > 0
                OrionAgentTaskStatus.COMPLETED -> task.output != null && task.errorCode == null
                OrionAgentTaskStatus.FAILED, OrionAgentTaskStatus.BLOCKED ->
                    task.output == null && task.errorCode != null
                OrionAgentTaskStatus.SUSPENDED -> task.output != null && task.errorCode != null
            }

    private fun DataInputStream.readText(max: Int): String {
        val size = readInt()
        require(size in 0..(max * 4))
        val bytes = ByteArray(size).also(::readFully)
        val value = bytes.toString(Charsets.UTF_8)
        require(value.toByteArray(Charsets.UTF_8).contentEquals(bytes) && value.length <= max)
        return value
    }

    private fun DataOutputStream.writeText(value: String, max: Int) {
        require(value.length <= max)
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= max * 4)
        writeInt(bytes.size); write(bytes)
    }

    companion object {
        private const val VERSION = 3
        private const val MAX_TRANSITIONS = 32
        private const val MAX_PROMPT = 16_384
        private const val MAX_OUTPUT = 32_768
        private val MAGIC = byteArrayOf(0x4f,0x52,0x41,0x47,0x54,0x53,0x4b,0x31)
        private val RANDOM = SecureRandom()
        private val JVM_LOCKS = ConcurrentHashMap<Path, ReentrantLock>()
        private val ID_PATTERN = Regex("[a-z][a-z0-9_.-]{1,63}")
        private val ERROR_PATTERN = Regex("[a-z][a-z0-9_.-]{1,63}")
    }
}
