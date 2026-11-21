package com.orion.assistant.core

import android.content.Context
import java.text.Normalizer
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Point d'entree unique du cerveau ORION.
 * L'interface et VoiceService passent par cette instance afin de partager
 * le même modèle natif, la même mémoire et le même circuit de réponse.
 */
class OrionCore private constructor(context: Context) {
    companion object {
        @Volatile private var instance: OrionCore? = null

        fun get(context: Context): OrionCore = instance ?: synchronized(this) {
            instance ?: OrionCore(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    val memory = NativeOrionEngine(appContext)
    val models = GgufModelStore(appContext)
    val documents = DocumentStore(appContext)
    /** Dossier utilisateur indépendant de l’installation APK; configuré via le sélecteur Android. */
    val dataVault = OrionDataVault(appContext)
    private val llama = LlamaCppBridge.shared
    private val responseLock = ReentrantLock()
    private val personaPrompt: String by lazy {
        runCatching { appContext.assets.open("ORION_PERSONA_FR.txt").bufferedReader(Charsets.UTF_8).use { it.readText() } }
            .getOrElse { "Tu es ORION, assistant personnel francophone. Réponds avec calme, précision et honnêteté." }
    }

    fun isNativeRuntimeAvailable(): Boolean = LlamaCppBridge.available
    fun isModelLoaded(): Boolean = llama.isLoaded()

    fun loadActiveModel(contextSize: Int = 640): Boolean {
        if (!LlamaCppBridge.available) return false
        return llama.ensureLoaded(models, contextSize.coerceIn(512, 768))
    }

    fun unloadModel() = llama.unload()
    fun copyActiveModelToVault(): String {
        val active = models.activeFile() ?: throw IllegalStateException("Aucun modèle GGUF actif à copier.")
        return dataVault.copyModelToVault(active)
    }


    /** Copie les données de l'ancienne mémoire vers ORION_DATA sans supprimer la base d'origine. */
    fun migrateLegacyDataToVault(): String {
        val memories = memory.portableMemories(5000)
        val conversations = memory.portableConversations(5000)
        val legacyDocuments = documents.exportAllTextDocuments(18L * 1024 * 1024)
        val reminders = ReminderScheduler(appContext).pending()
        val files = dataVault.saveLegacySnapshot(memories, conversations, legacyDocuments, reminders)
        return "Copie terminée sans suppression : ${memories.size} souvenir(s), ${conversations.size} message(s), ${legacyDocuments.size} document(s) et ${reminders.size} rappel(s). Fichiers : ${files.joinToString()}."
    }

    /** Restaure les rappels archivés uniquement après action explicite de l'utilisateur. */
    fun restorePortableReminders(): String {
        val entries = dataVault.readPortableReminders()
        val result = ReminderScheduler(appContext).importPortable(entries)
        return "Rappels restaurés : ${result.first}; ignorés ou déjà expirés : ${result.second}."
    }

    /** Traite une demande écrite ou vocale avec le même chemin d'exécution. */
    fun respond(message: String): String = responseLock.withLock {
        val clean = message.trim().take(1600)
        if (clean.isBlank()) return@withLock "Je n'ai pas reçu de demande."

        memory.saveConversationEntry("MOI: $clean")
        val isClockQuery = isTimeOrDateQuestion(clean)
        val isGreeting = isSimpleGreeting(clean)
        // Les salutations sont traitées localement : elles ne doivent jamais attendre le chargement GGUF.
        val documentMatches = if (isClockQuery || isGreeting) emptyList() else runCatching { documents.search(clean) }.getOrDefault(emptyList())
        val vaultMatches = if (isClockQuery || isGreeting) emptyList() else runCatching { dataVault.searchKnowledge(clean, 5) }.getOrDefault(emptyList())
        val dictionaryMatches = if (isClockQuery || isGreeting) emptyList() else runCatching { dataVault.searchDictionary(clean, 5) }.getOrDefault(emptyList())
        val migratedContext = if (isClockQuery || isGreeting) emptyList() else runCatching {
            dataVault.searchLegacyContext(clean, 5, includeDocuments = isDocumentQuestion(clean))
        }.getOrDefault(emptyList())
        val response = if (isClockQuery) {
            localTimeOrDateResponse(clean)
        } else if (isGreeting) {
            "Bonjour ! ORION est opérationnel. Je suis prêt à t'aider. Que souhaites-tu faire ?"
        } else if (isMemoryCommand(clean)) {
            // Les commandes de mémoire restent déterministes même lorsqu'un GGUF est chargé.
            memory.respond(clean)
        } else try {
            val generated = if (loadActiveModel()) {
                val memories = memory.memorySummary().take(550)
                val recent = memory.conversationHistory(12).takeLast(10)
                    .joinToString("\n").take(1500)
                val documentContext = documentMatches.joinToString("\n\n") {
                    "DOCUMENT ${it.first.name}:\n${it.second}"
                }.take(1700)
                val prompt = buildString {
                    append(personaPrompt).append("\n\n")
                    append("RÈGLES DE FIABILITÉ : n'affirme jamais avoir exécuté une action si elle ne l'a pas été. ")
                    append("Utilise les souvenirs et documents uniquement s'ils sont pertinents; n'invente aucune source.\n")
                    append("SOUVENIRS LOCAUX:\n").append(memories).append("\n")
                    append("DOCUMENTS LOCAUX:\n").append(documentContext).append("\n")
                    append("CONNAISSANCES ORION_DATA:\n")
                    append(vaultMatches.joinToString("\n\n") { "SOUVENIR ${it.title} [${it.category}]:\n${it.content}" }.take(1800))
                    append("\nENTRÉES DU DICTIONNAIRE:\n")
                    append(dictionaryMatches.joinToString("\n\n") { "${it.word} [${it.language}] : ${it.definition}" }.take(1200))
                    append("\nARCHIVES MIGRÉES PERTINENTES:\n")
                    append(migratedContext.joinToString("\n\n").take(1800))
                    append("\nCONVERSATION RÉCENTE:\n").append(recent).append("\nORION:")
                }.take(4200)
                runCatching { llama.generate(prompt, 128) }.getOrNull()
            } else null

            if (!generated.isNullOrBlank() && !generated.startsWith("[ORION]")) {
                generated.trim()
            } else if (documentMatches.isNotEmpty() && isDocumentQuestion(clean)) {
                "Voici les passages trouvés dans tes documents locaux :\n" +
                    documentMatches.joinToString("\n\n") { "${it.first.name} :\n${it.second}" }
            } else if (vaultMatches.isNotEmpty()) {
                "J'ai retrouvé ces connaissances dans ORION_DATA :\n" +
                    vaultMatches.joinToString("\n\n") { "${it.title} :\n${it.content.take(900)}" }
            } else if (dictionaryMatches.isNotEmpty()) {
                dictionaryMatches.joinToString("\n\n") { "${it.word} : ${it.definition}" }
            } else if (migratedContext.isNotEmpty()) {
                "J'ai retrouvé ces éléments dans les archives ORION_DATA :\n" + migratedContext.joinToString("\n\n")
            } else {
                memory.respond(clean)
            }
        } catch (_: Exception) {
            "Une erreur du moteur local est survenue. Vérifie le modèle GGUF et réessaie."
        }
        memory.saveConversationEntry("ORION: $response")
        response
    }

    private fun isSimpleGreeting(text: String): Boolean {
        val normalized = Normalizer.normalize(text.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        return normalized in setOf(
            "bonjour", "bonjour orion", "salut", "salut orion",
            "bonsoir", "bonsoir orion", "coucou", "coucou orion"
        )
    }

    private fun isTimeOrDateQuestion(text: String): Boolean {
        val value = Normalizer.normalize(text.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val asksTime = listOf("quelle heure", "donne l'heure", "il est quelle heure", "heure actuelle")
            .any { value.contains(it) }
        val asksDate = listOf("quelle date", "on est quel jour", "quel jour sommes-nous", "date aujourd'hui", "nous sommes le")
            .any { value.contains(it) }
        return asksTime || asksDate
    }

    private fun localTimeOrDateResponse(text: String): String {
        val value = Normalizer.normalize(text.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val now = Date()
        val time = SimpleDateFormat("HH:mm", Locale.FRANCE).format(now)
        val date = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(now)
        return when {
            listOf("quelle heure", "donne l'heure", "il est quelle heure", "heure actuelle").any { value.contains(it) } ->
                "Il est actuellement $time."
            else -> "Nous sommes le $date."
        }
    }

    private fun isMemoryCommand(text: String): Boolean {
        val normalized = Normalizer.normalize(text.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return listOf(
            "souviens-toi que", "souviens toi que", "retiens que", "memorise que", "n'oublie pas que",
            "oublie ", "supprime de ma memoire", "efface de ma memoire", "efface toute ma memoire",
            "supprime tous mes souvenirs", "qu'est-ce que tu sais de", "que sais-tu de", "ma memoire",
            "combien de souvenirs"
        ).any { normalized.contains(it) }
    }

    private fun isDocumentQuestion(text: String): Boolean {
        val value = text.lowercase()
        return listOf("document", "fichier", "pdf", "docx", "dans mes", "dans le texte", "dans ce document")
            .any { value.contains(it) }
    }
}
