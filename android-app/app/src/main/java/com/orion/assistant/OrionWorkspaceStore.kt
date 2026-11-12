package com.orion.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class OrionWorkspaceStore(context: Context) {
    data class Entry(val id: Long, val category: String, val title: String, val body: String)
    private val prefs = context.applicationContext.getSharedPreferences("orion_workspace", Context.MODE_PRIVATE)
    private fun read(): JSONArray = runCatching { JSONArray(prefs.getString("entries", "[]") ?: "[]") }.getOrElse { JSONArray() }
    @Synchronized fun list(category: String): List<Entry> {
        val a = read(); val out = mutableListOf<Entry>()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("category") == category) out += Entry(o.optLong("id"), category, o.optString("title"), o.optString("body")) }
        return out.reversed()
    }
    @Synchronized fun add(category: String, title: String, body: String): Boolean {
        val t = title.trim().take(100); val b = body.trim().take(5000); if (t.isBlank() || b.isBlank()) return false
        val a = read(); a.put(JSONObject().put("id", System.currentTimeMillis()).put("category", category.take(40)).put("title", t).put("body", b).put("createdAt", System.currentTimeMillis()))
        return prefs.edit().putString("entries", a.toString()).commit()
    }
    @Synchronized fun delete(id: Long): Boolean {
        val a = read(); val b = JSONArray()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optLong("id") != id) b.put(o) }
        return prefs.edit().putString("entries", b.toString()).commit()
    }
    fun exportJson(): String = JSONObject().put("format", "ORION_WORKSPACE_V1").put("exportedAt", System.currentTimeMillis()).put("entries", read()).toString(2)
}
