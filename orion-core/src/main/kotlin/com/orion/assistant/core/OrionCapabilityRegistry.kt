package com.orion.assistant.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

enum class OrionCapabilityPermission {
    READ_MEMORY, WRITE_MEMORY, READ_KNOWLEDGE, WRITE_KNOWLEDGE,
    READ_FILES, WRITE_FILES, NETWORK,
    MICROPHONE, CAMERA, ORION_NAVIGATION, DEVICE_ACTION, EXTERNAL_ACCOUNT
}

data class OrionCapabilityDescriptor(
    val id: String,
    val title: String,
    val requiredPermissions: Set<OrionCapabilityPermission> = emptySet(),
    val destructive: Boolean = false
)

data class OrionCapabilityRequest(
    val capabilityId: String,
    val arguments: Map<String, String> = emptyMap(),
    /** Legacy compatibility only. A boolean is never accepted as proof of consent. */
    @Deprecated("Use a one-time action-bound confirmationToken.")
    val confirmed: Boolean = false,
    val confirmationToken: String? = null
)

enum class OrionCapabilityStatus {
    SUCCESS, NOT_FOUND, PERMISSION_DENIED, CONFIRMATION_REQUIRED,
    INVALID_REQUEST, EXECUTION_ERROR
}

data class OrionCapabilityResult(
    val status: OrionCapabilityStatus,
    val message: String,
    val data: Map<String, String> = emptyMap()
)

fun interface OrionCapabilityPermissionChecker {
    /** Must consult the host's real permission/consent state; default is deny. */
    fun isGranted(permission: OrionCapabilityPermission): Boolean
}

fun interface OrionCapabilityHandler {
    fun execute(arguments: Map<String, String>): Map<String, String>
}

/**
 * Single platform-independent capability registry.
 * Permission is checked for every call; destructive actions require a
 * one-time token bound to the exact capability and argument set.
 */
class OrionCapabilityRegistry(
    private val maxArguments: Int = 32,
    private val maxValueCharacters: Int = 8_192,
    private val permissionChecker: OrionCapabilityPermissionChecker = OrionCapabilityPermissionChecker { false },
    private val confirmationVerifier: OrionActionConfirmationVerifier = OrionActionConfirmationVerifier { _, _, _ -> false },
    private val auditSink: OrionCapabilityAuditSink = UnavailableOrionCapabilityAuditSink,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis
) {
    private data class Entry(
        val descriptor: OrionCapabilityDescriptor,
        val handler: OrionCapabilityHandler
    )

    private val entries = LinkedHashMap<String, Entry>()

    init {
        require(maxArguments > 0)
        require(maxValueCharacters > 0)
    }

    private fun argumentsDigest(arguments: Map<String, String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        arguments.toSortedMap().forEach { (key, value) ->
            listOf(key, value).forEach { field ->
                val bytes = field.toByteArray(StandardCharsets.UTF_8)
                digest.update((bytes.size ushr 24).toByte())
                digest.update((bytes.size ushr 16).toByte())
                digest.update((bytes.size ushr 8).toByte())
                digest.update(bytes.size.toByte())
                digest.update(bytes)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun recordRejectedAudit(
        capabilityId: String,
        arguments: Map<String, String>,
        outcome: String
    ): Boolean = runCatching {
        if (!capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) return@runCatching false
        auditSink.append(
            OrionCapabilityAuditEvent(
                occurredAtEpochMillis = nowEpochMillis(),
                capabilityId = capabilityId,
                phase = OrionCapabilityAuditEvent.Phase.REJECTED,
                argumentsSha256 = argumentsDigest(arguments),
                outcome = outcome
            )
        )
    }.getOrDefault(false)

    @Synchronized
    fun register(descriptor: OrionCapabilityDescriptor, handler: OrionCapabilityHandler): Boolean {
        val id = descriptor.id.trim()
        if (!id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) ||
            descriptor.title.isBlank() || entries.containsKey(id)
        ) return false
        entries[id] = Entry(
            descriptor.copy(id = id, requiredPermissions = descriptor.requiredPermissions.toSet()),
            handler
        )
        return true
    }

    @Synchronized
    fun available(): List<OrionCapabilityDescriptor> =
        entries.values.map { it.descriptor }

    fun execute(request: OrionCapabilityRequest): OrionCapabilityResult {
        // Validate before hashing: malformed/untrusted input must never trigger
        // unbounded audit work or be copied into the journal.
        val invalidReason = when {
            !request.capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")) ->
                "invalid_capability_id"
            request.arguments.size > maxArguments ->
                "too_many_arguments"
            request.arguments.any { (key, value) ->
                key.isBlank() || key.length > 128 || value.length > maxValueCharacters
            } -> "invalid_argument"
            else -> null
        }
        if (invalidReason != null) {
            // Use a fixed sentinel and an empty digest input; never inspect or
            // persist malformed identifiers or oversized argument payloads.
            recordRejectedAudit("invalid_request", emptyMap(), invalidReason)
            return OrionCapabilityResult(
                OrionCapabilityStatus.INVALID_REQUEST,
                "La requête de capacité est invalide ou dépasse les limites autorisées."
            )
        }

        val entry = synchronized(this) { entries[request.capabilityId] }
            ?: run {
                recordRejectedAudit(request.capabilityId, request.arguments, "capability_not_found")
                return OrionCapabilityResult(
                    OrionCapabilityStatus.NOT_FOUND,
                    "Cette capacité n'est pas installée ou n'est pas disponible."
                )
            }

        val permissionsGranted = try {
            entry.descriptor.requiredPermissions.all(permissionChecker::isGranted)
        } catch (_: Exception) {
            false
        }
        if (!permissionsGranted) {
            val audited = recordRejectedAudit(request.capabilityId, request.arguments, "permission_denied")
            return OrionCapabilityResult(
                OrionCapabilityStatus.PERMISSION_DENIED,
                if (audited) "Autorisation absente ou impossible à vérifier."
                else "Autorisation refusée ; l'échec de journalisation a également été signalé."
            )
        }

        if (entry.descriptor.destructive) {
            val token = request.confirmationToken
            val confirmed = token != null && try {
                confirmationVerifier.consume(token, request.capabilityId, request.arguments)
            } catch (_: Exception) {
                false
            }
            if (!confirmed) {
                val audited = recordRejectedAudit(request.capabilityId, request.arguments, "confirmation_missing_or_invalid")
                return OrionCapabilityResult(
                    OrionCapabilityStatus.CONFIRMATION_REQUIRED,
                    if (audited) "Une confirmation utilisateur récente, unique et liée à cette action est requise."
                    else "Confirmation requise ; l'échec de journalisation a également été signalé."
                )
            }
        }

        val argumentsDigest = argumentsDigest(request.arguments)
        val started = runCatching {
            auditSink.append(
                OrionCapabilityAuditEvent(
                    occurredAtEpochMillis = nowEpochMillis(),
                    capabilityId = request.capabilityId,
                    phase = OrionCapabilityAuditEvent.Phase.STARTED,
                    argumentsSha256 = argumentsDigest,
                    outcome = "authorized"
                )
            )
        }.getOrDefault(false)
        if (!started) {
            return OrionCapabilityResult(
                OrionCapabilityStatus.EXECUTION_ERROR,
                "Journal d'audit indisponible : exécution bloquée par sécurité."
            )
        }

        val execution = try {
            val output = entry.handler.execute(request.arguments)
            if (output.size > maxArguments || output.any { (key, value) ->
                    key.isBlank() || key.length > 128 || value.length > maxValueCharacters
                }
            ) OrionCapabilityResult(
                OrionCapabilityStatus.EXECUTION_ERROR,
                "Le résultat du module dépasse les limites autorisées."
            ) else OrionCapabilityResult(
                OrionCapabilityStatus.SUCCESS,
                "Capacité exécutée.",
                output.toMap()
            )
        } catch (_: Exception) {
            OrionCapabilityResult(
                OrionCapabilityStatus.EXECUTION_ERROR,
                "La capacité a échoué. Aucune réussite n'est déclarée."
            )
        }
        val finished = runCatching {
            auditSink.append(
                OrionCapabilityAuditEvent(
                    occurredAtEpochMillis = nowEpochMillis(),
                    capabilityId = request.capabilityId,
                    phase = OrionCapabilityAuditEvent.Phase.FINISHED,
                    argumentsSha256 = argumentsDigest,
                    outcome = execution.status.name.lowercase()
                )
            )
        }.getOrDefault(false)
        if (!finished) {
            return OrionCapabilityResult(
                OrionCapabilityStatus.EXECUTION_ERROR,
                if (execution.status == OrionCapabilityStatus.SUCCESS) {
                    "Action exécutée, mais sa clôture d'audit n'a pas été persistée. Vérification requise."
                } else {
                    "Échec de capacité ; la clôture d'audit n'a pas été persistée."
                }
            )
        }
        return execution
    }
}
