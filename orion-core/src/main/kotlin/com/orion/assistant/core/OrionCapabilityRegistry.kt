package com.orion.assistant.core

enum class OrionCapabilityPermission {
    READ_MEMORY, WRITE_MEMORY, READ_FILES, WRITE_FILES, NETWORK,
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
    private val confirmationVerifier: OrionActionConfirmationVerifier = OrionActionConfirmationVerifier { _, _, _ -> false }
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
        if (request.capabilityId.isBlank() ||
            request.arguments.size > maxArguments ||
            request.arguments.any { (key, value) ->
                key.isBlank() || key.length > 128 || value.length > maxValueCharacters
            }
        ) return OrionCapabilityResult(
            OrionCapabilityStatus.INVALID_REQUEST,
            "La requête de capacité est invalide ou dépasse les limites autorisées."
        )

        val entry = synchronized(this) { entries[request.capabilityId] }
            ?: return OrionCapabilityResult(
                OrionCapabilityStatus.NOT_FOUND,
                "Cette capacité n'est pas installée ou n'est pas disponible."
            )

        val permissionsGranted = try {
            entry.descriptor.requiredPermissions.all(permissionChecker::isGranted)
        } catch (_: Exception) {
            false
        }
        if (!permissionsGranted) {
            return OrionCapabilityResult(
                OrionCapabilityStatus.PERMISSION_DENIED,
                "Autorisation absente ou impossible à vérifier."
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
                return OrionCapabilityResult(
                    OrionCapabilityStatus.CONFIRMATION_REQUIRED,
                    "Une confirmation utilisateur récente, unique et liée à cette action est requise."
                )
            }
        }

        return try {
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
    }
}
