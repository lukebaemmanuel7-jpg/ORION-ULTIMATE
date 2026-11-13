package com.orion.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/** Moteur extractif local-first. Les souvenirs personnels ne quittent jamais l'appareil. */
class OrionAnswerEngine {
    data class Answer(val text: String, val usedLocal: Int, val usedWeb: Int)
    private data class WebSource(val title: String, val excerpt: String, val url: String, val score: Int)

    fun answer(question: String, memories: List<String>, passages: List<LocalKnowledgeBase.Passage>, internetAvailable: Boolean): Answer {
        val q = question.trim()
        if (q.isBlank()) return Answer("Je n'ai pas reçu de question.", 0, 0)
        val normalized = normalize(q)
        if (normalized in setOf("salut", "bonjour", "bonsoir", "coucou", "hello", "hey", "salut orion", "bonjour orion")) {
            return Answer("Bonjour. ORION CORE est actif. Je peux consulter la mémoire locale, la bibliothèque documentaire et les sources Internet disponibles. Quelle est ta demande ?", 0, 0)
        }
        if (normalized in setOf("qui es tu", "qui es tu orion", "que peux tu faire")) {
            return Answer("Je suis ORION, ton assistant local. Je recherche d'abord dans la mémoire et les documents de cet appareil, puis dans des sources web publiques si nécessaire. Je classe les extraits et indique leurs sources.", 0, 0)
        }

        val plan = OrionReasoningCore.plan(q)
        val terms = plan.terms
        val personal = plan.intent == OrionReasoningCore.Intent.PERSONAL || isPersonalQuestion(normalized)
        // Une question générale sur soi (« que sais-tu de moi ? ») ne contient
        // souvent aucun mot-clé thématique : dans ce cas, proposer les souvenirs
        // les plus récents sans jamais basculer vers une recherche publique.
        val localMemory = memories.mapIndexedNotNull { index, value ->
            val score = if (personal && terms.isEmpty()) 1 else overlapScore(terms, value)
            if (score > 0 && (personal || score >= 2)) Triple(value, score, index) else null
        }.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.third })
            .take(4).map { it.first to it.second }
        val localDocs = passages.mapNotNull { passage ->
            val score = overlapScore(terms, passage.text + " " + passage.source)
            if (score > 0) passage to score else null
        }.sortedByDescending { it.second }.take(4)

        // Les questions personnelles sont traitées exclusivement sur l'appareil.
        val web = if (internetAvailable && !personal && localDocs.none { it.second >= 2 }) {
            searchPublicSources(q, terms)
        } else emptyList()

        val sections = mutableListOf<String>()
        if (localMemory.isNotEmpty()) {
            sections += "MÉMOIRE PERSONNELLE LOCALE\n" +
                localMemory.joinToString("\n") { "• ${it.first.take(420)}" }
        }
        if (localDocs.isNotEmpty()) {
            sections += "BIBLIOTHÈQUE LOCALE\n" +
                localDocs.joinToString("\n\n") { (passage, _) ->
                    "• ${renderLocalPassage(passage.text, terms)}\nSource locale : ${passage.source}"
                }
        }
        if (web.isNotEmpty()) {
            sections += "SOURCES PUBLIQUES EN LIGNE\n" +
                web.joinToString("\n\n") {
                    "• ${it.title}\n${OrionReasoningCore.selectEvidence(it.excerpt, terms, maxChars = 900)}\nSource : ${it.url}"
                }
        }
        if (sections.isEmpty()) {
            val reason = when {
                personal -> "Je n'ai trouvé aucun souvenir correspondant dans la mémoire locale. Pour protéger tes informations personnelles, cette question n'a pas été envoyée sur Internet."
                !internetAvailable -> "Je n'ai trouvé aucun passage correspondant dans la mémoire ou la bibliothèque locale, et Internet n'est pas disponible."
                else -> "Je n'ai pas trouvé de source suffisamment pertinente. Essaie une formulation plus précise ou ajoute un document à la bibliothèque."
            }
            return Answer(reason, 0, 0)
        }
        val intro = when {
            localMemory.isNotEmpty() && (localDocs.isNotEmpty() || web.isNotEmpty()) -> "J'ai consulté la mémoire locale, puis complété avec les sources disponibles."
            localMemory.isNotEmpty() -> "Voici ce que la mémoire personnelle locale contient sur ce sujet."
            localDocs.isNotEmpty() && web.isNotEmpty() -> "J'ai croisé les documents locaux avec des sources publiques en ligne."
            localDocs.isNotEmpty() -> "J'ai trouvé des passages pertinents dans la bibliothèque locale."
            else -> "Voici les informations retrouvées dans les sources publiques consultées."
        }
        val caution = if (web.isNotEmpty()) "\n\nCes extraits sont des informations récupérées et classées, pas une vérification indépendante de chaque affirmation. Consulte les sources pour contrôler le contexte." else ""
        val reasoningNote = "Analyse de la demande : ${OrionReasoningCore.intentLabel(plan.intent)}."
        return Answer(reasoningNote + "\n" + intro + "\n\n" + sections.joinToString("\n\n") + caution, localMemory.size + localDocs.size, web.size)
    }

    /**
     * Les entrées FAQ sont stockées sous la forme Q/R. N'affiche que la réponse
     * lorsqu'une entrée structurée a été retrouvée, sans perdre sa source.
     */
    private fun renderLocalPassage(text: String, terms: List<String>): String {
        val faq = Regex("(?is)^Q\\s*:\\s*(.*?)\\s+R\\s*:\\s*(.*)$")
            .matchEntire(text.trim())
        if (faq != null) {
            val answer = faq.groupValues[2].trim()
            if (answer.isNotBlank()) {
                return OrionReasoningCore.selectEvidence(answer, terms, maxChars = 720)
            }
        }
        return OrionReasoningCore.selectEvidence(text, terms, maxChars = 720)
    }

    private fun searchPublicSources(query: String, terms: List<String>): List<WebSource> {
        val found = mutableListOf<WebSource>()
        runCatching { searchWikipedia(query, "fr") }.getOrDefault(emptyList()).forEach { found += it }
        if (found.isEmpty()) {
            runCatching { searchWikipedia(query, "en") }.getOrDefault(emptyList()).forEach { found += it }
        }
        if (found.isEmpty()) {
            runCatching { searchDuckDuckGo(query) }.getOrDefault(emptyList()).forEach { found += it }
        }
        return found.distinctBy { it.url }
            .map { it.copy(score = overlapScore(terms, it.title + " " + it.excerpt)) }
            .filter { it.score > 0 }
            .sortedWith(compareByDescending<WebSource> { it.score }.thenBy { it.title.length })
            .take(4)
    }

    private fun searchWikipedia(query: String, language: String): List<WebSource> {
        val searchUrl = URL("https://${language}.wikipedia.org/w/api.php?action=query&list=search&srsearch=${encode(query.take(180))}&srlimit=3&format=json&utf8=1")
        val items = getJson(searchUrl).optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
        val results = mutableListOf<WebSource>()
        for (i in 0 until minOf(items.length(), 3)) {
            val item = items.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            if (title.isBlank()) continue
            val snippet = stripHtml(item.optString("snippet"))
            val full = if (i == 0) runCatching { fetchWikipediaExtract(language, title) }.getOrDefault("") else ""
            results += WebSource(title, full.ifBlank { snippet }, "https://${language}.wikipedia.org/wiki/${encode(title.replace(' ', '_'))}", 0)
        }
        return results
    }

    private fun fetchWikipediaExtract(language: String, title: String): String {
        val url = URL("https://${language}.wikipedia.org/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&titles=${encode(title)}&format=json&redirects=1")
        val pages = getJson(url).optJSONObject("query")?.optJSONObject("pages") ?: return ""
        val keys = pages.keys()
        if (!keys.hasNext()) return ""
        return pages.optJSONObject(keys.next())?.optString("extract").orEmpty().replace(Regex("\\s+"), " ").trim().take(1200)
    }

    private fun searchDuckDuckGo(query: String): List<WebSource> {
        val url = URL("https://api.duckduckgo.com/?q=${encode(query.take(180))}&format=json&no_html=1&skip_disambig=1")
        val root = getJson(url)
        val results = mutableListOf<WebSource>()
        val abstract = root.optString("AbstractText").trim()
        val abstractUrl = root.optString("AbstractURL").trim()
        if (abstract.isNotBlank() && abstractUrl.startsWith("https://")) {
            results += WebSource(root.optString("Heading").ifBlank { "Résumé DuckDuckGo" }, abstract, abstractUrl, 0)
        }
        fun collect(items: JSONArray) {
            for (i in 0 until minOf(items.length(), 8)) {
                val item = items.optJSONObject(i) ?: continue
                val text = item.optString("Text").trim()
                val link = item.optString("FirstURL").trim()
                if (text.isNotBlank() && link.startsWith("https://")) results += WebSource(text.substringBefore(" - ").take(120), text, link, 0)
                collect(item.optJSONArray("Topics") ?: JSONArray())
            }
        }
        collect(root.optJSONArray("RelatedTopics") ?: JSONArray())
        return results
    }

    private fun getJson(url: URL): JSONObject {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3_500
            readTimeout = 4_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ORION-Ultimate-Android/0.9.35")
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Source web HTTP ${code}")
            val bytes = connection.inputStream.use { it.readBytes() }
            require(bytes.size <= 1_500_000) { "Réponse web trop volumineuse." }
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    private fun overlapScore(terms: List<String>, text: String): Int = OrionReasoningCore.score(terms, text)

    private fun isPersonalQuestion(value: String): Boolean =
        Regex("\\b(je|j|moi|mon|ma|mes|me|nous|notre|nos|souviens|souvenir|memoire personnelle|qu ai je|qu est ce que tu sais de moi|chez moi)\\b").containsMatchIn(value)

    private fun stripHtml(value: String): String = value.replace(Regex("<[^>]*>"), " ")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.FRENCH), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}