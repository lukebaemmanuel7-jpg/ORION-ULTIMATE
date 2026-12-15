package com.orion.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.orion.assistant.core.EncryptedFileOrionAgentTaskStore
import com.orion.assistant.core.OrionAgentModelProvider
import com.orion.assistant.core.OrionAgentOrchestrator
import com.orion.assistant.core.OrionAgentOrganization
import com.orion.assistant.core.OrionAgentProviderRegistry
import com.orion.assistant.core.OrionModelGateway
import com.orion.assistant.core.OrionModelRequest
import com.orion.assistant.core.OrionPersistedAgentTask
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Bridges a registered ORION specialist to the existing CORE model gateway.
 * The gateway/router remains responsible for local-first provider selection.
 */
class AndroidOrionModelGatewayAgentProvider(
    private val agentId: String,
    private val gateway: OrionModelGateway,
    private val memories: (String) -> List<OrionKnowledgeItem> = { emptyList() },
    private val knowledge: () -> List<OrionKnowledgeItem> = { emptyList() }
) : OrionAgentModelProvider {
    override fun generate(prompt: String): String {
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARACTERS)
        val role = OrionAgentOrganization.agent(agentId)
            ?: throw IllegalArgumentException("agent_not_declared")
        val framedPrompt = buildString {
            append("Tu es ").append(role.displayName).append(", spécialiste ORION de l'équipe ")
                .append(role.teamId).append(".\n")
            append("Responsabilité : ").append(role.responsibility).append("\n")
            append("Respecte strictement le périmètre de ton rôle. N'affirme jamais avoir exécuté ")
                .append("une action ou un test qui n'a pas réellement été effectué. Distingue faits, ")
                .append("hypothèses, limites et résultats. Réponds en français.\n\n")
            append("MISSION :\n").append(prompt)
        }
        val result = gateway.generate(
            OrionModelRequest(
                userMessage = framedPrompt,
                conversation = emptyList(),
                memories = memories(prompt).take(3),
                knowledge = knowledge().take(4),
                languageHint = "fr",
                maxOutputCharacters = MAX_OUTPUT_CHARACTERS
            )
        ) ?: throw IllegalStateException("model_unavailable")
        if (result.answer.isBlank()) throw IllegalStateException("empty_model_response")
        return result.answer
    }

    private companion object {
        const val MAX_PROMPT_CHARACTERS = 16_384
        const val MAX_OUTPUT_CHARACTERS = 8_000
    }
}

/**
 * Android host composition root. The task journal uses a dedicated non-exportable
 * Android Keystore key. Only explicitly enabled agents receive provider bindings.
 * Authorization is injected and checked for every task before model execution.
 */
class AndroidOrionAgentRuntime private constructor(
    val taskStore: EncryptedFileOrionAgentTaskStore,
    val providerRegistry: OrionAgentProviderRegistry,
    val orchestrator: OrionAgentOrchestrator
) {
    /** Queue independent QA review after a non-QA agent has completed a deliverable or parent mission. */
    fun enqueueIndependentQaReview(
        completedTask: OrionPersistedAgentTask,
        output: String
    ): Boolean {
        val role = OrionAgentOrganization.agent(completedTask.agentId) ?: return false
        if (role.teamId == "qa-01" ||
            completedTask.status != com.orion.assistant.core.OrionAgentTaskStatus.COMPLETED ||
            output.isBlank()
        ) return false
        val stableId = "qa-" + java.util.UUID.nameUUIDFromBytes(
            completedTask.id.toByteArray(Charsets.UTF_8)
        ).toString().lowercase()
        if (taskStore.snapshot().any { it.id == stableId }) return true
        val objective = """
            Tu es QA-01, responsable de la décision indépendante. Examine directement ce livrable;
            ne délègue pas cette revue. Ne prétends jamais avoir exécuté des tests ou inspecté
            des fichiers non fournis. Distingue faits, preuves, hypothèses et limites.
            Termine obligatoirement par le marqueur ORION_QA_VERDICT_V1 sur une ligne,
            puis un objet JSON strict de la forme:
            {"verdict":"PASS|NEEDS_WORK|BLOCKED","findings":["constat vérifiable"]}
            PASS exige findings vide. NEEDS_WORK et BLOCKED exigent au moins un constat.
            Maximum cinq constats, chacun limité à 400 caractères.
            Agent : ${completedTask.agentId}
            Mission : ${completedTask.title}
            Livrable :
            ${output.take(7_000)}
        """.trimIndent()
        val review = OrionPersistedAgentTask(
            id = stableId,
            teamId = "qa-01",
            agentId = "qa.core",
            title = "QA indépendante — ${completedTask.title}".take(160),
            prompt = objective,
            createdAtEpochMillis = System.currentTimeMillis(),
            parentTaskId = completedTask.id
        )
        return taskStore.enqueueBatch(listOf(review))
    }

    /**
     * Queue at most one bounded remediation pass for a reviewed deliverable.
     * A correction is linked to its source task and receives its own independent QA.
     * Corrections are never recursively corrected: this prevents QA/rework loops.
     */
    fun enqueueCorrection(
        qaTask: OrionPersistedAgentTask,
        review: com.orion.assistant.core.OrionQaReview
    ): Boolean {
        if (review.verdict != com.orion.assistant.core.OrionQaVerdict.NEEDS_WORK ||
            qaTask.teamId != "qa-01" || qaTask.agentId != "qa.core"
        ) return false
        val sourceId = qaTask.parentTaskId ?: return false
        val source = taskStore.snapshot().firstOrNull { it.id == sourceId } ?: return false
        if (source.status != com.orion.assistant.core.OrionAgentTaskStatus.COMPLETED ||
            source.teamId == "qa-01" || source.agentId.startsWith("qa.") || source.id.startsWith("fix-")
        ) return false
        val correctionId = "fix-" + java.util.UUID.nameUUIDFromBytes(
            source.id.toByteArray(Charsets.UTF_8)
        ).toString().lowercase()
        val snapshot = taskStore.snapshot()
        if (snapshot.any { it.id == correctionId }) return true
        val findings = review.findings.joinToString("\n") { "- $it" }
        val prompt = """
            CORRECTION LIMITÉE — une seule passe corrective est autorisée pour ce livrable.
            Reprends le travail initial en tenant compte des constats QA-01 ci-dessous.
            Ne prétends pas avoir modifié des fichiers, exécuté des tests ou effectué des actions
            qui ne sont pas réellement disponibles dans ton environnement.
            Fournis un livrable corrigé et indique clairement ce qui reste non vérifié.
            Mission initiale : ${source.title}
            Demande initiale : ${source.prompt.take(5_000)}
            Livrable soumis : ${source.output.orEmpty().take(5_000)}
            Constats QA-01 :
            $findings
        """.trimIndent()
        val correction = OrionPersistedAgentTask(
            id = correctionId,
            teamId = source.teamId,
            agentId = source.agentId,
            title = "Correction QA — ${source.title}".take(160),
            prompt = prompt,
            createdAtEpochMillis = System.currentTimeMillis(),
            parentTaskId = source.id
        )
        return taskStore.enqueueBatch(listOf(correction))
    }

    companion object {
        fun create(
            context: Context,
            gateway: OrionModelGateway,
            enabledAgentIds: Set<String>,
            authorizationPolicy: (OrionPersistedAgentTask) -> Boolean,
            memoryContextProvider: (String) -> List<OrionKnowledgeItem> = { emptyList() }
        ): AndroidOrionAgentRuntime {
            require(enabledAgentIds.size <= 60)
            require(enabledAgentIds.all { OrionAgentOrganization.isDeclared(it) })
            val key = getOrCreateTaskKey()
            val directory = File(context.applicationContext.noBackupFilesDir, "orion/agent-tasks")
            val store = EncryptedFileOrionAgentTaskStore(directory.toPath(), key)
            val registry = OrionAgentProviderRegistry()
            enabledAgentIds.forEach { agentId ->
                val role = requireNotNull(OrionAgentOrganization.agent(agentId))
                check(registry.register(
                    agentId = agentId,
                    teamId = role.teamId,
                    providerId = "android-model-gateway",
                    modelId = "configured-adaptive-router",
                    provider = AndroidOrionModelGatewayAgentProvider(agentId, gateway, memories = memoryContextProvider)
                )) { "agent_provider_registration_failed" }
            }
            val executor = registry.executor()
            val authorization = registry.authorization(authorizationPolicy)
            val dispatcher = com.orion.assistant.core.OrionAgentHierarchyDispatcher(
                store = store,
                executor = executor,
                authorization = authorization
            )
            val orchestrator = OrionAgentOrchestrator(
                store = store,
                executor = executor,
                authorization = authorization,
                delegationDispatcher = dispatcher
            )
            return AndroidOrionAgentRuntime(store, registry, orchestrator)
        }

        private fun getOrCreateTaskKey(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            return generator.generateKey()
        }

        private const val KEY_ALIAS = "orion.agent.tasks.aes256.v1"
    }
}
