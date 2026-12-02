package com.orion.assistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Local one-shot reminders; no background microphone or recurring polling. */
class OrionReminderScheduler(private val context: Context) {
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun schedule(id: Int, title: String, delayMinutes: Long) {
        require(id > 0 && title.isNotBlank()) { "Identifiant et titre obligatoires." }
        require(delayMinutes in 1..525_600) { "Délai autorisé : 1 minute à 365 jours." }
        val safeTitle = title.replace('|', ' ').take(180)
        val triggerAt = System.currentTimeMillis() + delayMinutes * 60_000L
        scheduleAt(id, safeTitle, triggerAt)
        val entries = prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty().toMutableSet()
        entries.removeAll { it.substringBefore('|') == id.toString() }
        entries += "$id|$safeTitle|$triggerAt"
        prefs.edit().putStringSet(KEY_ENTRIES, entries).apply()
    }

    fun pending(): List<Triple<Int, String, Long>> =
        prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty().mapNotNull { row ->
            val parts = row.split('|', limit = 3)
            if (parts.size != 3) null else runCatching {
                Triple(parts[0].toInt(), parts[1], parts[2].toLong())
            }.getOrNull()
        }.filter { it.first > 0 && it.third > System.currentTimeMillis() }.sortedBy { it.third }

    fun cancel(id: Int) {
        val intent = Intent(context, OrionReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
        removePersisted(context, id)
    }

    fun restorePending() {
        val now = System.currentTimeMillis()
        val valid = mutableSetOf<String>()
        prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty().forEach { row ->
            val parts = row.split('|', limit = 3)
            if (parts.size != 3) return@forEach
            val id = parts[0].toIntOrNull() ?: return@forEach
            val title = parts[1].take(180)
            val trigger = parts[2].toLongOrNull() ?: return@forEach
            if (id > 0 && title.isNotBlank() && trigger > now) {
                scheduleAt(id, title, trigger)
                valid += "$id|$title|$trigger"
            }
        }
        prefs.edit().putStringSet(KEY_ENTRIES, valid).apply()
    }

    private fun scheduleAt(id: Int, title: String, triggerAt: Long) {
        val intent = Intent(context, OrionReminderReceiver::class.java)
            .putExtra(EXTRA_TITLE, title).putExtra(EXTRA_ID, id)
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, triggerAt.coerceAtLeast(System.currentTimeMillis() + 1_000L), pending
        )
    }

    companion object {
        private const val PREFS = "orion_reminders"
        private const val KEY_ENTRIES = "entries"
        const val EXTRA_TITLE = "orion.reminder.title"
        const val EXTRA_ID = "orion.reminder.id"
        fun removePersisted(context: Context, id: Int) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val remaining = prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty()
                .filterNot { it.substringBefore('|') == id.toString() }.toSet()
            prefs.edit().putStringSet(KEY_ENTRIES, remaining).apply()
        }
    }
}
