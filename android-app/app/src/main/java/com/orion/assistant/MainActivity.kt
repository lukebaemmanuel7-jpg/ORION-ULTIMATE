package com.orion.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var securePrefs: android.content.SharedPreferences
    private lateinit var normalPrefs: android.content.SharedPreferences
    private lateinit var apiField: EditText
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var input: EditText
    private lateinit var micButton: Button
    private lateinit var languageButton: Button
    private lateinit var loginButton: Button
    private var token = ""
    private var language = "fr"
    private var wakeMode = false
    private var awake = true
    private var voiceBound = false
    private var voiceService: VoiceRecognitionService? = null
    private var tts: TextToSpeech? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            voiceService = (binder as? VoiceRecognitionService.LocalBinder)?.service()
            voiceService?.onStatus = { message -> runOnUiThread { status.text = message } }
            voiceService?.onTranscript = { text, isFinal ->
                runOnUiThread {
                    if (isFinal) handleRecognizedSpeech(text) else status.text = "$text …"
                }
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            voiceService = null
            voiceBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        normalPrefs = getSharedPreferences("orion_config", Context.MODE_PRIVATE)
        val masterKey = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        securePrefs = EncryptedSharedPreferences.create(
            this, "orion_secure", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        token = securePrefs.getString("access_token", "").orEmpty()
        language = normalPrefs.getString("voice_language", "fr") ?: "fr"
        tts = TextToSpeech(this, this)
        buildInterface()
        updateLoginLabel()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 26, 22, 18)
            setBackgroundColor(0xFF050B14.toInt())
        }
        val title = TextView(this).apply {
            text = "ORION  ULTIMATE  ·  3.0"
            textSize = 22f
            setTextColor(0xFF65D9FF.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(title, LinearLayout.LayoutParams(-1, 58))
        status = TextView(this).apply {
            text = "Application prête. Serveur local : 127.0.0.1:8001"
            textSize = 13f
            setTextColor(0xFF9BB5C9.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(status, LinearLayout.LayoutParams(-1, 42))
        loginButton = Button(this).apply {
            text = "Connexion au serveur ORION"
            setOnClickListener { if (token.isBlank()) showLoginDialog() else logout() }
        }
        root.addView(loginButton, LinearLayout.LayoutParams(-1, 50))
        apiField = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF8194A7.toInt())
            hint = "Adresse du serveur ORION"
            setText(normalPrefs.getString("api_base", "http://127.0.0.1:8001"))
        }
        root.addView(apiField, LinearLayout.LayoutParams(-1, 50))
        val saveHost = Button(this).apply {
            text = "Enregistrer l'adresse serveur"
            setOnClickListener {
                val value = apiField.text.toString().trim().trimEnd('/')
                if (!value.startsWith("http://") && !value.startsWith("https://")) {
                    status.text = "Adresse invalide : utilise http:// ou https://"
                } else {
                    normalPrefs.edit().putString("api_base", value).apply()
                    status.text = "Adresse serveur enregistrée."
                }
            }
        }
        root.addView(saveHost, LinearLayout.LayoutParams(-1, 46))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        languageButton = Button(this).apply {
            text = if (language == "fr") "Langue : FR" else "Language: EN"
            setOnClickListener { switchLanguage() }
        }
        micButton = Button(this).apply {
            text = "🎙 Démarrer la voix hors ligne"
            setOnClickListener { if (voiceBound) stopVoice() else requestMicAndStart() }
        }
        controls.addView(languageButton, LinearLayout.LayoutParams(0, 54, 1f))
        controls.addView(micButton, LinearLayout.LayoutParams(0, 54, 1.4f))
        root.addView(controls, LinearLayout.LayoutParams(-1, 62))
        val wake = Button(this).apply {
            text = "Mode réveil : désactivé"
            setOnClickListener {
                wakeMode = !wakeMode
                awake = !wakeMode
                text = if (wakeMode) "Mode réveil : ORION, réveille-toi / ORION, wake up" else "Mode réveil : désactivé"
            }
        }
        root.addView(wake, LinearLayout.LayoutParams(-1, 48))

        val historyScroll = ScrollView(this)
        transcript = TextView(this).apply {
            text = "ORION est prêt. La reconnaissance vocale fonctionne localement sur le téléphone. Les textes finaux sont envoyés au serveur authentifié.\n\n"
            textSize = 16f
            setTextColor(0xFFE6F2FF.toInt())
            setPadding(8, 12, 8, 12)
        }
        historyScroll.addView(transcript)
        root.addView(historyScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            hint = "Écris à ORION…"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF8194A7.toInt())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        composer.addView(input, LinearLayout.LayoutParams(0, 56, 1f))
        val send = Button(this).apply {
            text = "Envoyer"
            setOnClickListener {
                val message = input.text.toString().trim()
                if (message.isNotEmpty()) {
                    input.setText("")
                    sendToOrion(message)
                }
            }
        }
        composer.addView(send, LinearLayout.LayoutParams(-2, 56))
        root.addView(composer, LinearLayout.LayoutParams(-1, 60))
        setContentView(root)
    }

    private fun api() = OrionApiClient(apiField.text.toString().trim().ifBlank { "http://127.0.0.1:8001" })

    private fun showLoginDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val username = EditText(this).apply { hint = "Nom d'utilisateur"; setSingleLine(true) }
        val password = EditText(this).apply {
            hint = "Mot de passe"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(username)
        box.addView(password)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Connexion au serveur ORION")
            .setView(box)
            .setPositiveButton("Se connecter", null)
            .setNegativeButton("Annuler", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val user = username.text.toString().trim()
                val pass = password.text.toString()
                if (user.isBlank() || pass.isBlank()) {
                    status.text = "Renseigne les deux champs."
                    return@setOnClickListener
                }
                status.text = "Connexion au serveur…"
                io.execute {
                    try {
                        val newToken = api().login(user, pass)
                        securePrefs.edit().putString("access_token", newToken).apply()
                        token = newToken
                        runOnUiThread {
                            updateLoginLabel()
                            status.text = "Serveur ORION connecté et authentifié."
                            dialog.dismiss()
                        }
                    } catch (error: Exception) {
                        runOnUiThread { status.text = "Connexion impossible : ${error.message}" }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun updateLoginLabel() {
        loginButton.text = if (token.isBlank()) "Connexion au serveur ORION" else "Déconnexion du serveur ORION"
    }

    private fun logout() {
        val old = token
        token = ""
        securePrefs.edit().remove("access_token").apply()
        updateLoginLabel()
        io.execute { runCatching { api().logout(old) } }
        status.text = "Session locale fermée."
    }

    private fun switchLanguage() {
        if (voiceBound) {
            status.text = "Arrête l'écoute avant de changer de langue."
            return
        }
        language = if (language == "fr") "en" else "fr"
        normalPrefs.edit().putString("voice_language", language).apply()
        languageButton.text = if (language == "fr") "Langue : FR" else "Language: EN"
        tts?.language = if (language == "fr") Locale.FRANCE else Locale.US
        status.text = if (language == "fr") "Modèle français sélectionné." else "English offline model selected."
    }

    private fun requestMicAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }
        startVoice()
    }

    private fun startVoice() {
        val intent = Intent(this, VoiceRecognitionService::class.java).apply {
            action = VoiceRecognitionService.ACTION_START
            putExtra(VoiceRecognitionService.EXTRA_LANGUAGE, language)
        }
        ContextCompat.startForegroundService(this, intent)
        voiceBound = bindService(Intent(this, VoiceRecognitionService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
        micButton.text = "■ Arrêter la voix"
        status.text = "Initialisation du modèle vocal hors ligne…"
    }

    private fun stopVoice() {
        startService(Intent(this, VoiceRecognitionService::class.java).setAction(VoiceRecognitionService.ACTION_STOP))
        if (voiceBound) runCatching { unbindService(serviceConnection) }
        voiceBound = false
        voiceService = null
        micButton.text = "🎙 Démarrer la voix hors ligne"
        status.text = "Microphone désactivé."
    }

    private fun handleRecognizedSpeech(raw: String) {
        val normalized = VoiceCommandParser.normalize(raw)
        if (normalized.isBlank()) return
        if (VoiceCommandParser.isSleepCommand(raw, language)) {
            awake = false
            status.text = if (language == "fr") "ORION en veille vocale. Prononce la phrase de réveil." else "ORION is in voice standby. Say the wake phrase."
            return
        }
        val trigger = VoiceCommandParser.wakePhrases(language).firstOrNull { normalized.startsWith(it) }
        if (wakeMode && !awake) {
            if (trigger == null) {
                status.text = if (language == "fr") "En attente du mot de réveil…" else "Waiting for the wake phrase…"
                return
            }
            awake = true
            val rest = VoiceCommandParser.removeWakePhrase(raw, trigger)
            status.text = if (language == "fr") "ORION réveillé. Je t'écoute." else "ORION awake. Listening."
            if (rest.isNotBlank()) sendToOrion(rest)
            return
        }
        val command = if (trigger != null) VoiceCommandParser.removeWakePhrase(raw, trigger) else raw
        if (command.isNotBlank()) sendToOrion(command)
    }

    private fun sendToOrion(message: String) {
        if (token.isBlank()) {
            status.text = "Connecte-toi d'abord au serveur ORION."
            showLoginDialog()
            return
        }
        append("MOI", message)
        status.text = "ORION réfléchit sur le serveur…"
        io.execute {
            try {
                val reply = api().chat(token, message).text
                runOnUiThread {
                    append("ORION", reply)
                    speak(reply)
                    status.text = "Réponse reçue directement du serveur ORION."
                }
            } catch (error: Exception) {
                runOnUiThread {
                    status.text = "Serveur inaccessible : ${error.message}"
                    if (error.message?.contains("401") == true || error.message?.contains("Authentification", true) == true) {
                        token = ""
                        securePrefs.edit().remove("access_token").apply()
                        updateLoginLabel()
                    }
                }
            }
        }
    }

    private fun append(who: String, text: String) {
        transcript.append("\n$who\n$text\n")
    }

    private fun speak(text: String) {
        val engine = tts ?: return
        engine.language = if (language == "fr") Locale.FRANCE else Locale.US
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "orion-${System.currentTimeMillis()}")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts?.language = if (language == "fr") Locale.FRANCE else Locale.US
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoice()
        else status.text = "Autorisation du microphone refusée."
    }

    override fun onDestroy() {
        if (voiceBound) stopVoice()
        tts?.stop()
        tts?.shutdown()
        io.shutdown()
        super.onDestroy()
    }

    companion object { private const val REQUEST_MIC = 3001 }
}
