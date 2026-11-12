package com.orion.assistant

import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Diagnostic local des exceptions non gérées au démarrage. Aucun envoi réseau. */
class OrionApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                val stage = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_STAGE, "étape inconnue")
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                File(filesDir, CRASH_FILE).writeText(
                    "ORION STARTUP DIAGNOSTIC\nDate: " + stamp + "\nThread: " + thread.name + "\nÉtape: " + stage + "\n\n" + writer.toString()
                )
            } catch (_: Throwable) {
                // Préserver l'exception initiale si l'écriture du rapport échoue.
            }
            if (previous != null) previous.uncaughtException(thread, error)
            else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    companion object {
        private const val PREFS = "orion_startup_diagnostics"
        private const val KEY_STAGE = "stage"
        private const val CRASH_FILE = "orion-startup-crash.txt"

        fun setStage(context: Context, stage: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_STAGE, stage).apply()
        }

        fun showPreviousCrash(activity: MainActivity): Boolean {
            val file = File(activity.filesDir, CRASH_FILE)
            if (!file.isFile()) return false
            val report = try { file.readText() } catch (error: Exception) {
                "Rapport illisible : " + error.message
            }
            AlertDialog.Builder(activity)
                .setTitle("Diagnostic du démarrage ORION")
                .setMessage(
                    "Une fermeture anormale a été enregistrée au lancement précédent. " +
                    "Le rapport reste sur cet appareil.\n\n" + report.take(6500)
                )
                .setPositiveButton("Copier le diagnostic") { _, _ ->
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnostic ORION", report))
                    file.delete()
                    Toast.makeText(activity, "Diagnostic copié. Colle-le ici.", Toast.LENGTH_LONG).show()
                    activity.finish()
                }
                .setNegativeButton("Fermer") { _, _ -> activity.finish() }
                .setCancelable(false)
                .show()
            return true
        }
    }
}
