package com.orion.assistant

import com.orion.assistant.core.OrionWatchEntry
import com.orion.assistant.core.OrionWatchStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encrypted, app-private Watchtower persistence backed by the existing
 * Android Keystore AES-GCM preferences file. Corrupt data fails closed.
 */
private object AndroidOrionWatchStoreLock { val lock = Any() }

class AndroidEncryptedOrionWatchStore(
    private val preferences: AndroidEncryptedOrionPreferences,
    private val preferenceKey: String = "watchtower.entries.v1",
    private val maxEntries: Int = 200
) : OrionWatchStore {
    init {
        require(preferenceKey.isNotBlank() && preferenceKey.length <= 128)
        require(maxEntries in 1..1_000)
    }

    override fun findById(id: String): OrionWatchEntry? = synchronized(AndroidOrionWatchStoreLock.lock) {
        readEntries().firstOrNull { it.id == id }
    }

    override fun findByUrl(url: String): OrionWatchEntry? = synchronized(AndroidOrionWatchStoreLock.lock) {
        readEntries().firstOrNull { it.url == url }
    }

    override fun list(): List<OrionWatchEntry> = synchronized(AndroidOrionWatchStoreLock.lock) { readEntries() }

    override fun save(entry: OrionWatchEntry) = synchronized(AndroidOrionWatchStoreLock.lock) {
        val entries = readEntries().toMutableList()
        val index = entries.indexOfFirst { it.id == entry.id }
        if (index >= 0) {
            entries[index] = entry
        } else {
            require(entries.size < maxEntries) { "La liste de veille a atteint sa limite." }
            entries += entry
        }
        require(entries.map { it.url }.distinct().size == entries.size) {
            "Une veille existe déjà pour cette URL."
        }
        writeEntries(entries)
    }

    override fun remove(id: String): Boolean = synchronized(AndroidOrionWatchStoreLock.lock) {
        val entries = readEntries().toMutableList()
        val removed = entries.removeAll { it.id == id }
        if (removed) writeEntries(entries)
        return removed
    }

    private fun readEntries(): List<OrionWatchEntry> {
        val raw = preferences.getString(preferenceKey, "[]") ?: "[]"
        val array = JSONArray(raw)
        require(array.length() <= maxEntries) { "La liste de veille dépasse la limite autorisée." }
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            OrionWatchEntry(
                id = item.getString("id"),
                topic = item.getString("topic"),
                url = item.getString("url"),
                intervalMillis = item.getLong("intervalMillis"),
                createdAtMillis = item.getLong("createdAtMillis"),
                lastCheckedAtMillis = item.optLong("lastCheckedAtMillis").takeIf {
                    item.has("lastCheckedAtMillis") && !item.isNull("lastCheckedAtMillis")
                },
                lastContentHash = if (item.isNull("lastContentHash")) null else item.getString("lastContentHash"),
                lastTitle = if (item.isNull("lastTitle")) null else item.getString("lastTitle"),
                lastPreview = if (item.isNull("lastPreview")) null else item.getString("lastPreview")
            )
        }
    }

    private fun writeEntries(entries: List<OrionWatchEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("topic", entry.topic)
                    .put("url", entry.url)
                    .put("intervalMillis", entry.intervalMillis)
                    .put("createdAtMillis", entry.createdAtMillis)
                    .put("lastCheckedAtMillis", entry.lastCheckedAtMillis ?: JSONObject.NULL)
                    .put("lastContentHash", entry.lastContentHash ?: JSONObject.NULL)
                    .put("lastTitle", entry.lastTitle ?: JSONObject.NULL)
                    .put("lastPreview", entry.lastPreview ?: JSONObject.NULL)
            )
        }
        preferences.putString(preferenceKey, array.toString())
    }
}
