package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class OrionSkillAuditEntry(
    val timestampEpochMillis: Long,
    val skillId: String,
    val capability: String,
    val risk: String,
    val status: String,
    val durationMillis: Long,
    val argumentNames: List<String>
)

/** Local skill editor, explicit per-skill grants, signed passphrase bundles and bounded audit. */
class OrionSkillSettingsStore(context: Context) {
    private val directory: File
    private val config: AtomicFile
    private val audit: AtomicFile

    init {
        val data = File(context.applicationContext.filesDir, "data")
        require(data.exists() || data.mkdir())
        require(Files.isDirectory(data.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(data.toPath()))
        directory = File(data, "skills")
        require(directory.exists() || directory.mkdir())
        require(Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(directory.toPath()))
        val configFile = File(directory, "skill-settings.json")
        val auditFile = File(directory, "skill-audit.json")
        listOf(configFile, auditFile).forEach {
            require(!it.exists() || (Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(it.toPath())))
        }
        config = AtomicFile(configFile)
        audit = AtomicFile(auditFile)
        if (!config.baseFile.exists()) writeConfig(JSONObject().put("version", VERSION).put("skills", JSONObject()).put("grants", JSONObject()))
        readConfig()
        if (!audit.baseFile.exists()) writeAudit(JSONArray())
        readAudit()
    }

    @Synchronized fun settings(): JSONObject = JSONObject(readConfig().toString())

    @Synchronized fun isGranted(skillId: String): Boolean = readConfig().getJSONObject("grants").optBoolean(skillId, false)

    @Synchronized fun grant(skillId: String) = mutateGrant(skillId, true)
    @Synchronized fun revoke(skillId: String) = mutateGrant(skillId, false)

    private fun mutateGrant(skillId: String, granted: Boolean) {
        require(skillId in builtinIds())
        val root = readConfig()
        root.getJSONObject("grants").put(skillId, granted)
        writeConfig(root)
    }

    @Synchronized fun setEnabled(skillId: String, enabled: Boolean) {
        val base = builtinDefinitions().firstOrNull { it.id == skillId } ?: error("Unknown skill")
        val root = readConfig()
        val item = root.getJSONObject("skills").optJSONObject(skillId)
            ?: JSONObject().put("triggers", JSONArray(base.triggers.toList()))
        item.put("enabled", enabled)
        root.getJSONObject("skills").put(skillId, item)
        writeConfig(root)
    }

    @Synchronized fun setTriggers(skillId: String, triggers: List<String>) {
        val base = builtinDefinitions().firstOrNull { it.id == skillId } ?: error("Unknown skill")
        require(triggers.isNotEmpty() && triggers.size <= 24)
        val cleaned = triggers.map { it.trim().replace(Regex("\\s+"), " ") }
        require(cleaned.all { it.isNotBlank() && it.length <= 100 })
        require(cleaned.map { VoiceActivationPolicy.normalize(it) }.distinct().size == cleaned.size)
        val root = readConfig()
        val item = root.getJSONObject("skills").optJSONObject(skillId)
            ?: JSONObject().put("enabled", true)
        item.put("triggers", JSONArray(cleaned))
        root.getJSONObject("skills").put(skillId, item)
        writeConfig(root)
    }

    @Synchronized fun buildRegistry(): OrionSkillRegistry {
        val root = readConfig()
        val configured = root.getJSONObject("skills")
        return OrionSkillRegistry(builtinDefinitions().map { base ->
            val item = configured.optJSONObject(base.id)
            val triggers = item?.optJSONArray("triggers")?.let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            } ?: base.triggers
            base.copy(enabled = (item?.optBoolean("enabled", true) ?: true) && base.enabled, triggers = triggers)
        })
    }

    @Synchronized fun record(skill: OrionSkillDefinition, status: String, durationMillis: Long, argumentNames: Set<String>) {
        val rows = readAudit()
        rows.put(JSONObject().apply {
            put("at", System.currentTimeMillis())
            put("skill", skill.id)
            put("capability", skill.capability.name)
            put("risk", skill.risk.name)
            put("status", status.take(32))
            put("duration", durationMillis.coerceIn(0L, 86_400_000L))
            put("argumentNames", JSONArray(argumentNames.filter { it.matches(Regex("[a-z][a-z0-9_]{0,39}")) }.sorted()))
        })
        while (rows.length() > MAX_AUDIT_ROWS) rows.remove(0)
        val cutoff = System.currentTimeMillis() - RETENTION_MILLIS
        val kept = JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (row.optLong("at") >= cutoff) kept.put(row)
        }
        writeAudit(kept)
    }

    @Synchronized fun history(limit: Int = 100): List<OrionSkillAuditEntry> {
        require(limit in 1..500)
        val rows = readAudit()
        return (0 until rows.length()).map { rows.getJSONObject(it) }.takeLast(limit).asReversed().map { row ->
            val names = row.optJSONArray("argumentNames") ?: JSONArray()
            OrionSkillAuditEntry(
                row.getLong("at"), row.getString("skill"), row.getString("capability"),
                row.getString("risk"), row.getString("status"), row.getLong("duration"),
                (0 until names.length()).map { names.getString(it) }
            )
        }
    }

    @Synchronized fun exportHistoryJsonl(limit: Int = 500): String =
        history(limit).joinToString("\n") { entry ->
            JSONObject().put("at", entry.timestampEpochMillis).put("skill", entry.skillId)
                .put("capability", entry.capability).put("risk", entry.risk).put("status", entry.status)
                .put("duration", entry.durationMillis).put("argumentNames", JSONArray(entry.argumentNames)).toString()
        }.let { if (it.isEmpty()) it else "$it\n" }

    @Synchronized fun exportSigned(passphrase: CharArray): String {
        require(passphrase.size in 12..256)
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val payload = canonical(readConfig()).toByteArray(Charsets.UTF_8)
        val signature = sign(passphrase, salt, payload)
        return JSONObject().put("format", "orion-skill-config").put("version", VERSION)
            .put("kdf", "PBKDF2-HMAC-SHA256").put("rounds", PBKDF2_ROUNDS)
            .put("salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            .put("payload", android.util.Base64.encodeToString(payload, android.util.Base64.NO_WRAP))
            .put("signature", android.util.Base64.encodeToString(signature, android.util.Base64.NO_WRAP)).toString()
    }

    @Synchronized fun importSigned(bundleText: String, passphrase: CharArray) {
        require(bundleText.length <= 256 * 1024 && passphrase.size in 12..256)
        val envelope = JSONObject(bundleText)
        require(envelope.keys().asSequence().toSet() == setOf("format", "version", "kdf", "rounds", "salt", "payload", "signature"))
        require(envelope.getString("format") == "orion-skill-config" && envelope.getInt("version") == VERSION)
        require(envelope.getString("kdf") == "PBKDF2-HMAC-SHA256" && envelope.getInt("rounds") == PBKDF2_ROUNDS)
        val salt = android.util.Base64.decode(envelope.getString("salt"), android.util.Base64.DEFAULT)
        val payload = android.util.Base64.decode(envelope.getString("payload"), android.util.Base64.DEFAULT)
        val signature = android.util.Base64.decode(envelope.getString("signature"), android.util.Base64.DEFAULT)
        require(salt.size == 16 && payload.size <= MAX_CONFIG_BYTES && signature.size == 32)
        val expected = sign(passphrase, salt, payload)
        require(MessageDigest.isEqual(expected, signature)) { "Signature verification failed" }
        val imported = JSONObject(payload.toString(Charsets.UTF_8))
        validate(imported)
        require(canonical(imported).toByteArray(Charsets.UTF_8).contentEquals(payload)) { "Non-canonical configuration payload" }
        writeConfig(imported)
    }

    private fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ROUNDS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun sign(passphrase: CharArray, salt: ByteArray, payload: ByteArray): ByteArray {
        val key = derive(passphrase, salt)
        return try {
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, "HmacSHA256")); doFinal(payload)
            }
        } finally { key.fill(0); passphrase.fill('\\u0000') }
    }

    private fun builtinDefinitions() = OrionBuiltinSkills.definitions()
    private fun builtinIds() = builtinDefinitions().map { it.id }.toSet()

    private fun validate(root: JSONObject) {
        require(root.keys().asSequence().toSet() == setOf("version", "skills", "grants"))
        require(root.getInt("version") == VERSION)
        val skills = root.getJSONObject("skills")
        val grants = root.getJSONObject("grants")
        require(skills.length() <= builtinIds().size && grants.length() <= builtinIds().size)
        val keys = skills.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val base = builtinDefinitions().firstOrNull { it.id == id } ?: error("Unknown skill")
            val item = skills.getJSONObject(id)
            require(item.keys().asSequence().toSet() == setOf("enabled", "triggers"))
            require(item.has("enabled") && item.get("enabled") is Boolean)
            val triggers = item.getJSONArray("triggers")
            require(triggers.length() in 1..24)
            val normalized = mutableSetOf<String>()
            for (i in 0 until triggers.length()) {
                val trigger = triggers.getString(i).trim().replace(Regex("\\s+"), " ")
                require(trigger.isNotBlank() && trigger.length <= 100)
                require(normalized.add(VoiceActivationPolicy.normalize(trigger)))
            }
            require(base.capability in OrionSkillCapability.entries)
        }
        val grantKeys = grants.keys()
        while (grantKeys.hasNext()) {
            val id = grantKeys.next()
            require(id in builtinIds() && grants.get(id) is Boolean)
        }
    }

    /** Same canonical JSON as Termux so signed skill bundles transfer between platforms. */
    private fun canonical(root: JSONObject): String {
        val skills = root.getJSONObject("skills")
        val grants = root.getJSONObject("grants")
        val grantJson = grants.keys().asSequence().sorted().joinToString(",") { id ->
            JSONObject.quote(id) + ":" + grants.getBoolean(id).toString()
        }
        val skillJson = skills.keys().asSequence().sorted().joinToString(",") { id ->
            val item = skills.getJSONObject(id)
            val triggers = item.getJSONArray("triggers")
            val triggerJson = (0 until triggers.length()).joinToString(",") { index ->
                JSONObject.quote(triggers.getString(index))
            }
            JSONObject.quote(id) + ":{\"enabled\":" + item.getBoolean("enabled").toString() +
                ",\"triggers\":[" + triggerJson + "]}"
        }
        return "{\"grants\":{$grantJson},\"skills\":{$skillJson},\"version\":$VERSION}"
    }

    private fun readConfig(): JSONObject {
        val file = config.baseFile
        require(!file.exists() || (Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file.toPath())))
        return JSONObject(readBounded(config, MAX_CONFIG_BYTES)).also(::validate)
    }

    private fun writeConfig(root: JSONObject) {
        validate(root)
        val bytes = canonical(root).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_CONFIG_BYTES)
        writeAtomic(config, bytes)
    }

    private fun readAudit(): JSONArray {
        val file = audit.baseFile
        require(!file.exists() || (Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file.toPath())))
        val rows = JSONArray(readBounded(audit, MAX_AUDIT_BYTES))
        require(rows.length() <= MAX_AUDIT_ROWS)
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            require(row.keys().asSequence().toSet() == setOf("at", "skill", "capability", "risk", "status", "duration", "argumentNames"))
            require(row.getLong("at") > 0L && row.getString("skill") in builtinIds())
            require(row.getString("capability") in OrionSkillCapability.entries.map { it.name })
            require(row.getString("risk") in OrionSkillRisk.entries.map { it.name })
            require(row.getString("status") in setOf("completed", "failed", "rejected", "confirmation_required", "cancelled", "expired"))
            require(row.getLong("duration") in 0L..86_400_000L)
            val names = row.getJSONArray("argumentNames")
            require(names.length() <= 16)
            for (nameIndex in 0 until names.length()) {
                require(names.getString(nameIndex).matches(Regex("[a-z][a-z0-9_]{0,39}")))
            }
        }
        return rows
    }

    private fun writeAudit(rows: JSONArray) = writeAtomic(audit, rows.toString().toByteArray(Charsets.UTF_8))

    private fun readBounded(file: AtomicFile, maximumBytes: Int): String {
        val output = java.io.ByteArrayOutputStream()
        file.openRead().use { input ->
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= maximumBytes) { "Fichier de compétences trop volumineux." }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun writeAtomic(file: AtomicFile, bytes: ByteArray) {
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    companion object {
        private const val VERSION = 1
        private const val PBKDF2_ROUNDS = 310_000
        private const val MAX_CONFIG_BYTES = 128 * 1024
        private const val MAX_AUDIT_BYTES = 2 * 1024 * 1024
        private const val MAX_AUDIT_ROWS = 5000
        private const val RETENTION_MILLIS = 180L * 24 * 60 * 60 * 1000
    }
}
