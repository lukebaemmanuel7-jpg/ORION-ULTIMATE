package com.orion.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.os.Build
import com.orion.assistant.core.OrionAutomationCondition
import com.orion.assistant.core.OrionAutomationRule
import com.orion.assistant.core.OrionConditionOperator
import com.orion.assistant.core.OrionRecurrence
import com.orion.assistant.core.OrionRecurrenceUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent event-driven recurring automation. Actions are deliberately
 * notification-only until a separately permissioned action executor is installed.
 */
class OrionAutomationScheduler(context: Context) {
    private val app = context.applicationContext
    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun put(rule: OrionAutomationRule, title: String) {
        require(title.isNotBlank() && title.length <= 180)
        val row = encode(rule, title)
        val all = prefs.getStringSet(KEY_RULES, emptySet()).orEmpty().toMutableSet()
        all.removeAll { runCatching { JSONObject(it).optString("id") == rule.id }.getOrDefault(false) }
        all += row
        prefs.edit().putStringSet(KEY_RULES, all).apply()
        val next = if (rule.enabled) rule.recurrence.nextAfter(System.currentTimeMillis()) else null
        if (next == null) cancelAlarm(rule.id) else schedule(rule.id, next)
    }

    @Synchronized
    fun updateSignal(key: String, value: String) {
        require(key.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && value.length <= 256)
        val signals = readSignals().apply { put(key, value) }
        prefs.edit().putString(KEY_SIGNALS, signals.toString()).apply()
        // A newly satisfied condition may trigger an already-due rule immediately.
        allRules().forEach { (rule, _) -> evaluate(rule.id, notify = true) }
    }

    @Synchronized
    fun cancel(id: String) {
        cancelAlarm(id)
        prefs.edit().putStringSet(KEY_RULES,
            allRows().filterNot { runCatching { JSONObject(it).optString("id") == id }.getOrDefault(false) }.toSet()
        ).apply()
    }

    @Synchronized
    fun onAlarm(id: String) {
        refreshSystemSignals()
        evaluate(id, notify = true)
        val rule = allRules().firstOrNull { it.first.id == id }?.first ?: return
        if (!rule.enabled) { cancelAlarm(id); return }
        schedule(id, rule.recurrence.nextAfter(System.currentTimeMillis()))
    }

    fun list(): List<Pair<OrionAutomationRule, String>> = allRules()

    @Synchronized
    fun restorePending() {
        refreshSystemSignals()
        val now = System.currentTimeMillis()
        allRules().forEach { (rule, _) ->
            val next = if (rule.enabled) rule.recurrence.nextAfter(now) else null
            if (next == null) cancelAlarm(rule.id) else schedule(rule.id, next)
        }
    }

    private fun evaluate(id: String, notify: Boolean) {
        val pair = allRules().firstOrNull { it.first.id == id } ?: return
        val (rule, title) = pair
        val now = System.currentTimeMillis()
        val signals = readSignals().let { map -> buildMap { for (i in 0 until map.length()) {
            val key = map.names()?.optString(i) ?: continue
            put(key, map.optString(key))
        } } }
        val decision = rule.evaluate(now, signals)
        val lastFired = prefs.getLong("$KEY_FIRED$id", -1L)
        val due = decision.occurrenceEpochMillis
        if (notify && decision.shouldRun && due != null && due > lastFired) {
            if (postNotification(id, title)) prefs.edit().putLong("$KEY_FIRED$id", due).apply()
        }
    }

    private fun cancelAlarm(id: String) {
        val intent = Intent(app, OrionAutomationReceiver::class.java).putExtra(EXTRA_RULE_ID, id)
        val pending = PendingIntent.getBroadcast(app, requestCode(id), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) {
            (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
    }

    private fun schedule(id: String, next: Long?) {
        if (next == null) return
        val intent = Intent(app, OrionAutomationReceiver::class.java).putExtra(EXTRA_RULE_ID, id)
        val pending = PendingIntent.getBroadcast(app, requestCode(id), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, next.coerceAtLeast(System.currentTimeMillis() + 1_000L), pending
        )
    }

    private fun refreshSystemSignals() {
        val signals = readSignals()
        val battery = app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (percent in 0..100) signals.put("battery.percent", percent.toString())
        val batteryState = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = batteryState?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        signals.put("charging", (plugged != 0).toString())
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val active = connectivity?.activeNetwork
        val online = active != null && connectivity.getNetworkCapabilities(active)?.let {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } == true
        signals.put("network.online", online.toString())
        prefs.edit().putString(KEY_SIGNALS, signals.toString()).apply()
        allRules().forEach { (rule, _) -> evaluate(rule.id, notify = true) }
    }

    private fun postNotification(id: String, title: String): Boolean {
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Automatisations ORION", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, CHANNEL) else Notification.Builder(app)
        manager.notify(requestCode(id), builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ORION — Automatisation").setContentText(title).setAutoCancel(true).build())
        return true
    }

    private fun allRows() = prefs.getStringSet(KEY_RULES, emptySet()).orEmpty().toList()
    private fun readSignals() = runCatching { JSONObject(prefs.getString(KEY_SIGNALS, "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun allRules(): List<Pair<OrionAutomationRule, String>> = allRows().mapNotNull { row ->
        runCatching {
            val json = JSONObject(row)
            val recurrence = json.getJSONObject("recurrence")
            val conditions = json.getJSONArray("conditions")
            val parsedConditions = buildList {
                for (i in 0 until conditions.length()) {
                    val c = conditions.getJSONObject(i)
                    add(OrionAutomationCondition(c.getString("key"),
                        OrionConditionOperator.valueOf(c.getString("operator")),
                        if (c.isNull("expected")) null else c.getString("expected")))
                }
            }
            OrionAutomationRule(json.getString("id"), OrionRecurrence(
                recurrence.getInt("every"), OrionRecurrenceUnit.valueOf(recurrence.getString("unit")),
                recurrence.getLong("starts"), if (recurrence.isNull("ends")) null else recurrence.getLong("ends")
            ), parsedConditions, json.optBoolean("enabled", true)) to json.getString("title")
        }.getOrNull()
    }

    private fun encode(rule: OrionAutomationRule, title: String): String {
        val conditions = JSONArray()
        rule.conditions.forEach { c -> conditions.put(JSONObject()
            .put("key", c.key).put("operator", c.operator.name)
            .put("expected", c.expected ?: JSONObject.NULL)) }
        val recurrence = JSONObject().put("every", rule.recurrence.every)
            .put("unit", rule.recurrence.unit.name).put("starts", rule.recurrence.startsAtEpochMillis)
            .put("ends", rule.recurrence.endsAtEpochMillis ?: JSONObject.NULL)
        return JSONObject().put("id", rule.id).put("title", title)
            .put("enabled", rule.enabled).put("recurrence", recurrence)
            .put("conditions", conditions).toString()
    }

    private fun requestCode(id: String) = 10_000 + (id.hashCode() and 0x3fffffff)
    companion object {
        private const val PREFS = "orion_automation_rules"
        private const val KEY_RULES = "rules"
        private const val KEY_SIGNALS = "signals"
        private const val KEY_FIRED = "fired_"
        private const val CHANNEL = "orion_automation"
        const val EXTRA_RULE_ID = "orion.automation.rule_id"
    }
}
