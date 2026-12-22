package org.orion.assistant.core

import android.content.Context
import android.os.Build
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Moteur local déterministe de base. Il ne prétend pas être un grand modèle de langage. */
class NativeOrionEngine(context: Context) {
    private val memory = LocalMemoryStore(context.applicationContext)

    fun memorySummary(): String {
        val items = memory.latest(30)
        return if (items.isEmpty()) "La mémoire ORION est vide." else items.mapIndexed { i, item -> "${i + 1}. $item" }.joinToString("\n")
    }

    fun clearMemoryAfterConfirmation(): Int = memory.clearAll()

    fun respond(input: String): String {
        val raw = input.trim().take(4000)
        if (raw.isBlank()) return "Je n'ai pas reçu de demande."
        val text = normalize(raw)

        val rememberPattern = Regex("^(souviens[- ]toi que|retiens que|memorise que|n'oublie pas que)\\s*", RegexOption.IGNORE_CASE)
        if (rememberPattern.containsMatchIn(raw)) {
            val content = raw.replace(rememberPattern, "").trim()
            val id = memory.remember(content)
            return if (id > 0) "C'est enregistré dans ma mémoire locale." else "Je n'ai pas pu enregistrer cette information."
        }

        if (text == "efface toute ma memoire" || text == "supprime tous mes souvenirs") {
            return "Pour protéger tes données, confirme cette suppression dans le bouton Mémoire de l'application."
        }
        if (text.startsWith("oublie") || text.startsWith("supprime de ma memoire") || text.startsWith("efface de ma memoire")) {
            val query = raw.substringAfter(" ", "").trim()
            if (query.isBlank()) return "Précise quel souvenir tu souhaites oublier."
            val deleted = memory.forget(query)
            return if (deleted > 0) "$deleted souvenir(s) correspondant(s) supprimé(s)." else "Aucun souvenir correspondant n'a été trouvé."
        }

        if (text.contains("qu est ce que tu sais de") || text.contains("que sais tu de") || text.contains("retrouve dans ma memoire")) {
            val query = raw.substringAfterLast("de", "").trim()
            val found = memory.search(query)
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
            return "Je suis ORION, ton assistant local Android. Mon moteur natif et ma mémoire locale fonctionnent dans cette application, sans Python, Termux ni serveur local externe. Mon intelligence conversationnelle avancée reste en développement."
        if (text.contains("etat du systeme") || text.contains("informations du telephone") || text.contains("diagnostic"))
            return "Appareil : ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nArchitecture : ${Build.SUPPORTED_ABIS.firstOrNull() ?: "inconnue"}\nMoteur : ORION Kotlin natif."
        if (text in listOf("bonjour", "salut", "bonsoir", "salut orion", "bonjour orion"))
            return "Bonjour. ORION est opérationnel en mode local de base. Que souhaites-tu faire ?"
        if (text.contains("aide") || text.contains("que peux tu faire"))
            return "Je peux répondre aux salutations, donner l'heure et la date, diagnostiquer le téléphone, enregistrer et retrouver des souvenirs, et supprimer des souvenirs ciblés. Le modèle IA avancé, la vision et le contrôle réel des appareils restent à intégrer."

        return "J'ai bien reçu : « $raw ». Le moteur natif est actif, mais je ne dispose pas encore d'un modèle IA conversationnel avancé. Cette fonction sera ajoutée séparément, sans dépendance à Python ou Termux."
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ").trim()
}
