package com.orion.assistant.core

import android.content.Context
import android.os.Build
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Moteur local déterministe de base. Il ne prétend pas être un grand modèle de langage. */
class NativeOrionEngine(context: Context) {
    private val memory = LocalMemoryStore(context.applicationContext)
    private val memoryPolicy = PersonalMemoryPolicy(context.applicationContext)

    fun isPersonalMemoryEnabled(): Boolean = memoryPolicy.isPersonalMemoryEnabled()
    fun setPersonalMemoryEnabled(enabled: Boolean) = memoryPolicy.setPersonalMemoryEnabled(enabled)

    fun conversationHistory(limit: Int = 200): List<String> = memory.conversationHistory(limit)
    fun saveConversationEntry(entry: String) { memory.saveConversationEntry(entry) }
    fun saveConversationEntries(entries: List<String>): Boolean = memory.saveConversationEntries(entries)
    fun clearConversationHistory(): Int = memory.clearConversationHistory()

    fun memorySummary(): String {
        val items = memory.latest(30)
        return if (items.isEmpty()) "La mémoire ORION est vide." else items.mapIndexed { i, item -> "${i + 1}. $item" }.joinToString("\n")
    }

    fun clearMemoryAfterConfirmation(): Int = memory.clearAll()
    /** Called only after OrionCore has consumed an exact, time-bounded confirmation. */
    fun forgetAfterExplicitConfirmation(query: String): Int = memory.forget(query)

    fun respond(input: String): String {
        val raw = input.trim().take(4000)
        if (raw.isBlank()) return "Je n'ai pas reçu de demande."
        val text = normalize(raw)

        val rememberPattern = Regex("^(souviens[- ]toi que|retiens que|memorise que|n'oublie pas que)\\s*", RegexOption.IGNORE_CASE)
        if (rememberPattern.containsMatchIn(raw)) {
            val content = raw.replace(rememberPattern, "").trim()
            return when (val validation = memoryPolicy.validateExplicitFact(content)) {
                is PersonalMemoryPolicy.Validation.Accepted -> {
                    val id = memory.remember(validation.value, "personal_profile")
                    if (id > 0) "C'est enregistré dans ma mémoire personnelle locale chiffrée. Tu peux le consulter ou le supprimer dans Mémoire."
                    else "Je n'ai pas pu enregistrer cette information."
                }
                is PersonalMemoryPolicy.Validation.Rejected -> validation.reason
            }
        }

        if (text == "efface toute ma memoire" || text == "supprime tous mes souvenirs") {
            return "Pour protéger tes données, confirme cette suppression dans le bouton Mémoire de l'application."
        }
        if ((text.startsWith("oublie ") && !text.startsWith("oublie de ")) ||
            text.startsWith("supprime de ma memoire") || text.startsWith("efface de ma memoire")) {
            return "La suppression directe depuis le moteur conversationnel est désactivée. Ouvre l'écran Mémoire pour examiner l'élément et confirmer sa suppression. Aucune donnée n'a été supprimée."
        }

        if (text.contains("qu est ce que tu sais de moi") || text.contains("que sais tu de moi") ||
            text.contains("que te rappelles tu de moi") || text.contains("qu est ce que tu te rappelles de moi") ||
            text.contains("what do you know about me") || text.contains("what do you remember about me") ||
            text.contains("show my memories") || text.contains("montre mes souvenirs") ||
            text.contains("retrouve dans ma memoire")) {
            val query = when {
                text.contains("de moi") || text.contains("about me") ||
                    text.contains("montre mes souvenirs") || text.contains("show my memories") -> ""
                text.contains("retrouve dans ma memoire") -> raw.substringAfter("mémoire", "").trim()
                else -> raw.substringAfterLast("de", "").trim()
            }
            val found = if (query.isBlank() || query == "moi") memory.latest() else memory.search(query)
            return if (found.isEmpty()) "Je n'ai pas trouvé d'information correspondante dans ma mémoire locale."
            else "Voici ce que j'ai retrouvé :\n" + found.joinToString("\n• ", prefix = "• ")
        }
        if (text.contains("qu est ce que tu te rappelles") || text.contains("rappelle toi de mes souvenirs") || text == "ma memoire") {
            val found = memory.latest()
            return if (found.isEmpty()) "Ma mémoire locale est encore vide. Tu peux me demander : « Souviens-toi que… »."
            else "Mes derniers souvenirs :\n" + found.joinToString("\n• ", prefix = "• ")
        }

        if (text.contains("combien de souvenirs") || text == "etat de la memoire")
            return "Ma mémoire locale contient ${memory.count()} souvenir(s)."
        if (text.contains("quelle heure") || text == "heure")
            return "Il est " + SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date()) + "."
        if (text.contains("quelle date") || text.contains("quel jour sommes nous") || text == "date")
            return "Nous sommes le " + SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(Date()) + "."
        if (text.contains("qui es tu") || text.contains("presente toi") || text == "orion")
            return "Je suis ORION, ton assistant local Android. Ma mémoire locale et mes commandes de base fonctionnent dans cette application, sans Python, Termux ni serveur local externe. Le moteur génératif GGUF doit être compilé et un modèle doit être chargé pour activer la conversation avancée."
        if (text.contains("etat du systeme") || text.contains("informations du telephone") || text.contains("diagnostic"))
            return "Appareil : ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nArchitecture : ${Build.SUPPORTED_ABIS.firstOrNull() ?: "inconnue"}\nMoteur : ORION Kotlin natif."
        if (text in listOf("bonjour", "salut", "bonsoir", "salut orion", "bonjour orion"))
            return "Bonjour. ORION est opérationnel en mode local de base. Que souhaites-tu faire ?"
        if (text.contains("aide") || text.contains("que peux tu faire"))
            return "Je peux répondre aux salutations, donner l'heure et la date, diagnostiquer le téléphone, enregistrer et retrouver des souvenirs, et supprimer des souvenirs ciblés. Le modèle IA avancé, la vision et le contrôle réel des appareils restent à intégrer."

        return "J'ai bien reçu : « $raw ». Le moteur local de base est actif, mais aucun modèle IA conversationnel avancé n'est chargé. Cette fonction sera ajoutée séparément, sans dépendance à Python ou Termux."
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ").trim()
}
