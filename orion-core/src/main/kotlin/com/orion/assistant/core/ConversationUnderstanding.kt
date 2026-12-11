package com.orion.assistant.core

import java.text.Normalizer
import java.util.Locale

enum class ConversationIntent {
    GREETING, IDENTITY, HELP, TIME, DATE, MEMORY_RECALL, MEMORY_WRITE,
    MEMORY_DELETE, DOCUMENT_QUERY, WEB_RESEARCH, TRANSLATION, SUMMARIZATION,
    CODING, REASONING, EXPLANATION, COMPARISON, PLANNING, STATUS,
    FOLLOW_UP, ACTION_REQUEST, GENERAL, UNKNOWN
}

enum class ConversationLanguage { FRENCH, ENGLISH, MIXED, UNKNOWN }
enum class ConversationRisk { NONE, LOW, SENSITIVE, EXTERNAL_SIDE_EFFECT, DESTRUCTIVE }

data class ConversationEntities(
    val quotedText: String? = null,
    val target: String? = null,
    val languageTarget: String? = null,
    val subject: String? = null,
    val quantity: Int? = null,
    val timeExpression: String? = null
)

data class ConversationAnalysis(
    val rawText: String,
    val normalizedText: String,
    val intent: ConversationIntent,
    val modelTask: ModelTask,
    val language: ConversationLanguage,
    val confidence: Double,
    val entities: ConversationEntities,
    val risk: ConversationRisk,
    val requiresClarification: Boolean,
    val clarificationQuestion: String?,
    val isFollowUp: Boolean,
    val resolvedText: String,
    val reasons: List<String>
) {
    init {
        require(confidence in 0.0..1.0)
        require(rawText.length <= 4_000 && resolvedText.length <= 6_000)
        require(reasons.size <= 12)
    }
}

/**
 * Deterministic, offline-first conversational understanding. This is a routing
 * and clarification layer, not a claim of semantic understanding or an LLM.
 */
object ConversationUnderstanding {
    private val greetings = setOf("bonjour", "salut", "bonsoir", "coucou", "hello", "hi", "good morning", "good evening")
    private val memoryRecall = listOf(
        "que sais tu de moi", "qu est ce que tu sais de moi", "what do you know about me",
        "que te rappelles tu de moi", "qu est ce que tu te rappelles de moi",
        "retrouve dans ma memoire", "montre mes souvenirs", "what do you remember about me",
        "show my memories", "recall my personal memory"
    )
    private val memoryWrite = listOf("souviens toi que", "retiens que", "memorise que", "n oublie pas que")
    private val memoryDelete = listOf(
        "supprime de ma memoire", "efface de ma memoire", "supprime tous mes souvenirs",
        "efface toute ma memoire", "delete all my memories", "delete my memory"
    )
    private val webResearch = listOf("cherche sur internet", "recherche sur internet", "cherche sur le web", "recherche sur le web", "search the web", "look up online", "find online")
    private val documentQuery = listOf("dans mes documents", "dans ce document", "dans le pdf", "in my documents", "in this document", "from this file")
    private val followUps = setOf(
        "et pourquoi", "pourquoi", "why", "et ensuite", "continue", "encore",
        "developpe", "developpe davantage", "explique davantage", "plus de details",
        "et ca", "et cela", "developpe ta reponse", "explique ta reponse",
        "what about that", "and why", "go on", "explain more", "what did you mean",
        "more details", "do that again", "same for this"
    )

    fun normalize(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace("'", " ")
        .replace(Regex("[^a-z0-9+#.]+"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun analyze(text: String, previousUserText: String? = null, previousAssistantText: String? = null): ConversationAnalysis {
        val raw = text.trim().take(4_000)
        val value = normalize(raw)
        val language = detectLanguage(value)
        val followUp = value in followUps || isShortReference(value)
        val resolved = if (followUp && !previousUserText.isNullOrBlank()) {
            when (value) {
                "pourquoi", "et pourquoi", "why", "and why" -> "Explique pourquoi, en tenant compte de la demande précédente : $previousUserText. Dernière réponse : ${previousAssistantText.orEmpty().take(800)}"
                "continue", "et ensuite", "go on" -> "Continue la réponse précédente sur : $previousUserText"
                "developpe ta reponse", "explique ta reponse", "what did you mean" ->
                    "Développe la dernière réponse ORION sur la demande : $previousUserText. Dernière réponse : ${previousAssistantText.orEmpty().take(800)}"
                else -> "À propos de la demande précédente ($previousUserText) : $raw"
            }
        } else raw

        val intent = when {
            value.isBlank() -> ConversationIntent.UNKNOWN
            value in greetings || value.startsWith("bonjour ") || value.startsWith("salut ") || value.startsWith("hello ") -> ConversationIntent.GREETING
            hasAny(value, "qui es tu", "presente toi", "what are you", "who are you", "what is your name") -> ConversationIntent.IDENTITY
            hasAny(value, "aide", "que peux tu faire", "help", "what can you do") -> ConversationIntent.HELP
            hasAny(value, "quelle heure", "donne moi l heure", "what time is it", "current time") -> ConversationIntent.TIME
            hasAny(value, "quelle date", "quel jour sommes nous", "what is the date", "today date") -> ConversationIntent.DATE
            memoryWrite.any(value::startsWith) -> ConversationIntent.MEMORY_WRITE
            isMemoryDeletionRequest(value) -> ConversationIntent.MEMORY_DELETE
            memoryRecall.any(value::contains) -> ConversationIntent.MEMORY_RECALL
            webResearch.any(value::startsWith) -> ConversationIntent.WEB_RESEARCH
            documentQuery.any(value::contains) -> ConversationIntent.DOCUMENT_QUERY
            hasAny(value, "traduis", "traduire", "translate", "translation") -> ConversationIntent.TRANSLATION
            hasAny(value, "resume", "resumer", "synthese", "summarize", "summary") -> ConversationIntent.SUMMARIZATION
            hasAny(value, "ecris du code", "ecris une fonction", "fonction", "function", "programme", "debug", "corrige ce code", "write code", "debug this", "kotlin", "python", "javascript") -> ConversationIntent.CODING
            hasAny(value, "compare", "comparaison", "difference entre", "compare") -> ConversationIntent.COMPARISON
            hasAny(value, "planifie", "prepare un plan", "make a plan", "plan my", "organise ma journee", "organise mon agenda", "organise mon emploi du temps") -> ConversationIntent.PLANNING
            hasAny(value, "etat du systeme", "diagnostic", "status", "system status") -> ConversationIntent.STATUS
            followUp -> ConversationIntent.FOLLOW_UP
            hasAny(value, "raisonne", "raisonnement", "preuve", "demontrer", "etape par etape", "reason step by step", "why") -> ConversationIntent.REASONING
            hasAny(value, "explique", "definition", "qu est ce que", "que sais tu de", "quelle info possedes tu", "quelles informations possedes tu", "quelle information possedes tu", "quelle information as tu sur", "what information do you have about", "comment fonctionne", "how does", "explain", "what is") -> ConversationIntent.EXPLANATION
            hasAny(value, "ouvre", "envoie", "publie", "supprime", "achete", "open ", "send ", "post ", "delete ", "buy ") -> ConversationIntent.ACTION_REQUEST
            else -> ConversationIntent.GENERAL
        }

        val task = when (intent) {
            ConversationIntent.TRANSLATION -> ModelTask.TRANSLATION
            ConversationIntent.SUMMARIZATION -> ModelTask.SUMMARIZATION
            ConversationIntent.CODING -> ModelTask.CODING
            ConversationIntent.REASONING, ConversationIntent.COMPARISON, ConversationIntent.PLANNING -> ModelTask.REASONING
            else -> ModelTask.GENERAL_CHAT
        }
        val targetLanguage = extractTargetLanguage(value)
        val subject = extractSubject(raw, value)
        val quoted = Regex("[«“\"']([^»”\"']{1,1000})[»”\"']").find(raw)?.groupValues?.get(1)
        val target = Regex("(?i)(?:dans|sur|vers|to|into)\\s+([\\p{L}0-9_-]{2,60})").find(raw)?.groupValues?.get(1)
        val risk = when {
            intent == ConversationIntent.MEMORY_DELETE || hasAny(value, "efface tout", "delete all", "factory reset", "supprime tous mes souvenirs") -> ConversationRisk.DESTRUCTIVE
            hasAny(value, "envoie", "publie", "appelle", "achete", "send ", "post ", "call ", "purchase", "transfer money") -> ConversationRisk.EXTERNAL_SIDE_EFFECT
            hasAny(value, "mot de passe", "password", "compte bancaire", "bank account", "adresse personnelle") -> ConversationRisk.SENSITIVE
            intent == ConversationIntent.ACTION_REQUEST -> ConversationRisk.LOW
            else -> ConversationRisk.NONE
        }
        val clarification = when {
            intent == ConversationIntent.UNKNOWN -> "Peux-tu reformuler ta demande ?"
            intent == ConversationIntent.MEMORY_WRITE && memoryWrite.any { value == it } -> "Quelle information souhaites-tu que je retienne ?"
            intent == ConversationIntent.WEB_RESEARCH && value in webResearch -> "Quel sujet dois-je rechercher sur le Web ?"
            intent == ConversationIntent.TRANSLATION && !hasTranslationPayload(value) -> "Quel texte souhaites-tu traduire ?"
            intent == ConversationIntent.TRANSLATION && targetLanguage == null -> "Vers quelle langue souhaites-tu traduire ce texte ?"
            intent == ConversationIntent.COMPARISON && subject == null -> "Quels éléments souhaites-tu comparer ?"
            intent == ConversationIntent.ACTION_REQUEST && risk == ConversationRisk.EXTERNAL_SIDE_EFFECT -> "Confirme l'action exacte et son destinataire avant toute exécution."
            followUp && previousUserText.isNullOrBlank() -> "À quelle demande précédente fais-tu référence ?"
            else -> null
        }
        val confidence = when {
            intent == ConversationIntent.UNKNOWN -> 0.0
            intent == ConversationIntent.GENERAL -> 0.45
            intent == ConversationIntent.FOLLOW_UP && previousUserText.isNullOrBlank() -> 0.35
            clarification != null -> 0.55
            intent in setOf(ConversationIntent.GREETING, ConversationIntent.TIME, ConversationIntent.DATE, ConversationIntent.IDENTITY, ConversationIntent.HELP) -> 0.98
            else -> 0.82
        }
        return ConversationAnalysis(
            rawText = raw, normalizedText = value, intent = intent, modelTask = task,
            language = language, confidence = confidence,
            entities = ConversationEntities(quoted, target, targetLanguage, subject,
                Regex("\\b([0-9]{1,4})\\b").find(value)?.groupValues?.get(1)?.toIntOrNull(),
                Regex("\\b(aujourd hui|demain|ce soir|la semaine prochaine|today|tomorrow|tonight)\\b").find(value)?.value),
            risk = risk, requiresClarification = clarification != null,
            clarificationQuestion = clarification, isFollowUp = followUp,
            resolvedText = resolved.take(6_000),
            reasons = listOf("intent=$intent", "language=$language", "followUp=$followUp", "risk=$risk")
        )
    }

    private fun hasAny(value: String, vararg phrases: String) = phrases.any { value.contains(it) }

    private fun isMemoryDeletionRequest(value: String): Boolean {
        if (memoryDelete.any(value::startsWith)) return true
        if (value.startsWith("oublie ") || value.startsWith("forget ")) {
            // « oublie de… » est souvent une formulation ordinaire, pas une demande
            // explicite d'effacement d'un souvenir personnel.
            return !value.startsWith("oublie de ") && !value.startsWith("forget to ")
        }
        return false
    }

    private fun isShortReference(value: String) = value.split(" ").size <= 5 &&
        (value.startsWith("et ") || value.startsWith("ce ") || value.startsWith("cela") ||
            value.startsWith("ca ") || value.startsWith("it ") || value.startsWith("that ") ||
            value in setOf("pourquoi", "why", "continue", "encore", "developpe", "and why", "go on"))
    private fun detectLanguage(value: String): ConversationLanguage {
        // Comparaison par mots entiers : évite de détecter « the » dans « other »
        // ou « que » au milieu d'un mot.
        val words = value.split(' ').filter(String::isNotBlank).toSet()
        val french = setOf("bonjour", "salut", "pourquoi", "comment", "explique", "avec", "dans", "que", "quelle", "les", "des", "est", "une", "pour")
        val english = setOf("hello", "what", "why", "how", "explain", "with", "the", "and", "please", "this", "that", "are", "you", "for")
        val fr = words.count { it in french }
        val en = words.count { it in english }
        return when {
            fr > 0 && en > 0 -> ConversationLanguage.MIXED
            fr > en -> ConversationLanguage.FRENCH
            en > fr -> ConversationLanguage.ENGLISH
            else -> ConversationLanguage.UNKNOWN
        }
    }
    private fun hasTranslationPayload(value: String): Boolean {
        val withoutVerb = value.replace(Regex("^(traduis|traduire|translate|translation)\\s*"), "")
        val withoutTarget = withoutVerb.replace(
            Regex("\\b(en anglais|anglais|to english|into english|en francais|francais|to french|into french|en espagnol|espagnol|spanish|en arabe|arabe|arabic|lingala)\\b"),
            ""
        ).trim()
        return withoutTarget.isNotBlank()
    }

    private fun extractTargetLanguage(value: String): String? = when {
        hasAny(value, "anglais", "english", "en anglais", "to english") -> "English"
        hasAny(value, "francais", "french", "en francais", "to french") -> "French"
        hasAny(value, "espagnol", "spanish") -> "Spanish"
        hasAny(value, "arabe", "arabic") -> "Arabic"
        hasAny(value, "lingala") -> "Lingala"
        else -> null
    }
    private fun extractSubject(raw: String, normalized: String): String? {
        if (normalized.contains("ces deux") || normalized.contains("these two")) return raw.take(300)
        val marker = listOf("sur ", "de ", "about ", "between ", "entre ", "avec ", "with ")
            .firstOrNull { normalized.contains(it) } ?: return null
        val rawMarker = Regex("(?i)" + Regex.escape(marker.trim()) + "\\s+")
        val match = rawMarker.find(raw) ?: return null
        return raw.substring(match.range.last + 1).trim().takeIf { it.isNotBlank() }?.take(300)
    }
}
