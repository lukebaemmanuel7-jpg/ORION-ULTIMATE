package com.orion.assistant

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar
import java.util.Locale

/** Gestionnaire local de tâches, import agenda Android et planification des rappels. */
object OrionAgendaTasks {
    private const val PREFS = "orion_agenda_tasks"
    private const val KEY_TASKS = "tasks"
    const val REQUEST_CALENDAR = 4210
    private const val DAYS_AHEAD = 45L

    data class Task(
        val id: String,
        val title: String,
        val dueAt: Long,
        val source: String = "ORION",
        val done: Boolean = false
    )

    fun open(activity: Activity) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            AlertDialog.Builder(activity)
                .setTitle("Accès à l'agenda")
                .setMessage("ORION peut lire les événements de ton agenda Android pour les transformer en tâches et rappels. Aucun événement n'est modifié ni envoyé sur Internet.")
                .setPositiveButton("AUTORISER") { _, _ ->
                    activity.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQUEST_CALENDAR)
                }
                .setNegativeButton("PLUS TARD", null)
                .show()
            return
        }
        show(activity)
    }

    fun onPermissionResult(activity: Activity, granted: Boolean) {
        if (granted) show(activity)
        else Toast.makeText(activity, "Autorisation Agenda refusée. L'import du calendrier reste désactivé.", Toast.LENGTH_LONG).show()
    }

    private fun show(activity: Activity) {
        val tasks = load(activity).sortedWith(compareBy<Task> { it.done }.thenBy { it.dueAt })
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 8, 22, 8)
        }
        val summary = TextView(activity).apply {
            text = "AGENDA + GESTIONNAIRE DE TÂCHES\nImport des événements à venir, rappels locaux, alarme et relance vocale si aucune action n'est faite."
            textSize = 13f
            setPadding(0, 8, 0, 14)
        }
        box.addView(summary)
        box.addView(Button(activity).apply {
            text = "RÉGLER LES ALARMES EXACTES"
            setOnClickListener {
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    val alarm = activity.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                    if (!alarm.canScheduleExactAlarms()) {
                        runCatching { activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + activity.packageName))) }
                            .onFailure { Toast.makeText(activity, "Autorise les alarmes dans les paramètres Android.", Toast.LENGTH_LONG).show() }
                    } else Toast.makeText(activity, "Les alarmes exactes sont déjà autorisées.", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(activity, "Les alarmes exactes sont disponibles sur cette version Android.", Toast.LENGTH_SHORT).show()
            }
        })
        if (tasks.isEmpty()) {
            box.addView(TextView(activity).apply { text = "Aucune tâche enregistrée."; textSize = 14f; setPadding(0, 8, 0, 12) })
        } else {
            tasks.forEach { task ->
                val row = TextView(activity).apply {
                    text = (if (task.done) "✓ " else "◷ ") + task.title + "\n" +
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(task.dueAt) +
                        " • " + task.source
                    textSize = 13f
                    setPadding(10, 12, 10, 12)
                    isClickable = true
                    setOnClickListener { taskActions(activity, task) }
                }
                box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        val scroll = ScrollView(activity).apply { addView(box) }
        AlertDialog.Builder(activity)
            .setTitle("ORION • AGENDA ET TÂCHES")
            .setView(scroll)
            .setPositiveButton("IMPORTER AGENDA") { _, _ ->
                val count = importCalendar(activity)
                Toast.makeText(activity, "$count événement(s) ajouté(s) aux tâches.", Toast.LENGTH_LONG).show()
                show(activity)
            }
            .setNeutralButton("NOUVELLE TÂCHE") { _, _ -> createTask(activity) }
            .setNegativeButton("FERMER", null)
            .show()
    }

    private fun taskActions(activity: Activity, task: Task) {
        val actions = if (task.done) arrayOf("Réactiver", "Supprimer") else arrayOf("Marquer comme terminée", "Rappeler dans 5 minutes", "Supprimer")
        AlertDialog.Builder(activity).setTitle(task.title).setItems(actions) { _, which ->
            when (actions[which]) {
                "Marquer comme terminée" -> save(activity, load(activity).map { if (it.id == task.id) it.copy(done = true) else it })
                "Réactiver" -> {
                    val updated = task.copy(done = false)
                    save(activity, load(activity).map { if (it.id == task.id) updated else it })
                    schedule(activity, updated)
                }
                "Rappeler dans 5 minutes" -> postpone(activity, task.id, 5)
                "Supprimer" -> {
                    save(activity, load(activity).filterNot { it.id == task.id })
                    cancel(activity, task.id)
                }
            }
            show(activity)
        }.setNegativeButton("FERMER", null).show()
    }

    private fun createTask(activity: Activity) {
        val title = EditText(activity).apply { hint = "Ex. Réviser le cours" }
        val date = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
        val dateButton = Button(activity).apply { text = "Date : " + DateFormat.getDateInstance().format(date.time) }
        val timeButton = Button(activity).apply { text = String.format(Locale.FRANCE, "Heure : %02d:%02d", date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE)) }
        dateButton.setOnClickListener {
            DatePickerDialog(activity, { _, y, m, d ->
                date.set(y, m, d)
                dateButton.text = "Date : " + DateFormat.getDateInstance().format(date.time)
            }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show()
        }
        timeButton.setOnClickListener {
            TimePickerDialog(activity, { _, h, m ->
                date.set(Calendar.HOUR_OF_DAY, h); date.set(Calendar.MINUTE, m); date.set(Calendar.SECOND, 0)
                timeButton.text = String.format(Locale.FRANCE, "Heure : %02d:%02d", h, m)
            }, date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE), true).show()
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 4)
            addView(title)
            addView(dateButton)
            addView(timeButton)
        }
        AlertDialog.Builder(activity).setTitle("NOUVELLE TÂCHE").setView(box)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val name = title.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(activity, "Ajoute un titre à la tâche.", Toast.LENGTH_SHORT).show()
                } else {
                    val task = Task(java.util.UUID.randomUUID().toString(), name, date.timeInMillis)
                    save(activity, load(activity) + task)
                    schedule(activity, task)
                    Toast.makeText(activity, "Tâche enregistrée et rappel programmé.", Toast.LENGTH_LONG).show()
                    show(activity)
                }
            }.setNegativeButton("ANNULER", null).show()
    }

    private fun importCalendar(activity: Activity): Int {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return 0
        val now = System.currentTimeMillis()
        val end = now + DAYS_AHEAD * 24 * 60 * 60 * 1000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(now.toString()).appendPath(end.toString()).build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END
        )
        val imported = mutableListOf<Task>()
        try {
            activity.contentResolver.query(uri, projection, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleCol = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginCol = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.trim().orEmpty()
                    val begin = cursor.getLong(beginCol)
                    if (title.isNotBlank() && begin > now) {
                        imported += Task("calendar:$eventId:$begin", title, begin, "AGENDA")
                    }
                }
            }
        } catch (_: SecurityException) {
            Toast.makeText(activity, "Android n'a pas autorisé la lecture du calendrier.", Toast.LENGTH_LONG).show()
            return 0
        } catch (_: Exception) {
            Toast.makeText(activity, "Impossible de lire les événements du calendrier.", Toast.LENGTH_LONG).show()
            return 0
        }
        val existing = load(activity).associateBy { it.id }.toMutableMap()
        var added = 0
        imported.forEach { if (!existing.containsKey(it.id)) { existing[it.id] = it; added++ } }
        save(activity, existing.values.toList())
        imported.forEach { task -> if (task.dueAt > now) schedule(activity, task) }
        return added
    }

    fun rescheduleAll(context: Context) {
        load(context).filter { !it.done && it.dueAt > System.currentTimeMillis() }.forEach { schedule(context, it) }
    }

    fun find(context: Context, id: String): Task? = load(context).firstOrNull { it.id == id }

    fun acknowledge(context: Context, id: String) {
        save(context, load(context).map { if (it.id == id) it.copy(done = true) else it })
        cancel(context, id)
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(id.hashCode())
    }

    fun postpone(context: Context, id: String, minutes: Int) {
        val updated = load(context).firstOrNull { it.id == id }?.copy(dueAt = System.currentTimeMillis() + minutes * 60_000L) ?: return
        save(context, load(context).map { if (it.id == id) updated else it })
        schedule(context, updated)
    }

    fun schedule(context: Context, task: Task) = scheduleAt(context, task, task.dueAt)

    private fun scheduleAt(context: Context, task: Task, at: Long) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, OrionReminderReceiver::class.java).apply {
            action = OrionReminderReceiver.ACTION_REMIND
            data = Uri.parse("orion://task/${Uri.encode(task.id)}")
            putExtra(OrionReminderReceiver.EXTRA_TASK_ID, task.id)
            putExtra(OrionReminderReceiver.EXTRA_STAGE, 0)
        }
        val pending = android.app.PendingIntent.getBroadcast(
            context, task.id.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        if (android.os.Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    private fun cancel(context: Context, id: String) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (stage in 0..1) {
            val intent = Intent(context, OrionReminderReceiver::class.java).apply {
                action = if (stage == 0) OrionReminderReceiver.ACTION_REMIND else OrionReminderReceiver.ACTION_ESCALATE
                data = if (stage == 0) Uri.parse("orion://task/${Uri.encode(id)}") else Uri.parse("orion://task/${Uri.encode(id)}?stage=1")
            }
            val pending = android.app.PendingIntent.getBroadcast(
                context, id.hashCode() + stage, intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            alarm.cancel(pending)
        }
    }

    private fun load(context: Context): List<Task> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TASKS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                Task(item.getString("id"), item.getString("title"), item.getLong("due"), item.optString("source", "ORION"), item.optBoolean("done", false))
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, tasks: List<Task>) {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(JSONObject().put("id", task.id).put("title", task.title).put("due", task.dueAt).put("source", task.source).put("done", task.done))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TASKS, array.toString()).apply()
    }
}
