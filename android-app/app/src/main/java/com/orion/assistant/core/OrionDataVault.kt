package com.orion.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.text.Normalizer

/**
 * Accès au dossier ORION_DATA choisi par l'utilisateur via le Storage Access Framework.
 *
 * Les URI SAF sont utilisées à la place de chemins absolus : Android peut fournir
 * un fournisseur cloud, une carte SD ou le stockage partagé. Aucun fichier existant
 * n'est déplacé ni supprimé par cette classe.
 */
class OrionDataVault(private val context: Context) {
    companion object {
        private const val PREFS = "orion_data_vault"
        private const val KEY_TREE_URI = "tree_uri"
        private val DIRECTORIES = listOf(
            "system", "memory", "conversations", "knowledge", "dictionaries",
            "documents", "models", "voice", "tasks", "indexes", "backups", "logs",
            "ai_engine", "translations", "schedules", "skills", "plugins", "cache"
        )
        private const val MAX_ENTRY_BYTES = 2 * 1024 * 1024
    }

    data class KnowledgeEntry(
        val id: String,
        val title: String,
        val category: String,
        val content: String,
        val source: String?,
        val createdAt: Long
    )

    /** Intent à lancer depuis ActivityResultContracts.StartActivityForResult. */
    fun createFolderPickerIntent(): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )

    /** À appeler avec l'URI et les flags retournés par le sélecteur Android. */
    @Synchronized
    fun attachTree(uri: Uri, resultFlags: Int): Boolean {
        val requestedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val takeFlags = resultFlags and requestedFlags
        if ((takeFlags and requestedFlags) != requestedFlags) return false

        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previousUri = preferences.getString(KEY_TREE_URI, null)
        val previousParsed = previousUri?.let(Uri::parse)
        val alreadyGranted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        var acquiredNewGrant = false
        fun releaseNewGrant() {
            if (acquiredNewGrant && previousParsed != uri) {
                runCatching { context.contentResolver.releasePersistableUriPermission(uri, takeFlags) }
                acquiredNewGrant = false
            }
        }
        return try {
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            acquiredNewGrant = !alreadyGranted
            val root = DocumentFile.fromTreeUri(context, uri)
            if (root == null || !root.isDirectory || !root.canRead() || !root.canWrite()) {
                releaseNewGrant()
                return false
            }

            // Vérifie la nouvelle arborescence avant de la valider comme mémoire active.
            if (!preferences.edit().putString(KEY_TREE_URI, uri.toString()).commit()) {
                releaseNewGrant()
                return false
            }
            if (ensureStructure()) {
                true
            } else {
                // Une connexion incomplète ne doit jamais remplacer le dossier ORION_DATA valide.
                preferences.edit().apply {
                    if (previousUri == null) remove(KEY_TREE_URI)
                    else putString(KEY_TREE_URI, previousUri)
                }.commit()
                releaseNewGrant()
                false
            }
        } catch (_: SecurityException) {
            preferences.edit().apply {
                if (previousUri == null) remove(KEY_TREE_URI)
                else putString(KEY_TREE_URI, previousUri)
            }.commit()
            releaseNewGrant()
            false
        } catch (_: Exception) {
            preferences.edit().apply {
                if (previousUri == null) remove(KEY_TREE_URI)
                else putString(KEY_TREE_URI, previousUri)
            }.commit()
            releaseNewGrant()
            false
        }
    }

    fun isConfigured(): Boolean = rootOrNull() != null

    fun configuredTreeUri(): Uri? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE_URI, null)?.let(Uri::parse)

    /** Recrée les dossiers manquants sans toucher aux fichiers présents. */
    @Synchronized
    fun ensureStructure(): Boolean {
        val root = rootOrNull() ?: return false
        return try {
            if (!DIRECTORIES.all { name -> childDirectory(root, name) != null }) return false
            val system = root.findFile("system")?.takeIf { it.isDirectory } ?: return false
            val existingSchema = system.findFile("schema.json")
            val schemaFile = existingSchema ?: system.createFile("application/json", "schema.json") ?: return false
            if (existingSchema == null) {
                val versionName = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
                }.getOrDefault("unknown")
                val schema = JSONObject()
                    .put("format", "ORION_DATA")
                    .put("schema_version", 1)
                    .put("app_version", versionName)
                    .put("initialized_at", System.currentTimeMillis())
                context.contentResolver.openOutputStream(schemaFile.uri, "w").use { output ->
                    requireNotNull(output) { "Écriture du schéma ORION_DATA impossible." }
                    output.write(schema.toString().toByteArray(Charsets.UTF_8))
                    output.flush()
                }
            } else {
                val raw = context.contentResolver.openInputStream(schemaFile.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: return false
                val version = JSONObject(raw).optInt("schema_version", -1)
                if (version != 1) return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    data class UiPreferences(val theme: String, val visibleModules: Set<String>)

    /** Sauvegarde les préférences d'interface exportables, sans données système sensibles. */
    @Synchronized
    @Throws(IOException::class)
    fun saveUiPreferences(theme: String, visibleModules: Set<String>): String {
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val folder = childDirectory(root, "system") ?: throw IOException("Dossier system inaccessible.")
        val safeTheme = theme.uppercase().take(40).ifBlank { "JARVIS" }
        val modules = org.json.JSONArray()
        visibleModules.filter { it.matches(Regex("[A-Z_]{1,40}")) }.sorted().forEach { modules.put(it) }
        val payload = JSONObject().put("schema_version", 1).put("theme", safeTheme)
            .put("visible_modules", modules).put("saved_at", System.currentTimeMillis())
            .toString().toByteArray(Charsets.UTF_8)
        val name = "ui_preferences.json"
        val file = folder.findFile(name) ?: folder.createFile("application/json", name)
            ?: throw IOException("Création des préférences impossible.")
        try {
            val output = context.contentResolver.openOutputStream(file.uri, "w") ?: throw IOException("Écriture des préférences impossible.")
            output.use { it.write(payload); it.flush() }
        } catch (e: Exception) {
            file.delete()
            throw IOException("Sauvegarde des préférences interrompue.", e)
        }
        return name
    }

    /** Récupère le dernier jeu de préférences exporté. */
    @Synchronized
    fun readUiPreferences(): UiPreferences? {
        val root = rootOrNull() ?: return null
        val folder = root.findFile("system") ?: return null
        val file = folder.findFile("ui_preferences.json")?.takeIf { it.isFile }
            ?: folder.listFiles().filter { candidate ->
                val name = candidate.name ?: return@filter false
                candidate.isFile && name.startsWith("ui_preferences_") && name.endsWith(".json", true)
            }.maxByOrNull { it.lastModified() } ?: return null
        return runCatching {
            val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@runCatching null
            if (raw.toByteArray(Charsets.UTF_8).size > 256 * 1024) return@runCatching null
            val obj = JSONObject(raw)
            val modules = obj.optJSONArray("visible_modules") ?: org.json.JSONArray()
            UiPreferences(
                obj.optString("theme", "JARVIS").take(40),
                (0 until modules.length()).mapNotNull { modules.optString(it).takeIf { value -> value.matches(Regex("[A-Z_]{1,40}")) } }.toSet()
            )
        }.getOrNull()
    }

    data class MemoryRecord(val id: String, val content: String, val category: String, val createdAt: Long)

    /** Mémoire portable persistante. L'identifiant déterministe rend les écritures idempotentes. */
    @Synchronized
    @Throws(IOException::class)
    fun saveMemoryRecord(content: String, category: String = "general"): String {
        val clean = content.trim().take(4000)
        require(clean.isNotBlank()) { "Le souvenir est vide." }
        val root = rootOrNull() ?: throw IOException("ORION_DATA n'est pas connecté.")
        val memoryRoot = childDirectory(root, "memory") ?: throw IOException("Dossier mémoire inaccessible.")
        val safeCategory = category.lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]"), "_").take(40).ifBlank { "general" }
        val folder = childDirectory(memoryRoot, "long-term")
            ?.let { childDirectory(it, safeCategory) }
            ?: throw IOException("Dossier de mémoire durable inaccessible.")
        val id = sha256((safeCategory + "\\n" + clean).toByteArray(Charsets.UTF_8))
        val existing = folder.findFile("$id.json")
        if (existing != null && existing.isFile) {
            val valid = runCatching {
                val raw = context.contentResolver.openInputStream(existing.uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching false
                if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching false
                val saved = JSONObject(raw)
                saved.optString("id") == id && saved.optString("content") == clean &&
                    saved.optString("sha256_content") == sha256(clean.toByteArray(Charsets.UTF_8))
            }.getOrDefault(false)
            if (valid) return id
            if (!existing.delete()) throw IOException("Le souvenir existant est invalide et ne peut pas être remplacé.")
        }
        val payload = JSONObject().put("schema_version", 1).put("id", id)
            .put("content", clean).put("category", safeCategory)
            .put("created_at", System.currentTimeMillis())
            .put("sha256_content", sha256(clean.toByteArray(Charsets.UTF_8)))
        val file = folder.createFile("application/json", "$id.json")
            ?: throw IOException("Création du souvenir impossible.")
        try {
            val output = context.contentResolver.openOutputStream(file.uri, "w")
                ?: throw IOException("Écriture du souvenir impossible.")
            output.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)); it.flush() }
        } catch (error: Exception) {
            file.delete()
            throw IOException("Enregistrement du souvenir interrompu.", error)
        }
        return id
    }

    /** Recherche uniquement dans les souvenirs portables dont l'empreinte est valide. */
    @Synchronized
    fun searchMemoryRecords(query: String, maxResults: Int = 10): List<MemoryRecord> {
        val root = rootOrNull() ?: return emptyList()
        val base = root.findFile("memory") ?: return emptyList()
        val terms = query.trim().lowercase(java.util.Locale.ROOT)
            .split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 2 }.take(8)
        val found = mutableListOf<MemoryRecord>()
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 4 || found.size >= 500) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true) runCatching {
                    val raw = context.contentResolver.openInputStream(file.uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching
                    if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching
                    val obj = JSONObject(raw)
                    val content = obj.optString("content")
                    if (content.isBlank() || sha256(content.toByteArray(Charsets.UTF_8)) != obj.optString("sha256_content")) return@runCatching
                    if (terms.isEmpty() || terms.any { content.contains(it, true) }) {
                        found.add(MemoryRecord(obj.optString("id"), content.take(4000),
                            obj.optString("category", "general"), obj.optLong("created_at")))
                    }
                }
            }
        }
        visit(base, 0)
        return found.sortedByDescending { it.createdAt }.take(maxResults.coerceIn(1, 50))
    }

    @Synchronized
    fun countMemoryRecords(): Int {
        val root = rootOrNull() ?: return 0
        val base = root.findFile("memory") ?: return 0
        var count = 0
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 4 || count >= 100_000) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true) {
                    val valid = runCatching {
                        val raw = context.contentResolver.openInputStream(file.uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching false
                        if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching false
                        val obj = JSONObject(raw)
                        val value = obj.optString("content")
                        value.isNotBlank() && sha256(value.toByteArray(Charsets.UTF_8)) == obj.optString("sha256_content")
                    }.getOrDefault(false)
                    if (valid) count++
                }
            }
        }
        visit(base, 0)
        return count
    }

    @Synchronized
    fun deleteMemoryRecords(query: String): Int {
        val root = rootOrNull() ?: return 0
        val base = root.findFile("memory") ?: return 0
        val terms = query.trim().lowercase(java.util.Locale.ROOT)
            .split(Regex("[^\\p{L}0-9]+")).filter { it.length >= 2 }.take(8)
        if (terms.isEmpty()) return 0
        var removed = 0
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 4) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true) {
                    val matches = runCatching {
                        val raw = context.contentResolver.openInputStream(file.uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching false
                        val obj = JSONObject(raw)
                        val value = obj.optString("content")
                        value.isNotBlank() && sha256(value.toByteArray(Charsets.UTF_8)) == obj.optString("sha256_content") &&
                            terms.any { value.contains(it, true) }
                    }.getOrDefault(false)
                    if (matches && file.delete()) removed++
                }
            }
        }
        visit(base, 0)
        return removed
    }

    @Synchronized
    fun deleteAllMemoryRecords(): Int {
        val root = rootOrNull() ?: throw IOException("ORION_DATA n'est pas connecté.")
        val base = root.findFile("memory") ?: return 0
        var removed = 0
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 5) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true && file.delete()) removed++
            }
        }
        visit(base, 0)
        return removed
    }

    data class DictionaryEntry(val word: String, val definition: String, val language: String, val createdAt: Long)

    /** Enregistre un élément de dictionnaire portable dans ORION_DATA/dictionaries. */
    @Synchronized
    @Throws(IOException::class)
    fun saveDictionaryEntry(word: String, definition: String, language: String = "fr"): String {
        require(word.isNotBlank() && word.length <= 180) { "Le mot doit contenir entre 1 et 180 caractères." }
        require(definition.isNotBlank()) { "La définition est vide." }
        val cleanDefinition = definition.trim()
        val bytes = cleanDefinition.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_ENTRY_BYTES) { "La définition dépasse 2 Mo." }
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val lang = language.lowercase().replace(Regex("[^a-z0-9_-]"), "").take(12).ifBlank { "fr" }
        val base = childDirectory(root, "dictionaries") ?: throw IOException("Dossier dictionaries inaccessible.")
        val languageDir = childDirectory(base, lang) ?: throw IOException("Langue de dictionnaire inaccessible.")
        val folder = childDirectory(languageDir, "entries") ?: throw IOException("Dossier d'entrées du dictionnaire inaccessible.")
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val json = JSONObject()
            .put("schema_version", 1)
            .put("id", id)
            .put("word", word.trim())
            .put("definition", cleanDefinition)
            .put("language", lang)
            .put("created_at", now)
            .put("sha256_definition", sha256(bytes))
        val file = folder.createFile("application/json", "$id.json") ?: throw IOException("Création de l'entrée impossible.")
        try {
            val output = context.contentResolver.openOutputStream(file.uri, "w") ?: throw IOException("Écriture impossible.")
            output.use { it.write(json.toString().toByteArray(Charsets.UTF_8)); it.flush() }
        } catch (e: Exception) {
            file.delete()
            throw IOException("Enregistrement du dictionnaire interrompu.", e)
        }
        return id
    }

    data class ConversationRecord(val role: String, val content: String, val createdAt: Long)

    /** Retourne les derniers échanges portables, triés chronologiquement. */
    @Synchronized
    fun recentConversationRecords(maxResults: Int = 12): List<ConversationRecord> {
        val root = rootOrNull() ?: return emptyList()
        val history = root.findFile("conversations")?.findFile("history") ?: return emptyList()
        val records = mutableListOf<ConversationRecord>()
        var inspected = 0
        history.listFiles().filter { it.isDirectory }.sortedByDescending { it.name.orEmpty() }
            .take(14).forEach { day ->
                day.listFiles().filter { it.isFile && it.name?.endsWith(".json", true) == true }
                    .sortedByDescending { it.lastModified() }.forEach { file ->
                        if (inspected++ >= 300 || records.size >= maxResults.coerceIn(1, 50)) return@forEach
                        runCatching {
                            val raw = context.contentResolver.openInputStream(file.uri)
                                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching
                            if (raw.toByteArray(Charsets.UTF_8).size > 16 * 1024) return@runCatching
                            val obj = JSONObject(raw)
                            val role = obj.optString("role")
                            val content = obj.optString("content")
                            if (role !in setOf("user", "assistant", "system") || content.isBlank()) return@runCatching
                            if (sha256(content.toByteArray(Charsets.UTF_8)) != obj.optString("sha256_content")) return@runCatching
                            records.add(ConversationRecord(role, content.take(1800), obj.optLong("created_at")))
                        }
                    }
            }
        return records.sortedBy { it.createdAt }.takeLast(maxResults.coerceIn(1, 50))
    }

    /** Recherche les conversations portables récentes, sans charger l'historique complet. */
    @Synchronized
    fun searchConversationRecords(query: String, maxResults: Int = 5): List<ConversationRecord> {
        val root = rootOrNull() ?: return emptyList()
        val conversations = root.findFile("conversations") ?: return emptyList()
        val history = conversations.findFile("history") ?: return emptyList()
        val terms = query.trim().lowercase(java.util.Locale.ROOT)
            .split(Regex("\\s+")).filter { it.length > 1 }.take(8)
        if (terms.isEmpty()) return emptyList()
        val found = mutableListOf<ConversationRecord>()
        var inspected = 0
        history.listFiles().filter { it.isDirectory }
            .sortedByDescending { it.name.orEmpty() }.take(30).forEach { day ->
                day.listFiles().filter { it.isFile && it.name?.endsWith(".json", true) == true }
                    .sortedByDescending { it.lastModified() }.forEach { file ->
                        if (inspected++ >= 1200 || found.size >= maxResults.coerceIn(1, 20)) return@forEach
                        runCatching {
                            val raw = context.contentResolver.openInputStream(file.uri)
                                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching
                            if (raw.toByteArray(Charsets.UTF_8).size > 16 * 1024) return@runCatching
                            val obj = JSONObject(raw)
                            val role = obj.optString("role")
                            val content = obj.optString("content")
                            if (role !in setOf("user", "assistant", "system") || content.isBlank()) return@runCatching
                            if (sha256(content.toByteArray(Charsets.UTF_8)) != obj.optString("sha256_content")) return@runCatching
                            if (terms.any { content.contains(it, true) }) {
                                found.add(ConversationRecord(role, content.take(1800), obj.optLong("created_at")))
                            }
                        }
                    }
            }
        return found.sortedByDescending { it.createdAt }.take(maxResults.coerceIn(1, 20))
    }

    /** Recherche locale dans les entrées du dictionnaire exportable. */
    @Synchronized
    fun searchDictionary(query: String, maxResults: Int = 10): List<DictionaryEntry> {
        val root = rootOrNull() ?: return emptyList()
        val base = root.findFile("dictionaries") ?: return emptyList()
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.length > 1 }.take(12)
        if (terms.isEmpty()) return emptyList()
        val wantedShards = terms.mapNotNull { term ->
            val normalized = Normalizer.normalize(term, Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .replace(Regex("[^a-z0-9]"), "")
            normalized.take(2).takeIf { it.isNotBlank() }?.padEnd(2, '_')?.plus(".jsonl")
        }.toSet()
        val found = mutableListOf<DictionaryEntry>()
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 2 || found.size >= maxResults.coerceIn(1, 50)) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true) runCatching {
                    val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: return@runCatching
                    if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching
                    val obj = JSONObject(raw)
                    val word = obj.optString("word")
                    val definition = obj.optString("definition")
                    val language = obj.optString("language", "fr")
                    val expectedHash = obj.optString("sha256_definition")
                    if (sha256(definition.toByteArray(Charsets.UTF_8)) == expectedHash &&
                        terms.any { word.contains(it, true) || definition.contains(it, true) }) {
                        found.add(DictionaryEntry(word, definition, language, obj.optLong("created_at")))
                    }
                }
                else if (file.name?.endsWith(".jsonl", true) == true &&
                    file.name in wantedShards && found.size < maxResults.coerceIn(1, 50)) runCatching {
                    context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
                        lines.forEach { line ->
                            if (found.size < maxResults.coerceIn(1, 50)) runCatching {
                                val obj = JSONObject(line)
                                val word = obj.optString("word")
                                val definition = obj.optString("definition")
                                val language = obj.optString("language", "fr")
                                val expectedHash = obj.optString("sha256_definition")
                                if (word.isNotBlank() && definition.isNotBlank() &&
                                    sha256(definition.toByteArray(Charsets.UTF_8)) == expectedHash &&
                                    terms.any { word.contains(it, true) }) {
                                    found.add(DictionaryEntry(word, definition, language, obj.optLong("created_at")))
                                }
                            }
                        }
                    }
                }
            }
        }
        visit(base, 0)
        return found.sortedByDescending { it.createdAt }.take(maxResults.coerceIn(1, 50))
    }

    /** Archive les échanges dans ORION_DATA pour qu'ils survivent à la réinstallation de l'APK. */
    @Synchronized
    @Throws(IOException::class)
    fun saveConversationRecord(role: String, content: String): String {
        require(role in setOf("user", "assistant", "system"))
        val clean = content.trim().take(6000)
        require(clean.isNotBlank())
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val conversations = childDirectory(root, "conversations") ?: throw IOException("Dossier conversations inaccessible.")
        val history = childDirectory(conversations, "history") ?: throw IOException("Dossier conversations/history inaccessible.")
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
        val daily = childDirectory(history, day) ?: throw IOException("Dossier d'historique inaccessible.")
        val id = UUID.randomUUID().toString()
        val json = JSONObject().put("schema_version", 1).put("id", id).put("role", role)
            .put("content", clean).put("created_at", System.currentTimeMillis())
            .put("sha256_content", sha256(clean.toByteArray(Charsets.UTF_8)))
        val file = daily.createFile("application/json", "$id.json")
            ?: throw IOException("Création de l'échange impossible.")
        try {
            val output = context.contentResolver.openOutputStream(file.uri, "w")
                ?: throw IOException("Écriture de l'échange impossible.")
            output.use { it.write(json.toString().toByteArray(Charsets.UTF_8)); it.flush() }
        } catch (error: Exception) {
            file.delete()
            throw IOException("Archivage de l'échange interrompu.", error)
        }
        return id
    }

    /** Migration idempotente de l'ancien historique chiffré vers les conversations portables. */
    @Synchronized
    @Throws(IOException::class)
    fun saveMigratedConversationRecords(entries: List<String>): Int {
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val conversations = childDirectory(root, "conversations")
            ?: throw IOException("Dossier conversations inaccessible.")
        val history = childDirectory(conversations, "history")
            ?: throw IOException("Dossier conversations/history inaccessible.")
        val legacyDay = childDirectory(history, "legacy")
            ?: throw IOException("Dossier d'historique migré inaccessible.")
        var saved = 0
        entries.take(5000).forEachIndexed { index, raw ->
            val clean = raw.trim().take(4000)
            if (clean.isBlank()) return@forEachIndexed
            val role = when {
                clean.startsWith("MOI:", true) -> "user"
                clean.startsWith("ORION:", true) -> "assistant"
                else -> "system"
            }
            val content = if (role == "system") clean else clean.substringAfter(':').trim()
            if (content.isBlank()) return@forEachIndexed
            val id = sha256(("legacy-conversation:$index:$role:$content").toByteArray(Charsets.UTF_8))
            if (legacyDay.findFile("$id.json") != null) return@forEachIndexed
            val created = System.currentTimeMillis() - (entries.size - index).coerceAtLeast(0) * 1000L
            val json = JSONObject().put("schema_version", 1).put("id", id).put("role", role)
                .put("content", content).put("created_at", created)
                .put("sha256_content", sha256(content.toByteArray(Charsets.UTF_8)))
            val file = legacyDay.createFile("application/json", "$id.json")
                ?: throw IOException("Création d'un échange migré impossible.")
            try {
                val output = context.contentResolver.openOutputStream(file.uri, "w")
                    ?: throw IOException("Écriture d'un échange migré impossible.")
                output.use { it.write(json.toString().toByteArray(Charsets.UTF_8)); it.flush() }
                saved++
            } catch (error: Exception) {
                file.delete()
                throw IOException("Migration de l'historique interrompue.", error)
            }
        }
        return saved
    }

    /** Enregistre une connaissance en JSON avec identifiant stable et empreinte SHA-256. */
    @Synchronized
    @Throws(IOException::class)
    fun saveKnowledge(
        title: String,
        category: String,
        content: String,
        source: String? = null
    ): String {
        require(title.isNotBlank()) { "Le titre est obligatoire." }
        require(content.isNotBlank()) { "Le contenu est vide." }
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_ENTRY_BYTES) { "La connaissance dépasse 2 Mo." }
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val safeCategory = category.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]"), "_").take(48).ifBlank { "general" }
        val knowledge = childDirectory(root, "knowledge")
            ?: throw IOException("Impossible d'accéder au dossier knowledge.")
        val categoryDir = childDirectory(knowledge, safeCategory)
            ?: throw IOException("Impossible de créer la catégorie.")
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val digest = sha256(bytes)
        val json = JSONObject()
            .put("schema_version", 1)
            .put("id", id)
            .put("title", title.trim().take(180))
            .put("category", safeCategory)
            .put("content", content)
            .put("source", source ?: JSONObject.NULL)
            .put("created_at", now)
            .put("sha256_content", digest)
        val file = categoryDir.createFile("application/json", "$id.json")
            ?: throw IOException("Impossible de créer le fichier de connaissance.")
        try {
            context.contentResolver.openOutputStream(file.uri, "w").use { output ->
                requireNotNull(output) { "Impossible d'écrire la connaissance." }
                output.write(json.toString().toByteArray(Charsets.UTF_8))
                output.flush()
            }
        } catch (error: Exception) {
            file.delete()
            throw IOException("Enregistrement interrompu; fichier temporaire supprimé.", error)
        }
        return id
    }

    /** Copie un GGUF validé dans ORION_DATA/models sans déplacer ni remplacer le modèle actif. */
    @Synchronized
    @Throws(IOException::class)
    fun copyModelToVault(source: java.io.File): String {
        if (!source.isFile || !source.name.endsWith(".gguf", true)) throw IOException("Aucun modèle GGUF actif à copier.")
        if (source.length() !in 8L..(2L * 1024 * 1024 * 1024)) throw IOException("Taille du modèle non prise en charge (maximum 2 Go).")
        java.io.FileInputStream(source).use { input ->
            val header = ByteArray(8)
            var offset = 0
            while (offset < header.size) {
                val n = input.read(header, offset, header.size - offset)
                if (n < 0) throw IOException("Modèle GGUF incomplet.")
                offset += n
            }
            val version = (header[4].toInt() and 0xff) or ((header[5].toInt() and 0xff) shl 8) or
                ((header[6].toInt() and 0xff) shl 16) or ((header[7].toInt() and 0xff) shl 24)
            if (String(header, 0, 4, Charsets.US_ASCII) != "GGUF" || version !in 2..3)
                throw IOException("Signature ou version GGUF invalide.")
        }
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val models = childDirectory(root, "models") ?: throw IOException("Dossier models inaccessible.")
        val folder = childDirectory(models, "gguf") ?: throw IOException("Dossier models/gguf inaccessible.")
        val name = "active-model_${System.currentTimeMillis()}.gguf"
        val target = folder.createFile("application/octet-stream", name) ?: throw IOException("Création du modèle impossible.")
        var manifestFile: DocumentFile? = null
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            val output = context.contentResolver.openOutputStream(target.uri, "w") ?: throw IOException("Écriture du modèle impossible.")
            java.io.FileInputStream(source).use { input ->
                output.use { out ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        copied += n
                        if (copied > 2L * 1024 * 1024 * 1024) throw IOException("Le modèle dépasse 2 Go.")
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                    out.flush()
                }
            }
            if (copied != source.length()) throw IOException("Copie du modèle incomplète.")
            val sourceHash = digest.digest()
            val verifyDigest = MessageDigest.getInstance("SHA-256")
            var verifiedBytes = 0L
            val verifyInput = context.contentResolver.openInputStream(target.uri)
                ?: throw IOException("Impossible de vérifier le modèle copié.")
            verifyInput.use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    verifiedBytes += n
                    verifyDigest.update(buffer, 0, n)
                }
            }
            if (verifiedBytes != copied || !MessageDigest.isEqual(sourceHash, verifyDigest.digest()))
                throw IOException("La vérification SHA-256 du modèle copié a échoué.")
            val manifest = JSONObject().put("file", name).put("size", copied)
                .put("sha256", sourceHash.joinToString("") { "%02x".format(it) })
                .put("created_at", System.currentTimeMillis())
            manifestFile = folder.createFile("application/json", "$name.json")
                ?: throw IOException("Création du manifeste modèle impossible.")
            context.contentResolver.openOutputStream(requireNotNull(manifestFile).uri, "w").use { out ->
                requireNotNull(out) { "Écriture du manifeste impossible." }
                out.write(manifest.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            return name
        } catch (e: Exception) {
            target.delete()
            manifestFile?.delete()
            if (e is IOException) throw e
            throw IOException("Copie du modèle vers ORION_DATA impossible.", e)
        }
    }

    /**
     * Restaure dans le cache privé le dernier GGUF portable dont le manifeste et le SHA-256 sont valides.
     * Le modèle original dans ORION_DATA n'est jamais modifié.
     */
    @Synchronized
    @Throws(IOException::class)
    fun restoreLatestModelTo(destination: java.io.File): Boolean {
        val root = rootOrNull() ?: return false
        val folder = root.findFile("models")?.findFile("gguf") ?: return false
        val allowedParent = java.io.File(context.filesDir, "models").canonicalFile
        val target = destination.canonicalFile
        if (target.parentFile != allowedParent) throw IOException("Destination de restauration GGUF non autorisée.")
        if (!allowedParent.exists() && !allowedParent.mkdirs()) throw IOException("Cache privé des modèles inaccessible.")

        val manifests = folder.listFiles()
            .filter { it.isFile && it.name?.endsWith(".gguf.json", true) == true }
            .sortedByDescending { it.lastModified() }
        for (manifestFile in manifests) {
            val temp = java.io.File(allowedParent, target.name + ".restore.tmp")
            try {
                val raw = context.contentResolver.openInputStream(manifestFile.uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: continue
                if (raw.toByteArray(Charsets.UTF_8).size > 16 * 1024) continue
                val manifest = JSONObject(raw)
                val modelName = manifest.optString("file")
                val expectedSize = manifest.optLong("size", -1L)
                val expectedHash = manifest.optString("sha256")
                if (!modelName.matches(Regex("active-model_[0-9]+\\.gguf")) ||
                    expectedSize !in 8L..(2L * 1024 * 1024 * 1024) ||
                    !expectedHash.matches(Regex("[a-f0-9]{64}"))) continue
                val modelFile = folder.findFile(modelName)?.takeIf { it.isFile } ?: continue
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                val input = context.contentResolver.openInputStream(modelFile.uri) ?: continue
                input.use { source ->
                    java.io.FileOutputStream(temp, false).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            copied += count
                            if (copied > expectedSize || copied > 2L * 1024 * 1024 * 1024)
                                throw IOException("Taille du GGUF portable incohérente.")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                if (copied != expectedSize ||
                    !digest.digest().joinToString("") { "%02x".format(it) }.equals(expectedHash, true)) {
                    temp.delete()
                    continue
                }
                val validHeader = java.io.FileInputStream(temp).use { verify ->
                    val header = ByteArray(8)
                    var offset = 0
                    while (offset < header.size) {
                        val count = verify.read(header, offset, header.size - offset)
                        if (count < 0) throw IOException("En-tête GGUF tronqué.")
                        offset += count
                    }
                    val version = (header[4].toInt() and 0xff) or ((header[5].toInt() and 0xff) shl 8) or
                        ((header[6].toInt() and 0xff) shl 16) or ((header[7].toInt() and 0xff) shl 24)
                    String(header, 0, 4, Charsets.US_ASCII) == "GGUF" && version in 2..3
                }
                if (!validHeader) {
                    temp.delete()
                    continue
                }
                try {
                    java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    if (!temp.renameTo(target)) throw IOException("Publication du modèle restauré impossible.")
                }
                return true
            } catch (error: Exception) {
                temp.delete()
                if (error is IOException && error.message?.contains("non autorisée") == true) throw error
                // Un manifeste ou modèle invalide est ignoré; on essaie le suivant.
            }
        }
        return false
    }

    /** Copie les anciennes mémoires chiffrées Android Keystore vers deux archives JSON portables. */
    @Synchronized
    @Throws(IOException::class)
    fun saveLegacySnapshot(memories: List<String>, conversations: List<String>, documents: List<Pair<String, String>> = emptyList(), reminders: List<Triple<Int, String, Long>> = emptyList()): List<String> {
        val root = rootOrNull() ?: throw IOException("Dossier ORION_DATA non configuré.")
        val stamp = System.currentTimeMillis()
        fun write(folderName: String, fileName: String, rows: List<String>): String {
            val folder = childDirectory(root, folderName) ?: throw IOException("Dossier $folderName inaccessible.")
            val array = org.json.JSONArray()
            rows.forEach { array.put(it) }
            val payload = JSONObject()
                .put("schema_version", 1)
                .put("type", if (folderName == "memory") "legacy_memory_snapshot" else "legacy_conversation_snapshot")
                .put("exported_at", stamp)
                .put("count", rows.size)
                .put("items", array)
                .toString()
                .toByteArray(Charsets.UTF_8)
            if (payload.size > 20 * 1024 * 1024) throw IOException("L'export $folderName dépasse 20 Mo.")
            val file = folder.createFile("application/json", fileName) ?: throw IOException("Création de $fileName impossible.")
            try {
                val output = context.contentResolver.openOutputStream(file.uri, "w") ?: throw IOException("Écriture impossible.")
                output.use { it.write(payload); it.flush() }
            } catch (e: Exception) {
                file.delete()
                throw IOException("Export interrompu : $fileName", e)
            }
            return fileName
        }
        val memoryFile = write("memory", "legacy_memory_$stamp.json", memories)
        var conversationFileName: String? = null
        var documentsFileName: String? = null
        var reminderFileName: String? = null
        try {
            val conversationFile = write("conversations", "legacy_conversations_$stamp.json", conversations)
            conversationFileName = conversationFile
            val documentArray = org.json.JSONArray()
            documents.forEach { (name, text) ->
                documentArray.put(JSONObject().put("name", name.take(180)).put("text", text))
            }
            val documentPayload = JSONObject()
                .put("schema_version", 1)
                .put("type", "legacy_document_snapshot")
                .put("exported_at", stamp)
                .put("count", documents.size)
                .put("documents", documentArray)
                .toString().toByteArray(Charsets.UTF_8)
            if (documentPayload.size > 40 * 1024 * 1024) throw IOException("L'export des documents dépasse 40 Mo.")
            val documentsDir = childDirectory(root, "documents") ?: throw IOException("Dossier documents inaccessible.")
            val documentsName = "legacy_documents_$stamp.json"
            val documentsFile = documentsDir.createFile("application/json", documentsName)
                ?: throw IOException("Création de l'export documents impossible.")
            documentsFileName = documentsName
            try {
                val output = context.contentResolver.openOutputStream(documentsFile.uri, "w")
                    ?: throw IOException("Écriture de l'export documents impossible.")
                output.use { it.write(documentPayload); it.flush() }
            } catch (e: Exception) {
                documentsFile.delete()
                throw IOException("Export des documents interrompu.", e)
            }
            val reminderArray = org.json.JSONArray()
            reminders.filter { it.third > System.currentTimeMillis() }.take(1000).forEach { (id, title, triggerAt) ->
                reminderArray.put(JSONObject().put("id", id).put("title", title.take(180)).put("trigger_at", triggerAt))
            }
            val reminderPayload = JSONObject()
                .put("schema_version", 1)
                .put("type", "legacy_reminder_snapshot")
                .put("exported_at", stamp)
                .put("count", reminderArray.length())
                .put("reminders", reminderArray)
                .toString().toByteArray(Charsets.UTF_8)
            val tasksDir = childDirectory(root, "tasks") ?: throw IOException("Dossier tasks inaccessible.")
            val reminderName = "legacy_reminders_$stamp.json"
            val reminderFile = tasksDir.createFile("application/json", reminderName)
                ?: throw IOException("Création de l'export des rappels impossible.")
            reminderFileName = reminderName
            try {
                val output = context.contentResolver.openOutputStream(reminderFile.uri, "w")
                    ?: throw IOException("Écriture de l'export des rappels impossible.")
                output.use { it.write(reminderPayload); it.flush() }
            } catch (e: Exception) {
                reminderFile.delete()
                throw IOException("Export des rappels interrompu.", e)
            }
            return listOf(memoryFile, conversationFile, documentsName, reminderName)
        } catch (e: Exception) {
            root.findFile("memory")?.findFile(memoryFile)?.delete()
            conversationFileName?.let { root.findFile("conversations")?.findFile(it)?.delete() }
            documentsFileName?.let { root.findFile("documents")?.findFile(it)?.delete() }
            reminderFileName?.let { root.findFile("tasks")?.findFile(it)?.delete() }
            throw e
        }
    }

    /** Enregistre chaque rappel actif dans le coffre portable en plus de l'alarme Android. */
    @Synchronized
    @Throws(IOException::class)
    fun savePortableReminder(id: Int, title: String, triggerAt: Long) {
        require(id > 0 && title.isNotBlank() && title.length <= 180 && triggerAt > System.currentTimeMillis())
        val root = rootOrNull() ?: return
        val tasks = childDirectory(root, "tasks") ?: throw IOException("Dossier tasks inaccessible.")
        val folder = childDirectory(tasks, "reminders") ?: throw IOException("Dossier tasks/reminders inaccessible.")
        tasks.findFile("reminder_tombstones")?.findFile("$id.json")?.delete()
        val cleanTitle = title.trim()
        val signature = "$id|$cleanTitle|$triggerAt"
        val payload = JSONObject().put("schema_version", 1).put("id", id)
            .put("title", cleanTitle).put("trigger_at", triggerAt)
            .put("sha256", sha256(signature.toByteArray(Charsets.UTF_8)))
            .put("updated_at", System.currentTimeMillis())
        val file = folder.findFile("$id.json") ?: folder.createFile("application/json", "$id.json")
            ?: throw IOException("Création du rappel portable impossible.")
        try {
            val output = context.contentResolver.openOutputStream(file.uri, "w")
                ?: throw IOException("Écriture du rappel portable impossible.")
            output.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)); it.flush() }
        } catch (error: Exception) {
            throw IOException("Enregistrement du rappel portable interrompu.", error)
        }
    }

    @Synchronized
    fun deletePortableReminder(id: Int) {
        if (id <= 0) return
        val root = rootOrNull() ?: return
        val tasks = childDirectory(root, "tasks") ?: return
        tasks.findFile("reminders")?.findFile("$id.json")?.delete()
        runCatching {
            val tombstones = childDirectory(tasks, "reminder_tombstones") ?: return@runCatching
            val file = tombstones.findFile("$id.json") ?: tombstones.createFile("application/json", "$id.json")
                ?: return@runCatching
            context.contentResolver.openOutputStream(file.uri, "w")?.use {
                it.write(JSONObject().put("id", id).put("deleted_at", System.currentTimeMillis())
                    .toString().toByteArray(Charsets.UTF_8))
            }
        }
    }

    /** Rappels actifs seulement; les instantanés de migration restent en attente de validation. */
    @Synchronized
    fun readActivePortableReminders(): List<Triple<Int, String, Long>> {
        val tasks = rootOrNull()?.findFile("tasks") ?: return emptyList()
        val now = System.currentTimeMillis()
        val deletedIds = tasks.findFile("reminder_tombstones")?.listFiles().orEmpty().mapNotNull {
            it.name?.removeSuffix(".json")?.toIntOrNull()
        }.toSet()
        return tasks.findFile("reminders")?.listFiles().orEmpty().mapNotNull { file ->
            runCatching {
                if (!file.isFile || file.name?.endsWith(".json", true) != true) return@runCatching null
                val raw = context.contentResolver.openInputStream(file.uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return@runCatching null
                if (raw.toByteArray(Charsets.UTF_8).size > 16 * 1024) return@runCatching null
                val item = JSONObject(raw)
                val id = item.optInt("id", -1)
                val title = item.optString("title").take(180)
                val trigger = item.optLong("trigger_at", 0L)
                val expected = sha256("$id|${item.optString("title")}|$trigger".toByteArray(Charsets.UTF_8))
                if (id > 0 && id !in deletedIds && title.isNotBlank() && trigger > now &&
                    expected == item.optString("sha256")) Triple(id, title, trigger) else null
            }.getOrNull()
        }.distinctBy { it.first }.sortedBy { it.third }.take(1000)
    }

    /** Lit les rappels migrés sans les activer automatiquement. */
    @Synchronized
    fun readPortableReminders(): List<Triple<Int, String, Long>> {
        val root = rootOrNull() ?: return emptyList()
        val folder = root.findFile("tasks") ?: return emptyList()
        val now = System.currentTimeMillis()
        val legacy = folder.listFiles().filter { candidate ->
            val name = candidate.name ?: return@filter false
            candidate.isFile && name.startsWith("legacy_reminders_") && name.endsWith(".json", true)
        }.flatMap { file ->
            runCatching {
                val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: return@runCatching emptyList()
                if (raw.toByteArray(Charsets.UTF_8).size > 2 * 1024 * 1024) return@runCatching emptyList()
                val rows = JSONObject(raw).optJSONArray("reminders") ?: return@runCatching emptyList()
                (0 until rows.length()).mapNotNull { index ->
                    val item = rows.optJSONObject(index) ?: return@mapNotNull null
                    val id = item.optInt("id", -1)
                    val title = item.optString("title").take(180)
                    val trigger = item.optLong("trigger_at", 0L)
                    if (id > 0 && title.isNotBlank() && trigger > now) Triple(id, title, trigger) else null
                }
            }.getOrDefault(emptyList())
        }
        val active = readActivePortableReminders()
        val deletedIds = folder.findFile("reminder_tombstones")?.listFiles().orEmpty().mapNotNull { file ->
            file.name?.removeSuffix(".json")?.toIntOrNull()
        }.toSet()
        return (active + legacy).filterNot { it.first in deletedIds }
            .distinctBy { it.first }.sortedBy { it.third }.take(1000)
    }

    /** Recherche dans les instantanés migrés (souvenirs, conversations et documents), sans réseau. */
    @Synchronized
    fun searchLegacyContext(query: String, maxResults: Int = 5, includeDocuments: Boolean = false): List<String> {
        val root = rootOrNull() ?: return emptyList()
        val terms = query.lowercase().split(Regex("\\s+")).filter { it.length > 1 }.take(8)
        if (terms.isEmpty()) return emptyList()
        val found = mutableListOf<String>()
        var bytesRead = 0L
        val folders = if (includeDocuments) listOf("memory", "conversations", "documents", "tasks")
            else listOf("memory", "conversations", "tasks")
        folders.forEach folderLoop@ { folderName ->
            val folder = root.findFile(folderName) ?: return@folderLoop
            folder.listFiles().filter { candidate ->
                val name = candidate.name ?: return@filter false
                candidate.isFile && name.startsWith("legacy_") && name.endsWith(".json", true)
            }
                .sortedByDescending { it.lastModified() }.forEach fileLoop@ { file ->
                    if (found.size >= maxResults.coerceIn(1, 20)) return found
                    val size = file.length()
                    val fileLimit = if (folderName == "documents" && includeDocuments) 40L else 20L
                    val totalLimit = if (includeDocuments) 64L else 32L
                    if (size <= 0 || size > fileLimit * 1024 * 1024 || bytesRead + size > totalLimit * 1024 * 1024) return@fileLoop
                    runCatching {
                        val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: return@runCatching
                        bytesRead += raw.toByteArray(Charsets.UTF_8).size
                        val obj = JSONObject(raw)
                        val items = obj.optJSONArray("items")
                        if (items != null) {
                            for (i in 0 until items.length()) {
                                val value = items.optString(i)
                                if (value.isNotBlank() && terms.any { value.contains(it, true) }) {
                                    found.add("${if (folderName == "memory") "Souvenir" else "Conversation"} : ${value.take(900)}")
                                    if (found.size >= maxResults.coerceIn(1, 20)) break
                                }
                            }
                        }
                        val reminders = obj.optJSONArray("reminders")
                        if (reminders != null) {
                            for (i in 0 until reminders.length()) {
                                val item = reminders.optJSONObject(i) ?: continue
                                val title = item.optString("title")
                                if (title.isNotBlank() && terms.any { title.contains(it, true) }) {
                                    found.add("Rappel : ${title.take(180)}")
                                    if (found.size >= maxResults.coerceIn(1, 20)) break
                                }
                            }
                        }
                        val documents = obj.optJSONArray("documents")
                        if (documents != null) {
                            for (i in 0 until documents.length()) {
                                val item = documents.optJSONObject(i) ?: continue
                                val name = item.optString("name")
                                val value = item.optString("text")
                                if (terms.any { name.contains(it, true) || value.contains(it, true) }) {
                                    found.add("Document ${name} : ${value.take(900)}")
                                    if (found.size >= maxResults.coerceIn(1, 20)) break
                                }
                            }
                        }
                    }
                }
        }
        return found.distinct().take(maxResults.coerceIn(1, 20))
    }

    /** Recherche simple hors ligne; les index avancés pourront être reconstruits ensuite. */
    @Synchronized
    fun searchKnowledge(query: String, maxResults: Int = 20): List<KnowledgeEntry> {
        val root = rootOrNull() ?: return emptyList()
        val knowledge = root.findFile("knowledge") ?: return emptyList()
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.length > 1 }
        if (terms.isEmpty()) return emptyList()
        val found = mutableListOf<KnowledgeEntry>()
        fun visit(folder: DocumentFile, depth: Int) {
            if (depth > 3 || found.size >= maxResults.coerceIn(1, 100)) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) visit(file, depth + 1)
                else if (file.name?.endsWith(".json", true) == true) {
                    runCatching {
                        val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: return@runCatching
                        if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching
                        val obj = JSONObject(raw)
                        val entry = KnowledgeEntry(
                            obj.optString("id"), obj.optString("title"), obj.optString("category"),
                            obj.optString("content"), obj.optString("source").takeUnless { it == "null" },
                            obj.optLong("created_at")
                        )
                        val validHash = sha256(entry.content.toByteArray(Charsets.UTF_8)) == obj.optString("sha256_content")
                        val searchable = (entry.title + " " + entry.category + " " + entry.content).lowercase()
                        if (validHash && terms.any { searchable.contains(it) }) found.add(entry)
                    }
                }
            }
        }
        visit(knowledge, 0)
        return found.sortedByDescending { it.createdAt }.take(maxResults.coerceIn(1, 100))
    }

    /** Lit un fichier de connaissance par son identifiant, sans dépendre d'un chemin absolu. */
    fun readKnowledge(id: String): KnowledgeEntry? {
        require(id.matches(Regex("[a-fA-F0-9-]{36}"))) { "Identifiant invalide." }
        val root = rootOrNull() ?: return null
        val knowledge = root.findFile("knowledge") ?: return null
        fun locate(folder: DocumentFile, depth: Int): DocumentFile? {
            if (depth > 3) return null
            folder.listFiles().forEach { child ->
                if (child.isDirectory) locate(child, depth + 1)?.let { return it }
                else if (child.name == "$id.json") return child
            }
            return null
        }
        val file = locate(knowledge, 0) ?: return null
        return runCatching {
            val raw = context.contentResolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@runCatching null
            if (raw.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_BYTES) return@runCatching null
            val obj = JSONObject(raw)
            val content = obj.optString("content")
            if (sha256(content.toByteArray(Charsets.UTF_8)) != obj.optString("sha256_content")) return@runCatching null
            KnowledgeEntry(
                obj.optString("id"), obj.optString("title"), obj.optString("category"),
                content, obj.optString("source").takeUnless { it == "null" }, obj.optLong("created_at")
            )
        }.getOrNull()
    }

    fun detachTree() {
        val uri = configuredTreeUri() ?: return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_TREE_URI).apply()
    }

    private fun rootOrNull(): DocumentFile? {
        val uri = configuredTreeUri() ?: return null
        return try {
            DocumentFile.fromTreeUri(context, uri)?.takeIf { it.canRead() && it.canWrite() }
        } catch (_: Exception) { null }
    }

    private fun childDirectory(parent: DocumentFile, name: String): DocumentFile? {
        val existing = parent.findFile(name)
        if (existing != null) return existing.takeIf { it.isDirectory }
        return parent.createDirectory(name)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
