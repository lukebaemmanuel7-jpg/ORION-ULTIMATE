package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import com.orion.assistant.ReminderScheduler

/** Android adapters for the shared typed skill contract. Unsupported capabilities fail closed. */
class AndroidOrionSkillRuntime(
    private val context: Context,
    private val core: OrionCore
) {
    private val settings = OrionSkillSettingsStore(context)
    @Volatile private var registry = settings.buildRegistry()
    private val argumentCollector = OrionSkillArgumentCollector()
    private val speechOutput = AndroidOrionTtsOutput(context)
    @Volatile private var selectedDocument: OrionDocumentExtraction? = null

    fun setSelectedDocument(extraction: OrionDocumentExtraction?) {
        selectedDocument = extraction?.takeIf { it.status == DocumentExtractionStatus.EXTRACTED }
    }
    @Volatile private var coordinator = createCoordinator()
    @Volatile private var pendingConfirmationSkill: String? = null

    private fun createCoordinator() = OrionSkillExecutionCoordinator(
        registry = registry,
        permission = OrionSkillPermission(::isGranted),
        executor = OrionSkillExecutor(::execute)
    )

    @Synchronized fun skillDefinitions(): List<OrionSkillDefinition> = registry.all()
    @Synchronized fun isSkillGranted(skillId: String): Boolean = settings.isGranted(skillId)
    @Synchronized fun skillHistory(limit: Int = 100): List<OrionSkillAuditEntry> = settings.history(limit)
    @Synchronized fun exportSkillHistory(limit: Int = 500): String = settings.exportHistoryJsonl(limit)
    @Synchronized fun setSkillEnabled(skillId: String, enabled: Boolean) {
        settings.setEnabled(skillId, enabled); refreshRegistry()
    }
    @Synchronized fun setSkillTriggers(skillId: String, triggers: List<String>) {
        settings.setTriggers(skillId, triggers); refreshRegistry()
    }
    @Synchronized fun grantSkill(skillId: String) = settings.grant(skillId)
    @Synchronized fun revokeSkill(skillId: String) { settings.revoke(skillId); cancel() }
    @Synchronized fun exportSkillConfiguration(passphrase: CharArray): String = settings.exportSigned(passphrase)
    @Synchronized fun importSkillConfiguration(bundle: String, passphrase: CharArray) {
        settings.importSigned(bundle, passphrase); refreshRegistry()
    }
    @Synchronized private fun refreshRegistry() {
        coordinator.cancelPending(); argumentCollector.cancel(); pendingConfirmationSkill = null
        registry = settings.buildRegistry()
        coordinator = createCoordinator()
    }

    fun hasPendingConfirmation(): Boolean = coordinator.hasPendingConfirmation()
    fun hasPendingArgumentCollection(): Boolean = argumentCollector.hasPending()

    fun dispatchExactPhrase(phrase: String): String? {
        return when (val match = registry.match(phrase)) {
            OrionSkillMatch.None -> null
            is OrionSkillMatch.Ambiguous -> "Plusieurs compétences correspondent à cette demande. Précise ce que tu souhaites faire; aucune action n'a été exécutée."
            is OrionSkillMatch.Unique -> beginSkill(match.skill.id)
        }
    }

    fun request(skillId: String, arguments: Map<String, String> = emptyMap()): String =
        renderArguments(argumentCollector.begin(skillId, arguments))

    fun continueArguments(answer: String): String = renderArguments(argumentCollector.accept(answer))

    @Synchronized fun confirm(phrase: String): String {
        val skillId = pendingConfirmationSkill
        val result = coordinator.resolveConfirmation(phrase)
        if (!coordinator.hasPendingConfirmation()) {
            pendingConfirmationSkill = null
            if (skillId != null && result is OrionSkillRequestResult.Rejected) {
                registry.all().firstOrNull { it.id == skillId }?.let {
                    runCatching { settings.record(it, result.reason.lowercase(), 0L, emptySet()) }
                }
            }
        }
        return render(result)
    }

    @Synchronized fun cancel() {
        val skillId = pendingConfirmationSkill
        argumentCollector.cancel()
        coordinator.cancelPending()
        pendingConfirmationSkill = null
        if (skillId != null) registry.all().firstOrNull { it.id == skillId }?.let {
            runCatching { settings.record(it, "cancelled", 0L, emptySet()) }
        }
    }

    private fun beginSkill(skillId: String): String =
        renderArguments(argumentCollector.begin(skillId))

    private fun renderArguments(progress: OrionSkillArgumentProgress): String = when (progress) {
        is OrionSkillArgumentProgress.NeedInput -> progress.question
        is OrionSkillArgumentProgress.Ready -> dispatch(progress.skillId, progress.arguments)
        OrionSkillArgumentProgress.Cancelled -> "Demande de compétence annulée. Aucune action n'a été exécutée."
        OrionSkillArgumentProgress.Expired -> "La collecte des paramètres a expiré. Relance la demande."
        is OrionSkillArgumentProgress.Rejected -> "Demande de compétence refusée : ${progress.reason}."
    }

    private fun dispatch(skillId: String, arguments: Map<String, String>): String {
        val result = coordinator.request(OrionSkillInvocation(skillId, arguments))
        pendingConfirmationSkill = if (result is OrionSkillRequestResult.NeedsConfirmation) skillId else null
        if (result is OrionSkillRequestResult.NeedsConfirmation || result is OrionSkillRequestResult.Rejected) {
            registry.all().firstOrNull { it.id == skillId }?.let { skill ->
                runCatching { settings.record(skill,
                    if (result is OrionSkillRequestResult.NeedsConfirmation) "confirmation_required" else "rejected",
                    0L, arguments.keys) }
            }
        }
        return render(result)
    }

    private fun dispatch(skillId: String, arguments: Map<String, String>): String {
        val result = coordinator.request(OrionSkillInvocation(skillId, arguments))
        pendingConfirmationSkill = if (result is OrionSkillRequestResult.NeedsConfirmation) skillId else null
        if (result is OrionSkillRequestResult.NeedsConfirmation || result is OrionSkillRequestResult.Rejected) {
            registry.all().firstOrNull { it.id == skillId }?.let { skill ->
                runCatching { settings.record(skill,
                    if (result is OrionSkillRequestResult.NeedsConfirmation) "confirmation_required" else "rejected",
                    0L, arguments.keys) }
            }
        }
        return render(result)
    }

    private fun isGranted(capability: OrionSkillCapability): Boolean = runCatching {
        val skill = registry.all().firstOrNull { it.capability == capability }
        if (skill == null || !settings.isGranted(skill.id)) false else when (capability) {
            OrionSkillCapability.MEMORY_SEARCH -> true
            OrionSkillCapability.WEB_SEARCH ->
                context.checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
            OrionSkillCapability.DOCUMENT_READ_SELECTED -> selectedDocument?.status == DocumentExtractionStatus.EXTRACTED
            OrionSkillCapability.REMINDER_CREATE, OrionSkillCapability.REMINDER_CANCEL ->
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            OrionSkillCapability.MEMORY_SAVE_EXPLICIT -> core.memory.isPersonalMemoryEnabled()
            OrionSkillCapability.MODEL_STATUS, OrionSkillCapability.DEVICE_STATUS -> true
            OrionSkillCapability.SPEAK_TEXT -> speechOutput.isReady
            OrionSkillCapability.OPEN_APP -> true
        }
    }.getOrDefault(false)

    private fun execute(skill: OrionSkillDefinition, invocation: OrionSkillInvocation): OrionSkillExecution {
        val started = android.os.SystemClock.elapsedRealtime()
        return try {
            executeInternal(skill, invocation).also { result ->
                val status = if (result is OrionSkillExecution.Success) "completed" else "failed"
                runCatching { settings.record(skill, status, android.os.SystemClock.elapsedRealtime() - started, invocation.arguments.keys) }
            }
        } catch (error: Exception) {
            runCatching { settings.record(skill, "failed", android.os.SystemClock.elapsedRealtime() - started, invocation.arguments.keys) }
            throw error
        }
    }

    private fun executeInternal(skill: OrionSkillDefinition, invocation: OrionSkillInvocation): OrionSkillExecution {
        val args = invocation.arguments
        return when (skill.capability) {
            OrionSkillCapability.MEMORY_SEARCH -> {
                val query = args["query"]?.trim()?.takeIf { it.length in 2..240 }
                    ?: return OrionSkillExecution.Failure("QUERY_REQUIRED", "Précise les mots à rechercher dans la mémoire.")
                val domains = linkedSetOf(
                    MemoryDomain.KNOWLEDGE, MemoryDomain.CONVERSATION,
                    MemoryDomain.DOCUMENT, MemoryDomain.TASK
                )
                if (core.memory.isPersonalMemoryEnabled()) domains += MemoryDomain.PERSONAL
                val records = core.searchUniversalMemory(
                    MemorySearchRequest(query = query, domains = domains, limit = 6)
                )
                OrionSkillExecution.Success(
                    if (records.isEmpty()) "Aucun souvenir correspondant dans les domaines autorisés."
                    else records.joinToString("\n\n") { "• ${it.subject}: ${it.content.take(500)}" }.take(3000)
                )
            }
            OrionSkillCapability.WEB_SEARCH -> {
                val query = args["query"]?.trim()?.takeIf { it.length in 2..240 }
                    ?: return OrionSkillExecution.Failure("QUERY_REQUIRED", "Précise le sujet à rechercher sur le Web.")
                val results = core.searchWeb(query, 5)
                OrionSkillExecution.Success(
                    if (results.isEmpty()) "Aucun résultat Web exploitable."
                    else results.joinToString("\n\n") { "• ${it.title}\n${it.snippet}\nSource : ${it.url}" }.take(3500)
                )
            }
            OrionSkillCapability.REMINDER_CREATE -> {
                val title = args["title"]?.trim()?.takeIf { it.length in 1..180 }
                    ?: return OrionSkillExecution.Failure("TITLE_REQUIRED", "Il faut un titre de rappel.")
                val delay = args["delay_minutes"]?.toLongOrNull()?.takeIf { it in 1L..525_600L }
                    ?: return OrionSkillExecution.Failure("DELAY_REQUIRED", "Indique un délai entre 1 et 525600 minutes.")
                val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt().coerceAtLeast(1)
                ReminderScheduler(context).schedule(id, title, delay)
                OrionSkillExecution.Success("Rappel « $title » programmé.")
            }
            OrionSkillCapability.REMINDER_CANCEL -> {
                val id = args["reminder_id"]?.toIntOrNull()?.takeIf { it > 0 }
                    ?: return OrionSkillExecution.Failure("REMINDER_ID_REQUIRED", "Indique l'identifiant du rappel à annuler.")
                val existed = ReminderScheduler(context).pending().any { it.first == id }
                ReminderScheduler(context).cancel(id)
                if (existed) OrionSkillExecution.Success("Rappel $id annulé.")
                else OrionSkillExecution.Failure("REMINDER_NOT_FOUND", "Aucun rappel actif ne porte l'identifiant $id.")
            }
            OrionSkillCapability.MEMORY_SAVE_EXPLICIT -> {
                val subject = args["subject"]?.trim()?.takeIf { it.isNotBlank() && it.length <= 300 }
                    ?: return OrionSkillExecution.Failure("SUBJECT_REQUIRED", "Précise le sujet à mémoriser.")
                val content = args["content"]?.trim()?.takeIf { it.isNotBlank() && it.length <= 10_000 }
                    ?: return OrionSkillExecution.Failure("CONTENT_REQUIRED", "Précise le contenu à mémoriser.")
                val outcome = core.rememberUniversal(
                    MemoryWriteRequest(
                        domain = MemoryDomain.PERSONAL,
                        category = "explicit_skill",
                        subject = subject,
                        content = content,
                        source = "orion://explicit-skill-request",
                        tags = setOf("user", "explicit", "skill"),
                        importance = 80,
                        explicitlyRequested = true,
                        nowEpochMillis = System.currentTimeMillis().coerceAtLeast(0L)
                    )
                )
                if (outcome is MemoryWriteResult.Stored) {
                    OrionSkillExecution.Success("Information enregistrée dans la mémoire personnelle.")
                } else {
                    OrionSkillExecution.Failure("MEMORY_WRITE_REJECTED", "L'information n'a pas été enregistrée : $outcome")
                }
            }
            OrionSkillCapability.MODEL_STATUS ->
                OrionSkillExecution.Success(if (core.isModelLoaded()) "Le moteur GGUF est chargé." else "Aucun modèle GGUF n'est actuellement chargé.")
            OrionSkillCapability.DEVICE_STATUS -> {
                val profile = AndroidCapabilityProfiler.collect(context, forceRefresh = true)
                OrionSkillExecution.Success(
                    "Appareil : ${profile.deviceName}; ${profile.osVersion}; CPU : ${profile.cpuArchitecture}; RAM libre : ${profile.availableRamBytes / (1024 * 1024)} Mio; stockage libre : ${profile.freeStorageBytes / (1024 * 1024)} Mio; batterie : ${profile.batteryPercent?.let { "$it %" } ?: "indisponible"}; réseau : ${profile.networkTransport}; température : ${profile.thermalStatus}."
                )
            }
            OrionSkillCapability.OPEN_APP -> {
                val packageName = args["package_name"]?.trim()?.takeIf {
                    it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) && it.length <= 180
                } ?: return OrionSkillExecution.Failure("PACKAGE_REQUIRED", "Indique le nom de paquet exact de l'application.")
                val launch = context.packageManager.getLaunchIntentForPackage(packageName)
                    ?: return OrionSkillExecution.Failure("APP_NOT_FOUND", "Aucune application ouvrable ne correspond à ce paquet.")
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                OrionSkillExecution.Success("Application ouverte.")
            }
            OrionSkillCapability.DOCUMENT_READ_SELECTED -> {
                val document = selectedDocument?.takeIf { it.status == DocumentExtractionStatus.EXTRACTED }
                    ?: return OrionSkillExecution.Failure("SELECTION_REQUIRED", "Sélectionne et analyse d'abord un document dans l'écran Documents.")
                val excerpt = document.chunks.take(4).joinToString("\\n\\n") { it.text }.take(2800)
                if (excerpt.isBlank()) OrionSkillExecution.Failure("DOCUMENT_EMPTY", "Aucun texte exploitable dans le document sélectionné.")
                else OrionSkillExecution.Success("Document : ${document.fileName}\\n${excerpt}")
            }
            OrionSkillCapability.SPEAK_TEXT -> {
                val text = args["text"]?.trim()?.takeIf { it.isNotBlank() && it.length <= 2500 }
                    ?: return OrionSkillExecution.Failure("TEXT_REQUIRED", "Indique un texte de 1 à 2500 caractères à lire.")
                if (speechOutput.speak(text)) OrionSkillExecution.Success("Lecture vocale lancée.")
                else OrionSkillExecution.Failure("TTS_UNAVAILABLE", "La synthèse vocale française n'est pas prête sur cet appareil.")
            }
        }
    }

    private fun render(result: OrionSkillRequestResult): String = when (result) {
        is OrionSkillRequestResult.NeedsConfirmation -> "${result.description} Réponds « je confirme » pour continuer ou « non » pour annuler."
        is OrionSkillRequestResult.Completed -> when (val value = result.result) {
            is OrionSkillExecution.Success -> value.message
            is OrionSkillExecution.Failure -> value.message
        }
        is OrionSkillRequestResult.Rejected -> when (result.reason) {
            "PERMISSION_REQUIRED" -> "Cette compétence nécessite une autorisation qui n'est pas accordée."
            "PERMISSION_REVOKED" -> "L'autorisation a été retirée avant l'exécution. Aucune action n'a été effectuée."
            "CONFIRMATION_IGNORED" -> "Je n'ai pas reconnu de confirmation explicite. Réponds « je confirme » ou « non »."
            "CONFIRMATION_CANCELLED" -> "Action annulée. Rien n'a été exécuté."
            "CONFIRMATION_EXPIRED" -> "La confirmation a expiré. Relance la demande si nécessaire."
            else -> "Compétence refusée : ${result.reason}."
        }
    }
}
