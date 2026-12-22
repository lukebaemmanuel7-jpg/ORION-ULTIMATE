package com.orion.assistant.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.orion.assistant.ReminderReceiver

/** Rappels locaux persistés et restaurés après redémarrage ou mise à jour. */
class ReminderScheduler(private val context: Context) {
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val vault = OrionDataVault(context.applicationContext)

    fun schedule(id: Int, title: String, delayMinutes: Long) {
        require(title.isNotBlank()) { "Le rappel doit avoir un titre." }
        require(delayMinutes in 1..525600) { "Délai invalide (1 minute à 365 jours)." }
        scheduleAt(id, title, System.currentTimeMillis() + delayMinutes * 60_000L, persist = true)
    }

    private fun scheduleAt(id: Int, title: String, triggerAt: Long, persist: Boolean) {
        require(id > 0 && title.isNotBlank()) { "Identifiant ou titre de rappel invalide." }
        val safeTitle = title.replace("|", " ").take(180)
        // Si le coffre est connecté, l'écriture portable doit réussir avant d'activer l'alarme.
        if (persist && vault.isConfigured()) vault.savePortableReminder(id, safeTitle, triggerAt)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_TITLE, safeTitle)
            putExtra(ReminderReceiver.EXTRA_ID, id)
        }
        val pending = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt.coerceAtLeast(System.currentTimeMillis() + 1000L), pending)
        if (persist) {
            val entries = readEntries().toMutableSet()
            entries.removeAll { it.substringBefore('|') == id.toString() }
            entries.add("$id|$safeTitle|$triggerAt")
            prefs.edit().putStringSet(KEY_ENTRIES, entries).apply()
        }
    }

    /** À appeler au démarrage Android : les alarmes perdues lors du reboot sont recréées. */
    fun restorePending() {
        pending().forEach { (id, title, triggerAt) ->
            if (triggerAt > System.currentTimeMillis()) {
                runCatching { scheduleAt(id, title, triggerAt, persist = false) }
            }
        }
    }

    /** Fusionne des rappels portables sans remplacer les identifiants déjà utilisés. */
    fun importPortable(entries: List<Triple<Int, String, Long>>): Pair<Int, Int> {
        val current = pendingLocalOnly()
        val used = current.map { it.first }.toMutableSet()
        val signatures = current.map { it.second to it.third }.toMutableSet()
        var nextId = (used.maxOrNull() ?: 1000) + 1
        var imported = 0
        var skipped = 0
        entries.sortedBy { it.third }.forEach { (oldId, title, triggerAt) ->
            if (title.isBlank() || triggerAt <= System.currentTimeMillis() || (title to triggerAt) in signatures) {
                skipped++
            } else {
                val chosenId = oldId.takeIf { it > 0 && it !in used } ?: run {
                    while (nextId <= 0 || nextId in used) nextId++
                    nextId++
                    nextId - 1
                }
                runCatching { scheduleAt(chosenId, title, triggerAt, persist = true) }
                    .onSuccess { used.add(chosenId); signatures.add(title to triggerAt); imported++ }
                    .onFailure { skipped++ }
            }
        }
        return imported to skipped
    }

    private fun pendingLocalOnly(): List<Triple<Int, String, Long>> = readEntries().mapNotNull { row ->
        val parts = row.split('|', limit = 3)
        if (parts.size != 3) null else runCatching {
            Triple(parts[0].toInt(), parts[1], parts[2].toLong())
        }.getOrNull()
    }.filter { it.first > 0 && it.third > System.currentTimeMillis() }

    fun pending(): List<Triple<Int, String, Long>> {
        val local = readEntries().mapNotNull { row ->
            val parts = row.split('|', limit = 3)
            if (parts.size != 3) null else runCatching {
                Triple(parts[0].toInt(), parts[1], parts[2].toLong())
            }.getOrNull()
        }.filter { it.first > 0 && it.third > System.currentTimeMillis() }
        val portable = vault.readActivePortableReminders()
        return (local + portable).distinctBy { it.first }.sortedBy { it.third }
    }

    /** Synchronise les rappels locaux existants vers ORION_DATA sans les supprimer. */
    fun syncPendingToVault(): Int {
        if (!vault.isConfigured()) return 0
        var synced = 0
        pending().forEach { (id, title, triggerAt) ->
            if (triggerAt > System.currentTimeMillis()) {
                vault.savePortableReminder(id, title, triggerAt)
                synced++
            }
        }
        return synced
    }

    fun cancel(id: Int) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
        removePersisted(context, id)
    }

    private fun readEntries(): Set<String> = prefs.getStringSet(KEY_ENTRIES, emptySet())?.toSet() ?: emptySet()

    companion object {
        private const val PREFS = "orion_reminders"
        private const val KEY_ENTRIES = "entries"

        fun removePersisted(context: Context, id: Int) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val remaining = prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty()
                .filterNot { it.substringBefore('|') == id.toString() }.toSet()
            prefs.edit().putStringSet(KEY_ENTRIES, remaining).apply()
            runCatching { OrionDataVault(context.applicationContext).deletePortableReminder(id) }
        }
    }
}
