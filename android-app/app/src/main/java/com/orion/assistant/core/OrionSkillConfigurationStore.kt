package com.orion.assistant.core

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class OrionSkillSetting(val skillId: String, val enabled: Boolean, val triggers: List<String>, val granted: Boolean)
data class OrionSkillAuditEntry(val timestampEpochMillis: Long, val skillId: String, val capability: String,
    val risk: String, val status: String, val durationMillis: Long, val argumentNames: List<String>)

/** Atomic, bounded settings, signed transfer and privacy-minimized audit for built-in skills only. */
class OrionSkillConfigurationStore(context: Context) {
    private val directory: File
    private val settings: AtomicFile
    private val audit: AtomicFile

    init {
        val data = File(context.applicationContext.filesDir, "data")
        require(data.exists() || data.mkdir())
        require(Files.isDirectory(data.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(data.toPath()))
        directory = File(data, "skills")
        require(directory.exists() || directory.mkdir())
        require(Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(directory.toPath()))
        val settingsFile = File(directory, "skill-settings.json")
        val auditFile = File(directory, "skill-audit.json")
        listOf(settingsFile, auditFile).forEach {
            require(!it.exists() || (Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(it.toPath())))
        }
        settings = AtomicFile(settingsFile)
        audit = AtomicFile(auditFile)
        synchronized(this) {
            if (!settingsFile.exists()) writeSettings(defaultSettings()) else readSettings()
            if (!auditFile.exists()) writeAudit(JSONArray()) else readAudit()
        }
    }

    @Synchronized fun all(): List<OrionSkillSetting> {
        val root = readSettings()
        val skills = root.getJSONObject("skills")
        val grants = root.getJSONObject("grants")
        return OrionBuiltinSkills.definitions().sortedBy { it.id }.map { base ->
            val item = skills.optJSONObject(base.id)
            OrionSkillSetting(base.id, item?.optBoolean("enabled", true) ?: true,
                item?.optJSONArray("triggers")?.asStrings() ?: base.triggers.toList(),
                grants.optBoolean(base.id, false))
        }
    }

    @Synchronized fun registry(): OrionSkillRegistry {
        val values = all().associateBy { it.skillId }
        return OrionSkillRegistry(OrionBuiltinSkills.definitions().map { base ->
            val value = values[base.id]
            base.copy(enabled = base.enabled && (value?.enabled ?: true),
                triggers = (value?.triggers ?: base.triggers.toList()).toSet())
        })
    }

    @Synchronized fun isGranted(skillId: String): Boolean {
        requireKnown(skillId)
        return readSettings().getJSONObject("grants").optBoolean(skillId, false)
    }

    @Synchronized fun setEnabled(skillId: String, enabled: Boolean) {
        requireKnown(skillId)
        val root = readSettings()
        val item = root.getJSONObject("skills").optJSONObject(skillId) ?: defaultSkill(skillId)
        item.put("enabled", enabled)
        root.getJSONObject("skills").put(skillId, item)
        writeSettings(root)
    }

    @Synchronized fun setTriggers(skillId: String, triggers: List<String>) {
        requireKnown(skillId)
        require(triggers.size in 1..24)
        val cleaned = triggers.map { it.trim().replace(Regex("\\s+"), " ") }
        require(cleaned.all { it.isNotBlank() && it.length <= 100 })
        require(cleaned.map { VoiceActivationPolicy.normalize(it) }.distinct().size == cleaned.size)
        val root = readSettings()
        val item = root.getJSONObject("skills").optJSONObject(skillId) ?: defaultSkill(skillId)
        item.put("triggers", JSONArray(cleaned))
        root.getJSONObject("skills").put(skillId, item)
        writeSettings(root)
    }

    @Synchronized fun grant(skillId: String) = setGrant(skillId, true)
    @Synchronized fun revoke(skillId: String) = setGrant(skillId, false)
    private fun setGrant(skillId: String, granted: Boolean) {
        requireKnown(skillId)
        val root = readSettings()
        root.getJSONObject("grants").put(skillId, granted)
        writeSettings(root)
    }

    @Synchronized fun record(skill: OrionSkillDefinition, status: String, duration: Long, arguments: Map<String, String>) {
        val events = readAudit()
        val names = arguments.keys.filter { it.matches(Regex("[a-z][a-z0-9_]{0,39}")) }.distinct().sorted()
        events.put(JSONObject().put("at", System.currentTimeMillis().coerceAtLeast(1L))
            .put("skill", skill.id).put("capability", skill.capability.name).put("risk", skill.risk.name)
            .put("status", status.take(40)).put("duration", duration.coerceIn(0L, 86_400_000L))
            .put("argumentNames", JSONArray(names)))
        while (events.length() > MAX_AUDIT_ROWS) events.remove(0)
        writeAudit(events)
    }

    @Synchronized fun history(limit: Int = 100): List<OrionSkillAuditEntry> {
        require(limit in 1..500)
        val events = readAudit()
        return (maxOf(0, events.length() - limit) until events.length()).map { index ->
            val item = events.getJSONObject(index)
            OrionSkillAuditEntry(item.getLong("at"), item.getString("skill"), item.getString("capability"),
                item.getString("risk"), item.getString("status"), item.getLong("duration"),
                item.getJSONArray("argumentNames").asStrings())
        }.reversed()
    }

    @Synchronized fun exportHistoryJsonl(limit: Int = 500): String =
        history(limit).joinToString("\\n", postfix = if (history(limit).isEmpty()) "" else "\\n") { event ->
            JSONObject().put("timestamp_ms", event.timestampEpochMillis).put("skill_id", event.skillId)
                .put("capability", event.capability).put("risk", event.risk).put("status", event.status)
                .put("duration_ms", event.durationMillis).put("argument_names", JSONArray(event.argumentNames)).toString()
        }

    @Synchronized fun exportSigned(passphrase: CharArray): String {
        require(passphrase.size in 12..256)
        val payload = canonical(readSettings()).toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        return JSONObject().put("format", "orion-skill-config").put("version", VERSION)
            .put("kdf", "PBKDF2-HMAC-SHA256").put("rounds", ROUNDS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("payload", Base64.encodeToString(payload, Base64.NO_WRAP))
            .put("signature", Base64.encodeToString(sign(passphrase, salt, payload), Base64.NO_WRAP)).toString()
    }

    @Synchronized fun importSigned(bundleText: String, passphrase: CharArray) {
        require(bundleText.length <= MAX_BUNDLE && passphrase.size in 12..256)
        val bundle = JSONObject(bundleText)
        require(bundle.keys().asSequence().toSet() == setOf("format", "version", "kdf", "rounds", "salt", "payload", "signature"))
        require(bundle.getString("format") == "orion-skill-config" && bundle.getInt("version") == VERSION &&
            bundle.getString("kdf") == "PBKDF2-HMAC-SHA256" && bundle.getInt("rounds") == ROUNDS)
        val salt = Base64.decode(bundle.getString("salt"), Base64.NO_WRAP)
        val payload = Base64.decode(bundle.getString("payload"), Base64.NO_WRAP)
        val signature = Base64.decode(bundle.getString("signature"), Base64.NO_WRAP)
        require(salt.size == 16 && payload.size <= MAX_SETTINGS && signature.size == 32)
        require(MessageDigest.isEqual(signature, sign(passphrase, salt, payload))) { "Signature invalide." }
        val parsed = JSONObject(payload.toString(Charsets.UTF_8))
        validate(parsed)
        require(canonical(parsed).toByteArray(Charsets.UTF_8).contentEquals(payload))
        writeSettings(parsed)
    }

    private fun sign(passphrase: CharArray, salt: ByteArray, payload: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, ROUNDS, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(payload) }
        } finally { key.fill(0) }
    }

    private fun defaultSettings() = JSONObject().put("version", VERSION).put("skills", JSONObject()).put("grants", JSONObject())
    private fun defaultSkill(id: String): JSONObject {
        val base = OrionBuiltinSkills.definitions().first { it.id == id }
        return JSONObject().put("enabled", true).put("triggers", JSONArray(base.triggers.toList().sorted()))
    }
    private fun requireKnown(id: String) { require(OrionBuiltinSkills.definitions().any { it.id == id }) }
    private fun readSettings(): JSONObject = JSONObject(readAtomic(settings, MAX_SETTINGS).also { validate(JSONObject(it)) })
    private fun validate(root: JSONObject) {
        require(root.keys().asSequence().toSet() == setOf("version", "skills", "grants") && root.getInt("version") == VERSION)
        val known = OrionBuiltinSkills.definitions().associateBy { it.id }
        val skills = root.getJSONObject("skills")
        val grants = root.getJSONObject("grants")
        require(skills.length() <= known.size && grants.length() <= known.size)
        val keys = skills.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            require(id in known)
            val item = skills.getJSONObject(id)
            require(item.keys().asSequence().toSet() == setOf("enabled", "triggers") && item.get("enabled") is Boolean)
            val triggers = item.getJSONArray("triggers").asStrings()
            require(triggers.size in 1..24 && triggers.all { it.isNotBlank() && it.length <= 100 })
            require(triggers.map { VoiceActivationPolicy.normalize(it) }.distinct().size == triggers.size)
        }
        val grantKeys = grants.keys()
        while (grantKeys.hasNext()) { val id = grantKeys.next(); require(id in known && grants.get(id) is Boolean) }
    }

    private fun canonical(root: JSONObject): String {
        val skills = root.getJSONObject("skills")
        val grants = root.getJSONObject("grants")
        val skillParts = skills.keys().asSequence().sorted().map { id ->
            val item = skills.getJSONObject(id)
            JSONObject().put("id", id).put("enabled", item.getBoolean("enabled"))
                .put("triggers", JSONArray(item.getJSONArray("triggers").asStrings())).toString()
        }.toList()
        val grantParts = grants.keys().asSequence().sorted().map { id ->
            JSONObject().put("id", id).put("granted", grants.getBoolean(id)).toString()
        }.toList()
        return """{"version":$VERSION,"skills":[${skillParts.joinToString(",")}],"grants":[${grantParts.joinToString(",")}]}"""
    }

    private fun writeSettings(root: JSONObject) {
        validate(root)
        val output = settings.startWrite()
        try { output.write(root.toString().toByteArray(Charsets.UTF_8)); settings.finishWrite(output) }
        catch (error: Exception) { settings.failWrite(output); throw error }
    }
    private fun readAudit() = JSONArray(readAtomic(audit, MAX_AUDIT))
    private fun writeAudit(events: JSONArray) {
        val output = audit.startWrite()
        try { output.write(events.toString().toByteArray(Charsets.UTF_8)); audit.finishWrite(output) }
        catch (error: Exception) { audit.failWrite(output); throw error }
    }
    private fun readAtomic(file: AtomicFile, max: Int): String = file.openRead().use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) { val n = input.read(buffer); if (n < 0) break; require(out.size() + n <= max); out.write(buffer, 0, n) }
        out.toByteArray().toString(Charsets.UTF_8)
    }
    private fun JSONArray.asStrings(): List<String> = (0 until length()).map { getString(it) }

    companion object {
        private const val VERSION = 1
        private const val ROUNDS = 310_000
        private const val MAX_SETTINGS = 128 * 1024
        private const val MAX_AUDIT = 512 * 1024
        private const val MAX_BUNDLE = 256 * 1024
        private const val MAX_AUDIT_ROWS = 5000
    }
}
