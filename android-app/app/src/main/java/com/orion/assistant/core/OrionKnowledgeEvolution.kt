package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.text.Normalizer
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.security.DigestInputStream
import java.util.zip.GZIPInputStream
import java.net.InetAddress
import java.net.URI
import java.net.IDN
import java.net.UnknownHostException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Dépôt documentaire partagé. Les originaux et connaissances durables sont écrits
 * dans ORION_DATA via SAF; les caches privés ne sont jamais la mémoire maîtresse.
 */
class OrionKnowledgeRepository(
    private val context: Context,
    private val vault: OrionDataVault,
    private val documents: DocumentStore
) {
    private val prefs = context.getSharedPreferences("orion_knowledge_evolution", Context.MODE_PRIVATE)
    private val maxDocumentBytes = 10L * 1024 * 1024
    private val supported = setOf("pdf", "docx", "epub", "txt", "md", "csv", "html", "htm")
    /** HTTP client: les adresses DNS sont contrôlées et épinglées au moment de la connexion. */
    private val safeHttp = OkHttpClient.Builder()
        .dns { hostname ->
            val addresses = InetAddress.getAllByName(hostname).toList()
            if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) {
                throw UnknownHostException("Adresse DNS non publique refusée.")
            }
            addresses
        }
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()


    fun registerScanRoot(uri: Uri, flags: Int): Boolean {
        require(!isInsideVault(uri)) {
            "ORION_DATA et ses sous-dossiers sont exclus de l'analyse pour éviter les imports circulaires."
        }
        val take = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return try {
            context.contentResolver.takePersistableUriPermission(uri, take)
            val current = JSONArray(prefs.getString("scan_roots", "[]") ?: "[]")
            val values = (0 until current.length()).mapNotNull { current.optString(it).takeIf { value -> value.isNotBlank() } }.toMutableSet()
            values.add(uri.toString())
            prefs.edit().putString("scan_roots", JSONArray(values.toList()).toString()).apply()
            true
        } catch (_: Exception) { false }
    }

    /** Refuse ORION_DATA lui-même ainsi que tous ses descendants SAF. */
    private fun isInsideVault(candidate: Uri): Boolean {
        val vaultUri = vault.configuredTreeUri() ?: return false
        return runCatching {
            val rootId = DocumentsContract.getTreeDocumentId(vaultUri)
            val candidateId = DocumentsContract.getTreeDocumentId(candidate)
            candidateId == rootId || candidateId.startsWith("$rootId/")
        }.getOrDefault(candidate == vaultUri)
    }

    fun removeScanRoot(uri: Uri) {
        val current = JSONArray(prefs.getString("scan_roots", "[]") ?: "[]")
        val values = (0 until current.length()).mapNotNull { current.optString(it).takeIf { value -> value.isNotBlank() } }
            .filterNot { it == uri.toString() }
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        prefs.edit().putString("scan_roots", JSONArray(values).toString()).apply()
    }

    fun scanRootCount(): Int = runCatching {
        JSONArray(prefs.getString("scan_roots", "[]") ?: "[]").length()
    }.getOrDefault(0)

    /** Importe un document choisi: original + texte extrait + connaissance indexable. */
    fun importDocument(uri: Uri): String {
        check(vault.isConfigured()) { "Connecte d'abord le dossier ORION_DATA." }
        ensureCoreStructure()
        val name = displayName(uri)
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        require(extension in supported) { "Format non pris en charge. Formats : PDF, DOCX, EPUB, TXT, MD, CSV et HTML." }
        val original = copyOriginal(uri, name)
        val extracted = documents.importDocument(uri)
        val text = extracted.readText(Charsets.UTF_8).take(1_000_000)
        require(text.isNotBlank()) { "Aucun texte exploitable n'a été extrait." }
        val id = sha256((uri.toString() + ":" + original).toByteArray())
        writeText("documents/extracted", "$id.txt", text)
        val knowledgeId = vault.saveKnowledge(
            title = name.take(180),
            category = "documents",
            content = text,
            source = "ORION_DATA/DOCUMENTS/IMPORTED/$original"
        )
        return "Document conservé dans ORION_DATA (ID connaissance $knowledgeId)."
    }

    /** Ingestion des résultats de recherche manuelle; chaque source garde son URL et son statut. */
    fun ingestSearchResults(query: String, results: List<WebSearchClient.Result>): Int {
        if (!vault.isConfigured()) return 0
        val candidates = results.take(8).mapNotNull { result ->
            runCatching {
                val parsed = URI(result.url)
                val host = parsed.host?.let { IDN.toASCII(it.trimEnd('.')).lowercase(Locale.ROOT) }.orEmpty()
                require(isAllowedHttpsUrl(parsed, host)) { "URL source non publique ou adresse réseau privée refusée." }
                val fetchedText = runCatching {
                    val request = Request.Builder().url(result.url)
                        .header("User-Agent", "ORION-ULTIMATE/1.0 (Android; knowledge indexing)")
                        .header("Accept", "text/html,text/plain;q=0.9")
                        .get().build()
                    safeHttp.newCall(request).execute().use { response ->
                        if (!response.isSuccessful || response.code in 300..399) return@use ""
                        val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                        if (!contentType.startsWith("text/html") && !contentType.startsWith("text/plain")) return@use ""
                        val stream = response.body?.byteStream() ?: return@use ""
                        val html = readLimited(stream, 1_500_000).toString(Charsets.UTF_8)
                        val page = Jsoup.parse(html, result.url)
                        page.select("script,style,nav,footer,header,form,aside,noscript").remove()
                        page.body()?.text().orEmpty().replace(Regex("\\s+"), " ").trim()
                    }
                }.getOrNull().orEmpty()
                // Même si l'éditeur bloque l'accès à la page, conserver le titre et l'extrait
                // du moteur de recherche comme information candidate, jamais comme fait vérifié.
                val body = fetchedText.takeIf { it.length >= 500 }
                    ?: result.snippet.trim().takeIf { it.length >= 60 }.orEmpty()
                if (body.isBlank()) return@runCatching null
                val queryTerms = titleTokens(query)
                val pageTerms = titleTokens(result.title + " " + body.take(12_000))
                if (queryTerms.isNotEmpty() && queryTerms.intersect(pageTerms).isEmpty()) return@runCatching null
                Candidate(result, body.take(100_000), host)
            }.getOrNull()
        }
        return saveCandidates(query, candidates)
    }

    fun runWeeklyEvolution(): Pair<Int, Int> {
        if (!vault.isConfigured()) return 0 to 0
        ensureCoreStructure()
        val docs = scanRegisteredRoots()
        // La veille documentaire fonctionne même hors ligne; la recherche Web est facultative.
        val connected = runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork
            val caps = network?.let(manager::getNetworkCapabilities)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
        if (!connected) {
            prefs.edit().putLong("last_weekly_phone_scan", System.currentTimeMillis()).apply()
            return docs to 0
        }
        val topics = listOf(
            "actualités scientifiques découvertes technologie cette semaine",
            "intelligence artificielle recherche nouvelles avancées",
            "électronique télécommunications innovations recherche",
            "informatique cybersécurité standards technologies",
            "santé publique sciences données organisations internationales",
            "mathématiques physique découvertes publications"
        )
        var saved = 0
        val client = WebSearchClient()
        topics.forEach { topic ->
            runCatching {
                val results = client.search(topic, 3)
                val before = saved
                saved += ingestSearchResults(topic, results)
            }
        }
        prefs.edit().putLong("last_weekly_scan", System.currentTimeMillis())
            .putLong("last_weekly_phone_scan", System.currentTimeMillis())
            .putLong("last_weekly_internet_scan", System.currentTimeMillis()).apply()
        return docs to saved
    }

    /** Crée les répertoires de référence sans effacer ni déplacer aucun fichier existant. */
    fun ensureCoreStructure(): Boolean {
        if (!vault.ensureStructure()) return false
        val required = listOf(
            "system/migrations", "ai_engine/runtime-config", "ai_engine/engine-versions",
            "models/gguf", "models/whisper", "models/embeddings", "models/translation",
            "memory/personal", "memory/long-term", "memory/facts", "memory/associations", "memory/indexes",
            "conversations/history", "conversations/sessions", "conversations/summaries",
            "knowledge/internet/sources", "knowledge/internet/pending", "knowledge/internet/validated",
            "knowledge/books", "knowledge/courses", "knowledge/sciences", "knowledge/technology",
            "documents/imported", "documents/extracted", "documents/generated",
            "dictionaries/fr/entries", "dictionaries/en/entries",
            "dictionaries/fr-en/entries", "dictionaries/en-fr/entries",
            "translations/dictionaries", "translations/offline-packs",
            "voice/profiles", "voice/language-resources",
            "tasks/plans", "tasks/history", "schedules/weekly-phone-scan",
            "schedules/weekly-internet-research", "skills/catalog", "skills/permissions",
            "plugins/manifests", "plugins/settings", "indexes/lexical", "indexes/semantic",
            "cache", "backups/manifests", "backups/archives", "logs/diagnostics"
        )
        return required.all { ensurePath(it) != null }
    }

    fun saveDictionaryEntry(word: String, definition: String, language: String) {
        require(word.length <= 180 && definition.length <= 20_000)
        val branch = when (language) {
            "fr" -> "dictionaries/fr/entries"
            "en" -> "dictionaries/en/entries"
            "fr-en" -> "dictionaries/fr-en/entries"
            else -> "dictionaries/en-fr/entries"
        }
        val folder = ensurePath(branch) ?: throw IOException("Dossier dictionnaire inaccessible.")
        val id = sha256((language + ":" + word.lowercase(Locale.ROOT)).toByteArray())
        val payload = JSONObject().put("schema_version", 1).put("id", id)
            .put("word", word.take(180)).put("definition", definition.take(20_000))
            .put("language", language).put("created_at", System.currentTimeMillis())
            .put("sha256_definition", sha256(definition.toByteArray()))
        val file = folder.findFile("$id.json") ?: folder.createFile("application/json", "$id.json")
            ?: throw IOException("Création de l'entrée dictionnaire impossible.")
        context.contentResolver.openOutputStream(file.uri, "w").use { out ->
            requireNotNull(out).write(payload.toString().toByteArray(Charsets.UTF_8))
        }
    }

    private data class Candidate(val result: WebSearchClient.Result, val text: String, val host: String)

    private fun saveCandidates(query: String, candidates: List<Candidate>): Int {
        var saved = 0
        val tokensByTitle = candidates.associate { it.result.url to titleTokens(it.result.title) }
        candidates.forEach { candidate ->
            val duplicateHosts = candidates.filter { other ->
                other.result.url != candidate.result.url && other.host != candidate.host &&
                    tokensByTitle[candidate.result.url].orEmpty().intersect(tokensByTitle[other.result.url].orEmpty()).size >= 2
            }.map { it.host }.distinct()
            // Plusieurs titres similaires ne prouvent pas la véracité d'un fait.
            // Le statut reste candidat jusqu'à une validation humaine explicite.
            val trusted = isEstablishedSource(candidate.host)
            val status = if (duplicateHosts.isNotEmpty()) "multi_source_candidate" else "candidate"
            val urlHash = sha256(candidate.result.url.toByteArray())
            val sourceDir = ensurePath("knowledge/internet/sources") ?: continue
            if (sourceDir.findFile("$urlHash.json") != null) continue
            val category = "internet_pending"
            val title = candidate.result.title.ifBlank { query }.take(180)
            val source = candidate.result.url
            val metadata = JSONObject()
                .put("schema_version", 1).put("query", query.take(240))
                .put("title", title).put("url", source).put("host", candidate.host)
                .put("captured_at", System.currentTimeMillis()).put("status", status)
                .put("trusted_domain", trusted).put("corroborating_hosts", JSONArray(duplicateHosts))
                .put("snippet", candidate.result.snippet.take(500))
            runCatching {
                val file = sourceDir.createFile("application/json", "$urlHash.json")
                    ?: throw IOException("Création du manifeste de source impossible.")
                try {
                    vault.saveKnowledge(title, category, candidate.text, source)
                    context.contentResolver.openOutputStream(file.uri, "w").use { out ->
                        requireNotNull(out).write(metadata.toString().toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    saved++
                } catch (error: Exception) {
                    file.delete()
                    throw error
                }
            }
        }
        return saved
    }

    /** Importe un pack UTF-8 TSV: mot<TAB>définition; langue fr, en ou fr-en. */
    fun importDictionaryPack(uri: Uri, language: String): Int {
        require(language in setOf("fr", "en", "fr-en")) { "Langue de dictionnaire invalide." }
        ensureCoreStructure()
        val sourceName = displayName(uri)
        if (sourceName.endsWith(".jsonl", true) || sourceName.endsWith(".jsonl.gz", true)) {
            require(language == "fr" || language == "en") { "Les packs Kaikki doivent être importés en français ou en anglais." }
            return importKaikkiJsonl(uri, language, sourceName)
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Pack de dictionnaire illisible.")
        val packBytes = readLimited(input, 12 * 1024 * 1024)
        val text = packBytes.toString(Charsets.UTF_8)
        var count = 0
        text.lineSequence().take(20_001).forEach { line ->
            val parts = line.split('\t', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                if (language == "fr-en") {
                    saveDictionaryEntry(parts[0].trim(), parts[1].trim(), "fr-en")
                    saveDictionaryEntry(parts[1].trim(), parts[0].trim(), "en-fr")
                } else {
                    saveDictionaryEntry(parts[0].trim(), parts[1].trim(), language)
                }
                count++
            }
        }
        // Conserve la provenance et signale explicitement l'absence de licence fournie.
        val importDir = ensurePath("dictionaries/catalog/imports")
            ?: throw IOException("Dossier de catalogue dictionnaire inaccessible.")
        val digest = sha256(packBytes)
        val manifest = JSONObject().put("schema_version", 1).put("id", digest)
            .put("source_file", displayName(uri).take(180)).put("language", language)
            .put("sha256_pack", digest).put("entries_imported", count)
            .put("license_status", "not_provided_review_required")
            .put("imported_at", System.currentTimeMillis())
        val manifestFile = importDir.findFile("$digest.json")
            ?: importDir.createFile("application/json", "$digest.json")
            ?: throw IOException("Manifeste du pack dictionnaire impossible à créer.")
        context.contentResolver.openOutputStream(manifestFile.uri, "w").use { output ->
            requireNotNull(output).write(manifest.toString().toByteArray(Charsets.UTF_8))
        }
        return count
    }

    /**
     * Import streaming Kaikki/Wiktextract JSONL, y compris .jsonl.gz.
     * Les entrées sont rangées en shards par préfixe de deux caractères pour
     * éviter des millions de petits fichiers et limiter les lectures de recherche.
     */
    private fun importKaikkiJsonl(uri: Uri, language: String, sourceName: String): Int {
        val folder = ensurePath("dictionaries/$language/kaikki")
            ?: throw IOException("Dossier de dictionnaire Kaikki inaccessible.")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Fichier dictionnaire illisible.")
        val rawDigest = MessageDigest.getInstance("SHA-256")
        val digestInput = DigestInputStream(BufferedInputStream(input), rawDigest)
        val decoded = if (sourceName.endsWith(".gz", true)) GZIPInputStream(digestInput, 64 * 1024) else digestInput
        val buffers = linkedMapOf<String, StringBuilder>()
        val files = hashMapOf<String, DocumentFile>()
        var imported = 0
        var inspected = 0
        var expandedBytes = 0L
        val createdAt = System.currentTimeMillis()

        fun flush(bucket: String) {
            val buffer = buffers[bucket] ?: return
            if (buffer.isEmpty()) return
            val file = files[bucket] ?: folder.findFile("$bucket.jsonl")
                ?.takeIf { it.isFile }?.also { files[bucket] = it }
                ?: folder.createFile("application/x-ndjson", "$bucket.jsonl")
                    ?.also { files[bucket] = it }
                ?: throw IOException("Création du shard dictionnaire impossible : $bucket")
            val output = context.contentResolver.openOutputStream(file.uri, "wa")
                ?: throw IOException("Le fournisseur Android ne permet pas d'ajouter au shard $bucket.")
            output.use { it.write(buffer.toString().toByteArray(Charsets.UTF_8)); it.flush() }
            buffer.setLength(0)
        }

        try {
            BufferedReader(InputStreamReader(decoded, Charsets.UTF_8), 64 * 1024).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    expandedBytes += line.toByteArray(Charsets.UTF_8).size + 1
                    if (expandedBytes > 8L * 1024 * 1024 * 1024) throw IOException("Le dictionnaire dépasse la limite de sécurité de 8 Go décompressés.")
                    if (line.length > 256 * 1024) continue
                    inspected++
                    val entry = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    if (entry.optString("lang_code") != language) continue
                    val word = entry.optString("word").trim()
                    if (word.isBlank() || word.length > 180) continue
                    val senses = entry.optJSONArray("senses") ?: continue
                    val glosses = linkedSetOf<String>()
                    for (i in 0 until senses.length()) {
                        val sense = senses.optJSONObject(i) ?: continue
                        val values = sense.optJSONArray("glosses") ?: continue
                        for (j in 0 until values.length()) {
                            val gloss = values.optString(j).trim()
                            if (gloss.isNotBlank() && gloss.length <= 2000) glosses.add(gloss)
                            if (glosses.size >= 8) break
                        }
                        if (glosses.size >= 8) break
                    }
                    if (glosses.isEmpty()) continue
                    val definition = glosses.joinToString(" ; ").take(8000)
                    val normalized = Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                        .replace(Regex("\\p{Mn}+"), "")
                        .replace(Regex("[^a-z0-9]"), "")
                    val bucket = (normalized + "__").take(2)
                    val payload = JSONObject().put("word", word).put("definition", definition)
                        .put("language", language).put("created_at", createdAt)
                        .put("sha256_definition", sha256(definition.toByteArray(Charsets.UTF_8)))
                    buffers.getOrPut(bucket) { StringBuilder() }.append(payload.toString()).append('\n')
                    imported++
                    if ((buffers[bucket]?.length ?: 0) >= 64 * 1024) flush(bucket)
                }
            }
            buffers.keys.toList().forEach { key -> flush(key) }
        } catch (e: Exception) {
            buffers.keys.toList().forEach { key -> runCatching { flush(key) } }
            if (e is IOException) throw e
            throw IOException("Import JSONL interrompu après $imported entrée(s).", e)
        }

        val digest = rawDigest.digest().joinToString("") { "%02x".format(it) }
        val importDir = ensurePath("dictionaries/catalog/imports")
            ?: throw IOException("Dossier de catalogue dictionnaire inaccessible.")
        val manifest = JSONObject().put("schema_version", 1).put("id", digest)
            .put("source_file", sourceName.take(180)).put("language", language)
            .put("sha256_pack", digest).put("entries_imported", imported)
            .put("lines_inspected", inspected).put("expanded_bytes", expandedBytes)
            .put("format", "kaikki-wiktextract-jsonl").put("license", "CC-BY-SA/GFDL")
            .put("attribution", "Wiktionary via Wiktextract/Kaikki; voir SOURCE_ATTRIBUTION.md")
            .put("imported_at", createdAt)
        val manifestFile = importDir.createFile("application/json", "$digest.json")
            ?: throw IOException("Manifeste du pack dictionnaire impossible à créer.")
        context.contentResolver.openOutputStream(manifestFile.uri, "w").use { output ->
            requireNotNull(output).write(manifest.toString().toByteArray(Charsets.UTF_8))
        }
        return imported
    }

    private fun scanRegisteredRoots(): Int {
        val roots = runCatching {
            val json = JSONArray(prefs.getString("scan_roots", "[]") ?: "[]")
            (0 until json.length()).mapNotNull { json.optString(it).takeIf { value -> value.isNotBlank() }?.let(Uri::parse) }
        }.getOrDefault(emptyList())
        var imported = 0
        var inspected = 0
        roots.forEach { uri ->
            val root = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull() ?: return@forEach
            fun visit(folder: DocumentFile, depth: Int) {
                if (depth > 4 || inspected >= 80 || imported >= 20) return
                folder.listFiles().forEach { file ->
                    if (inspected >= 80 || imported >= 20) return
                    if (file.isDirectory) { visit(file, depth + 1); return@forEach }
                    val name = file.name ?: return@forEach
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (!file.isFile || ext !in supported || file.length() !in 1L..maxDocumentBytes) return@forEach
                    inspected++
                    val key = sha256((file.uri.toString() + ":" + file.lastModified() + ":" + file.length()).toByteArray())
                    if (prefs.getBoolean("seen_$key", false)) return@forEach
                    val result = runCatching { importDocument(file.uri) }
                    if (result.isSuccess) {
                        prefs.edit().putBoolean("seen_$key", true).apply()
                        imported++
                    }
                }
            }
            visit(root, 0)
        }
        return imported
    }

    private fun copyOriginal(uri: Uri, name: String): String {
        val extension = name.substringAfterLast('.', "bin").lowercase(Locale.ROOT).take(8)
        val id = sha256(uri.toString().toByteArray()).take(24)
        val safeName = "$id.$extension"
        val folder = ensurePath("documents/imported") ?: throw IOException("Dossier documents/imported inaccessible.")
        if (folder.findFile(safeName) != null) return safeName
        val target = folder.createFile(mimeFor(extension), safeName) ?: throw IOException("Création du document original impossible.")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Lecture du document impossible.")
            val output = context.contentResolver.openOutputStream(target.uri, "w") ?: throw IOException("Écriture du document impossible.")
            input.use { src -> output.use { dst ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = src.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxDocumentBytes) throw IOException("Document trop volumineux (10 Mo maximum).")
                    dst.write(buffer, 0, n)
                }
                dst.flush()
            } }
            return safeName
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    private fun writeText(path: String, name: String, value: String) {
        val folder = ensurePath(path) ?: throw IOException("Dossier $path inaccessible.")
        val file = folder.findFile(name) ?: folder.createFile("text/plain", name)
            ?: throw IOException("Création du texte extrait impossible.")
        context.contentResolver.openOutputStream(file.uri, "w").use { out ->
            requireNotNull(out).write(value.toByteArray(Charsets.UTF_8))
        }
    }

    private fun ensurePath(path: String): DocumentFile? {
        var current = vault.configuredTreeUri()?.let { DocumentFile.fromTreeUri(context, it) } ?: return null
        path.split('/').forEach { segment ->
            if (segment.isBlank() || segment == "." || segment == "..") return null
            val existing = current.findFile(segment)
            current = if (existing != null) existing.takeIf { it.isDirectory } ?: return null
                else current.createDirectory(segment) ?: return null
        }
        return current
    }

    private fun displayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0) ?: "document"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    }

    private fun mimeFor(ext: String): String = when (ext) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "epub" -> "application/epub+zip"
        "txt", "md", "csv" -> "text/plain"
        "html", "htm" -> "text/html"
        else -> "application/octet-stream"
    }

    /** Refuse les URL non HTTPS, les ports exotiques et les autorités ambiguës. */
    private fun isAllowedHttpsUrl(uri: URI, host: String): Boolean =
        uri.scheme.equals("https", true) && host.length in 4..253 &&
            uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443) &&
            host != "localhost" && !host.endsWith(".localhost") &&
            !host.endsWith(".local") && !host.endsWith(".internal") &&
            !host.matches(Regex("[0-9.]+")) && !host.contains(':') &&
            !host.startsWith("[") && !host.endsWith("]")

    /** N'autorise que les adresses unicast publiques; utilisé au moment de la résolution DNS. */
    private fun isPublicAddress(address: InetAddress): Boolean {
        val bytes = address.address
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            return when {
                a == 0 || a == 10 || a == 127 || a >= 224 -> false
                a == 100 && b in 64..127 -> false
                a == 169 && b == 254 -> false
                a == 172 && b in 16..31 -> false
                a == 192 && b == 168 -> false
                a == 192 && b == 0 && c in setOf(0, 2) -> false
                a == 198 && b in 18..19 -> false
                a == 198 && b == 51 && c == 100 -> false
                a == 203 && b == 0 && c == 113 -> false
                else -> true
            }
        }
        if (bytes.size != 16) return false
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        val globalUnicast = (first and 0xE0) == 0x20
        val uniqueLocal = (first and 0xFE) == 0xFC
        val documentation = first == 0x20 && second == 0x01 &&
            (bytes[2].toInt() and 0xff) == 0x0D && (bytes[3].toInt() and 0xff) == 0xB8
        val ipv4Mapped = bytes.take(10).all { it.toInt() == 0 } &&
            bytes[10].toInt() == -1 && bytes[11].toInt() == -1
        return globalUnicast && !uniqueLocal && !documentation && !ipv4Mapped
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): ByteArray {
        input.use { source ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw IOException("Page Web trop volumineuse.")
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private fun hostOf(url: String): String = runCatching { Uri.parse(url).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")

    private fun titleTokens(title: String): Set<String> = title.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 4 && it !in STOP_WORDS }.toSet()

    private fun isEstablishedSource(host: String): Boolean {
        val h = host.removePrefix("www.")
        return TRUSTED_SUFFIXES.any { h == it || h.endsWith(".$it") }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private val STOP_WORDS = setOf("avec", "dans", "pour", "this", "that", "from", "with", "have", "what", "when", "where", "how")
        private val TRUSTED_SUFFIXES = setOf(
            "gov", "edu", "who.int", "un.org", "nasa.gov", "nature.com", "science.org",
            "ieee.org", "acm.org", "reuters.com", "apnews.com", "bbc.com", "britannica.com"
        )
    }
}

class OrionKnowledgeEvolutionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val vault = OrionDataVault(applicationContext)
        if (!vault.isConfigured()) return@withContext Result.success()
        runCatching {
            val repository = OrionKnowledgeRepository(applicationContext, vault, DocumentStore(applicationContext))
            val (documents, web) = repository.runWeeklyEvolution()
            Result.success(androidx.work.workDataOf("documents_imported" to documents, "web_items_saved" to web))
        }.getOrElse { Result.retry() }
    }
}

object OrionKnowledgeEvolutionScheduler {
    private const val UNIQUE_WORK = "orion-weekly-knowledge-evolution"
    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<OrionKnowledgeEvolutionWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }
}
