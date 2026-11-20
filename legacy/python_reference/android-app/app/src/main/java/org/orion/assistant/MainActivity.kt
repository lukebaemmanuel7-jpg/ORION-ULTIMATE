package org.orion.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.orion.assistant.core.NativeOrionEngine

class MainActivity : Activity() {
    private val audioRequest = 410
    private lateinit var orionEngine: NativeOrionEngine
    private lateinit var transcript: LinearLayout
    private lateinit var status: TextView
    private lateinit var prompt: EditText
    private var foregroundColor = 0xFFFFFFFF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orionEngine = NativeOrionEngine(applicationContext)

        val prefs = getSharedPreferences("orion_ui", MODE_PRIVATE)
        val themes = listOf("JARVIS — holographique", "Minimaliste", "Cyberpunk", "Clair", "Terminal technique")
        val savedThemeIndex = themes.indexOf(prefs.getString("theme", themes[0])).coerceAtLeast(0)
        val background = themeBackground(savedThemeIndex)
        foregroundColor = if (savedThemeIndex == 3) 0xFF101820.toInt() else 0xFFFFFFFF.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 20)
            setBackgroundColor(background)
        }
        fun label(text: String, size: Float) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(foregroundColor)
            setPadding(0, 10, 0, 10)
        }
        root.addView(label("ORION", 30f).apply { typeface = Typeface.DEFAULT_BOLD })
        root.addView(label("ASSISTANT PERSONNEL • MODE ANDROID NATIF", 11f))

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        content.addView(label("Apparence", 18f))
        val themePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, themes)
            setSelection(savedThemeIndex)
        }
        content.addView(themePicker)
        content.addView(Button(this).apply {
            text = "Appliquer l'interface"
            setOnClickListener {
                val index = themePicker.selectedItemPosition
                prefs.edit().putString("theme", themes[index]).apply()
                Toast.makeText(this@MainActivity, "Thème enregistré. Rouvre ORION pour appliquer toutes les couleurs.", Toast.LENGTH_LONG).show()
            }
        })

        content.addView(label("Assistant vocal", 18f))
        content.addView(label("Le microphone est utilisé uniquement lorsque le service vocal visible est démarré. La disponibilité hors ligne dépend du moteur vocal installé sur Android.", 13f))
        content.addView(Button(this).apply { text = "Activer l'écoute ORION"; setOnClickListener { demanderEtDemarrer() } })
        content.addView(Button(this).apply { text = "Mettre ORION en veille"; setOnClickListener { envoyer(VoiceService.ACTION_SLEEP) } })
        content.addView(Button(this).apply { text = "Arrêter complètement le service vocal"; setOnClickListener { envoyer(VoiceService.ACTION_STOP) } })

        content.addView(label("Conversation", 18f))
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 8, 12, 8) }
        content.addView(transcript)
        prompt = EditText(this).apply {
            hint = "Écrire à ORION…"
            setTextColor(foregroundColor)
            setHintTextColor(if (savedThemeIndex == 3) 0xFF667788.toInt() else 0xFFB0BEC5.toInt())
            minLines = 1
            maxLines = 4
        }
        content.addView(prompt)
        content.addView(Button(this).apply { text = "Envoyer à ORION"; setOnClickListener { sendMessage() } })
        status = label("Moteur natif prêt • aucune connexion Termux ou serveur local externe.", 12f)
        content.addView(status)

        content.addView(label("Mémoire locale", 18f))
        content.addView(Button(this).apply {
            text = "Consulter la mémoire"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("Mémoire ORION")
                    .setMessage(orionEngine.memorySummary())
                    .setPositiveButton("Fermer", null).show()
            }
        })
        content.addView(Button(this).apply {
            text = "Effacer toute la mémoire"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("Effacer la mémoire ?")
                    .setMessage("Tous les souvenirs enregistrés sur cet appareil seront supprimés. Cette action est irréversible. Continuer ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Effacer") { _, _ ->
                        val removed = orionEngine.clearMemoryAfterConfirmation()
                        Toast.makeText(this@MainActivity, "$removed souvenir(s) supprimé(s).", Toast.LENGTH_LONG).show()
                    }.show()
            }
        })
        content.addView(Button(this).apply {
            text = "Paramètres Android et autorisations"
            setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        })
        content.addView(label("Commandes vocales : dites « ORION, réveille-toi », puis votre demande. Dites « ORION veille » pour suspendre les réponses. « Arrêter » coupe le microphone. Android peut interrompre un service en arrière-plan.", 12f))

        setContentView(root)
        addMessage("ORION", "Bonjour. Je suis prêt en mode local. Tu peux tester l'heure, la date, le diagnostic du téléphone et la mémoire.")
    }

    private fun themeBackground(index: Int): Int = when (index) {
        1 -> 0xFF20252B.toInt()
        2 -> 0xFF190D24.toInt()
        3 -> 0xFFF1F4F8.toInt()
        4 -> 0xFF050505.toInt()
        else -> 0xFF07111F.toInt()
    }

    private fun addMessage(author: String, message: String) {
        val view = TextView(this).apply {
            text = "$author\n$message"
            textSize = 15f
            setTextColor(foregroundColor)
            setPadding(12, 12, 12, 12)
        }
        transcript.addView(view)
    }

    private fun sendMessage() {
        val message = prompt.text.toString().trim()
        if (message.isEmpty()) return
        prompt.text.clear()
        addMessage("VOUS", message)
        status.text = "ORION traite la demande localement…"
        Thread {
            val reply = try { orionEngine.respond(message) }
            catch (_: Exception) { "Une erreur locale est survenue. Vérifie l'état de la mémoire et réessaie." }
            runOnUiThread {
                addMessage("ORION", reply)
                status.text = "Réponse générée sur l'appareil."
            }
        }.start()
    }

    private fun demanderEtDemarrer() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), audioRequest)
        else envoyer(VoiceService.ACTION_START)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == audioRequest && results.isNotEmpty() && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            envoyer(VoiceService.ACTION_START)
        } else if (requestCode == audioRequest) {
            Toast.makeText(this, "Autorisation microphone et notifications nécessaire pour activer le service vocal.", Toast.LENGTH_LONG).show()
        }
    }

    private fun envoyer(action: String) {
        val intent = Intent(this, VoiceService::class.java).setAction(action)
        if (action == VoiceService.ACTION_START) startForegroundService(intent) else startService(intent)
    }
}
