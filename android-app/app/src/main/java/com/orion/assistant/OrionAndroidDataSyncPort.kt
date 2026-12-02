package com.orion.assistant

import android.content.Context
import com.orion.assistant.core.OrionFileDataStore
import com.orion.assistant.core.OrionFileDataSnapshot
import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionMemoryJournalCodec
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Connects the signed/encrypted sync coordinator to ORION's existing DATA
 * repositories. Installation secrets, API keys and Android Keystore keys are
 * intentionally excluded from the portable snapshot.
 */
class OrionAndroidDataSyncPort(
    context: Context,
    private val dataStore: OrionFileDataStore,
    private val structuredMemory: AndroidEncryptedOrionMemoryRepository
) : OrionSyncDataPort {
    private val prefs = context.applicationContext.getSharedPreferences("orion_sync_applied_batches", Context.MODE_PRIVATE)

    override fun createOutboundBatch(peerDeviceId: String): OrionSyncDataBatch? {
        require(peerDeviceId.isNotBlank())
        val portable = dataStore.snapshotForSync()
        val facts = structuredMemory.snapshot()
        require(facts.size <= 10_000)
        val factsText = OrionMemoryJournalCodec.encode(facts)
        require(factsText.toByteArray(Charsets.UTF_8).size <= 500_000)
        val json = JSONObject()
            .put("schema_version", 1)
            .put("memory_facts_tsv", factsText)
            .put("portable_memory", encodeItems(portable.memory))
            .put("knowledge", encodeItems(portable.knowledge))
            .put("conversation_history", JSONArray().apply {
                portable.conversationHistory.forEach { put(it) }
            })
        val payload = canonicalJson(json).toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return OrionSyncDataBatch("android-$digest", payload)
    }

    override fun applyIncomingBatch(peerDeviceId: String, batchId: String, jsonPayload: ByteArray): Boolean {
        if (peerDeviceId.isBlank() || batchId.isBlank() || jsonPayload.isEmpty() || jsonPayload.size > 700_000) return false
        val applied = prefs.getStringSet(KEY_APPLIED, emptySet()).orEmpty()
        val ledgerId = peerDeviceId + "|" + batchId
        if (ledgerId in applied) return true
        return runCatching {
            val json = JSONObject(String(jsonPayload, Charsets.UTF_8))
            require(json.optInt("schema_version") == 1)
            val factsText = json.getString("memory_facts_tsv")
            require(factsText.length <= 500_000)
            val facts = OrionMemoryJournalCodec.decode(factsText)
            require(facts.size <= 10_000)
            val portableMemory = decodeItems(json.getJSONArray("portable_memory"), 10_000)
            val knowledge = decodeItems(json.getJSONArray("knowledge"), 10_000)
            val historyArray = json.getJSONArray("conversation_history")
            require(historyArray.length() <= 200)
            val history = buildList {
                for (i in 0 until historyArray.length()) {
                    val entry = historyArray.getString(i)
                    require(entry.isNotBlank() && entry.length <= 2_000)
                    add(entry)
                }
            }

            // Each repository merge is idempotent. If the second store fails,
            // retrying the same signed batch safely re-applies the first merge.
            require(structuredMemory.mergeSnapshot(facts))
            require(dataStore.mergeSyncSnapshot(
                OrionFileDataSnapshot(portableMemory, knowledge, history)
            ))
            val updated = (applied.toList() + ledgerId).distinct().takeLast(MAX_LEDGER_ENTRIES).toSet()
            prefs.edit().putStringSet(KEY_APPLIED, updated).commit()
        }.getOrDefault(false)
    }

    private fun canonicalJson(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            JSONObject.quote(key) + ":" + canonicalJson(value.get(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { index ->
            canonicalJson(value.get(index))
        }
        is String -> JSONObject.quote(value)
        is Number, is Boolean -> value.toString()
        JSONObject.NULL -> "null"
        null -> "null"
        else -> error("Type JSON non autorisé.")
    }

    private fun encodeItems(items: List<OrionKnowledgeItem>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("title", item.title).put("content", item.content)
                .put("source", item.source ?: JSONObject.NULL))
        }
    }

    private fun decodeItems(array: JSONArray, limit: Int): List<OrionKnowledgeItem> {
        require(array.length() <= limit)
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val title = item.getString("title")
                val content = item.getString("content")
                val source = if (item.isNull("source")) null else item.getString("source")
                require(title.isNotBlank() && title.length <= 500)
                require(content.isNotBlank() && content.length <= 20_000)
                require((source?.length ?: 0) <= 2_000)
                add(OrionKnowledgeItem(title, content, source))
            }
        }
    }

    companion object {
        private const val KEY_APPLIED = "batch_ids"
        private const val MAX_LEDGER_ENTRIES = 5_000
    }
}
