package com.orion.assistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

data class OrionReminder(val id: Int, val title: String, val triggerAtEpochMillis: Long)

/** One-shot local reminders persisted in the existing Android-Keystore encrypted preferences. */
class OrionReminderScheduler(context: Context) {
    private val app = context.applicationContext
    private val preferences = AndroidEncryptedOrionPreferences(
        File(app.filesDir, "data/preferences/settings.enc")
    )

    fun schedule(title: String, delayMinutes: Long): OrionReminder {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= 180)
        require(delayMinutes in 1L..525_600L)
        synchronized(LOCK) {
            val current = readReminders()
            var id: Int
            do {
                id = SecureRandom().nextInt(Int.MAX_VALUE - 1) + 1
            } while (current.any { it.id == id })
            val trigger = Math.addExact(System.currentTimeMillis(), Math.multiplyExact(delayMinutes, 60_000L))
            val reminder = OrionReminder(id, cleanTitle, trigger)
            persist(current + reminder)
            try {
                scheduleAlarm(reminder)
            } catch (error: Exception) {
                // Never leave a durable reminder that has no corresponding alarm.
                persist(current)
                throw error
            }
            return reminder
        }
    }

    fun pending(): List<OrionReminder> = synchronized(LOCK) {
        readReminders().sortedBy { it.triggerAtEpochMillis }
    }

    fun cancel(id: Int): Boolean = synchronized(LOCK) {
        if (id <= 0) return@synchronized false
        val existing = readReminders()
        if (existing.none { it.id == id }) return@synchronized false
        val intent = Intent(app, OrionReminderReceiver::class.java)
        // Remove the authenticated record first. If a previously queued alarm
        // races with cancellation, the receiver will see no record and suppress it.
        persist(existing.filterNot { it.id == id })
        val pending = PendingIntent.getBroadcast(
            app, id, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
        true
    }

    /** Restore alarms lost during reboot or package replacement. */
    fun restorePending() = synchronized(LOCK) {
        readReminders().forEach { reminder ->
            runCatching { scheduleAlarm(reminder) }
        }
    }

    internal fun consume(id: Int): Boolean = synchronized(LOCK) {
        if (id <= 0) return@synchronized false
        val existing = readReminders()
        if (existing.none { it.id == id }) return@synchronized false
        persist(existing.filterNot { it.id == id })
        true
    }

    private fun scheduleAlarm(reminder: OrionReminder) {
        val intent = Intent(app, OrionReminderReceiver::class.java).apply {
            putExtra(OrionReminderReceiver.EXTRA_ID, reminder.id)
            putExtra(OrionReminderReceiver.EXTRA_TITLE, reminder.title)
        }
        val pending = PendingIntent.getBroadcast(
            app, reminder.id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            reminder.triggerAtEpochMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L),
            pending
        )
    }

    private fun readReminders(): List<OrionReminder> {
        val raw = preferences.getString(KEY_REMINDERS) ?: return emptyList()
        val json = JSONArray(raw)
        require(json.length() <= MAX_REMINDERS) { "Trop de rappels enregistrés." }
        return (0 until json.length()).map { index ->
            val row = json.getJSONObject(index)
            val id = row.getInt("id")
            val title = row.getString("title")
            val trigger = row.getLong("triggerAt")
            require(id > 0 && title.isNotBlank() && title.length <= 180 && trigger > 0)
            OrionReminder(id, title, trigger)
        }.distinctBy { it.id }.also {
            require(it.size == json.length()) { "Identifiants de rappels dupliqués." }
        }
    }

    private fun persist(reminders: List<OrionReminder>) {
        require(reminders.size <= MAX_REMINDERS)
        val json = JSONArray()
        reminders.sortedBy { it.triggerAtEpochMillis }.forEach { reminder ->
            json.put(JSONObject()
                .put("id", reminder.id)
                .put("title", reminder.title)
                .put("triggerAt", reminder.triggerAtEpochMillis))
        }
        preferences.putString(KEY_REMINDERS, json.toString())
    }

    companion object {
        private val LOCK = Any()
        private const val KEY_REMINDERS = "android.reminders.v1"
        private const val MAX_REMINDERS = 128
    }
}
