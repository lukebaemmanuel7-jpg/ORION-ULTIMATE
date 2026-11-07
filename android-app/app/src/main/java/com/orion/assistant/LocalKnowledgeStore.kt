package com.orion.assistant

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private, encrypted collection of user-selected text/Markdown documents. */
class LocalKnowledgeStore(private val context: Context) {
    data class Document(val id: String, val name: String, val text: String)

    private val prefs get() = context.getSharedPreferences("orion_knowledge", Context.MODE_PRIVATE)

    @Synchronized fun import(uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "document.txt"
        val mime = context.contentResolver.getType(uri).orEmpty()
        require(mime.startsWith("text/") || name.endsWith(".md", true) || name.endsWith(".txt", true)) {
            "Pour cette première version, seuls les fichiers texte et Markdown sont acceptés."
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_BYTES) { "Document trop volumineux : limite de 250 Ko." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("Impossible de lire ce document.")
        require(bytes.size <= MAX_BYTES) { "Document trop volumineux : limite de 250 Ko." }
        val body = String(bytes, Charsets.UTF_8).trim()
        require(body.isNotBlank()) { "Le document est vide ou illisible." }
        val docs = readAll().toMutableList()
        require(docs.size < MAX_DOCS) { "Limite de $MAX_DOCS documents atteinte." }
        val id = UUID.randomUUID().toString()
        docs += Document(id, name.take(120), body)
        writeAll(docs)
        return name
    }

    @Synchronized fun list(): List<Document> = readAll().map { it.copy(text = "") }

    @Synchronized fun get(id: String): Document? =
        readAll().firstOrNull { it.id == id }

    @Synchronized fun delete(id: String): Boolean {
        val docs = readAll().toMutableList()
        val removed = docs.removeAll { it.id == id }
        if (removed) writeAll(docs)
        return removed
    }

    @Synchronized fun search(query: String, limit: Int = 3): List<Pair<String, String>> {
        val terms = normalize(query).split(" ").filter { it.length > 2 }.distinct()
        if (terms.isEmpty()) return emptyList()
        return readAll().mapNotNull { doc ->
            val normalized = normalize(doc.text)
            val score = terms.count { normalized.contains(it) }
            if (score == 0) null else {
                val first = terms.firstOrNull { normalized.contains(it) } ?: terms.first()
                val index = normalized.indexOf(first).coerceAtLeast(0)
                val start = (index - 220).coerceAtLeast(0)
                doc.name to doc.text.substring(start, (start + 700).coerceAtMost(doc.text.length))
            }
        }.take(limit)
    }

    @Synchronized fun clear(): Int {
        val count = readAll().size
        prefs.edit().remove(KEY).commit()
        return count
    }

    private fun readAll(): List<Document> = runCatching {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val array = JSONArray(decrypt(raw))
        buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name")
                val body = o.optString("text")
                if (id.isNotBlank() && name.isNotBlank() && body.isNotBlank()) add(Document(id, name, body))
            }
        }
    }.getOrDefault(emptyList())

    private fun writeAll(docs: List<Document>) {
        val array = JSONArray()
        docs.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("text", it.text)) }
        check(prefs.edit().putString(KEY, encrypt(array.toString())).commit()) {
            "Impossible d'enregistrer la bibliothèque chiffrée."
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun encrypt(clear: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(clear.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val packed = Base64.decode(value, Base64.NO_WRAP)
        require(packed.size > 12)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed.copyOfRange(0, 12)))
        return String(cipher.doFinal(packed.copyOfRange(12, packed.size)), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    companion object {
        private const val KEY = "encrypted_documents"
        private const val ALIAS = "orion_knowledge_aes_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val MAX_BYTES = 250 * 1024
        private const val MAX_DOCS = 20
    }
}
