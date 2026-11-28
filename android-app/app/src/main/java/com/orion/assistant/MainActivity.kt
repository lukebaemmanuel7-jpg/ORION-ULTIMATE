package com.orion.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.Executors
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import android.graphics.drawable.GradientDrawable
import java.util.Locale
import com.orion.assistant.core.OrionUnifiedRuntime
import com.orion.assistant.core.DocumentStore
import com.orion.assistant.core.WebSearchClient
import com.orion.assistant.core.OfflineTranslator
import com.orion.assistant.core.OrionKnowledgeEngine
import com.orion.assistant.core.OrionCommandEngine
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var prefs: android.content.SharedPreferences

    private var theme = "JARVIS"
    private var page = "ACCUEIL"

    private var accent = Color.rgb(0, 190, 255)
    private var background = Color.rgb(5, 12, 25)
    private var panel = Color.rgb(12, 27, 48)

    private var tts: TextToSpeech? = null
    private lateinit var securePrefs: android.content.SharedPreferences
    private val io = Executors.newSingleThreadExecutor()
    private var accessToken = ""
    @Volatile private var loginInProgress = false
    private var pendingMessage: String? = null
    private var voiceLanguage = "fr"
    private var wakeMode = false
    private var awake = true
    private var voiceBound = false
    private var voiceService: VoiceRecognitionService? = null

    private val voiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            voiceService = (binder as? VoiceRecognitionService.LocalBinder)?.service()
            voiceService?.onStatus = { text -> runOnUiThread { updateVoiceStatus(text) } }
            voiceService?.onTranscript = { text, final ->
                runOnUiThread {
                    if (final) handleOfflineTranscript(text)
                    else updateVoiceStatus("ÉCOUTE : $text")
                }
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            voiceService = null
            voiceBound = false
        }
    }

    private lateinit var conversation: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var voiceStatus: TextView

    private val history = mutableListOf<String>()
    private val orionRuntime by lazy(LazyThreadSafetyMode.NONE) { OrionUnifiedRuntime(applicationContext) }
    private val MODEL_PICK_REQUEST = 4317
    private val DOCUMENT_PICK_REQUEST = 4318
    private val documentStore by lazy(LazyThreadSafetyMode.NONE) { DocumentStore(applicationContext) }
    private val webSearch by lazy(LazyThreadSafetyMode.NONE) { WebSearchClient() }
    private val knowledge by lazy(LazyThreadSafetyMode.NONE) { OrionKnowledgeEngine(applicationContext) }
    private val commandEngine by lazy(LazyThreadSafetyMode.NONE) { OrionCommandEngine() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)
        val masterKey = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        securePrefs = EncryptedSharedPreferences.create(
            this, "orion_secure", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        accessToken = securePrefs.getString("access_token", "").orEmpty()
        voiceLanguage = prefs.getString("voice_language", "fr") ?: "fr"

        theme = prefs.getString("interface", "JARVIS") ?: "JARVIS"

        // Migration de l'ancien historique en clair vers SQLite chiffré Android Keystore.
        val legacyHistory = prefs.getStringSet("history", emptySet())?.toList().orEmpty()
        val encryptedHistory = orionRuntime.recentConversation(200)
        val missingLegacy = legacyHistory.filterNot { it in encryptedHistory }
        if (missingLegacy.isNotEmpty()) {
            val migrated = missingLegacy.all { orionRuntime.saveConversationEntry(it) > 0L }
            if (migrated) prefs.edit().remove("history").apply()
        } else if (legacyHistory.isNotEmpty()) {
            prefs.edit().remove("history").apply()
        }
        history.addAll((encryptedHistory + missingLegacy).takeLast(200))

        applyTheme()

        tts = TextToSpeech(this, this)

        showHome()
    }

    // ------------------------------------------------
    // THEMES
    // ------------------------------------------------

    private fun applyTheme() {

        when (theme) {

            "JARVIS" -> {
                accent = Color.rgb(0, 190, 255)
                background = Color.rgb(5, 12, 25)
                panel = Color.rgb(12, 27, 48)
            }

            "FUTURISTE" -> {
                accent = Color.rgb(180, 90, 255)
                background = Color.rgb(17, 12, 30)
                panel = Color.rgb(37, 23, 57)
            }

            "MINIMALISTE" -> {
                accent = Color.rgb(40, 180, 120)
                background = Color.rgb(245, 247, 250)
                panel = Color.WHITE
            }

            "PERSONNALISE" -> {
                accent = Color.rgb(255, 150, 40)
                background = Color.rgb(25, 20, 25)
                panel = Color.rgb(48, 35, 42)
            }
        }
    }

    private fun textColor(): Int {
        return if (theme == "MINIMALISTE") {
            Color.rgb(25, 30, 40)
        } else {
            Color.WHITE
        }
    }

    private fun saveTheme() {
        prefs.edit().putString("interface", theme).apply()
        applyTheme()
        showHome()
    }

    // ------------------------------------------------
    // BASE UI
    // ------------------------------------------------

    private fun createBase(title: String) {

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(this@MainActivity.background)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 18, 18, 18)
        }

        val titleView = TextView(this).apply {
            text = "ORION  /  $title"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
        }

        header.addView(
            titleView,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val settings = makeButton("⚙")
        settings.setOnClickListener {
            showSettings()
        }

        header.addView(settings)

        root.addView(header)

        val divider = View(this).apply {
            setBackgroundColor(accent)
        }

        root.addView(
            divider,
            LinearLayout.LayoutParams(-1, 1)
        )

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }

        root.addView(
            content,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(root)
    }

    private fun makeButton(label: String): Button {

        return Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(accent, 18)
        }
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable {

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun addTitle(label: String) {

        val view = TextView(this).apply {
            text = label
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor())
            setPadding(0, 15, 0, 15)
        }

        content.addView(view)
    }

    private fun addCard(
        title: String,
        description: String,
        action: () -> Unit
    ) {

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 15, 18, 15)
            background = rounded(panel, 22)
            elevation = 5f
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

        val heading = TextView(this).apply {
            text = title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
        }

        val detail = TextView(this).apply {
            text = description
            textSize = 13f
            setTextColor(textColor())
            setPadding(0, 6, 0, 0)
        }

        card.addView(heading)
        card.addView(detail)

        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, 7, 0, 7)

        content.addView(card, params)
    }

    // ------------------------------------------------
    // HOME
    // ------------------------------------------------

    private fun showHome() {
        page = "ACCUEIL"
        window.statusBarColor = Color.rgb(2, 7, 19)
        window.navigationBarColor = Color.rgb(2, 7, 19)
        setContentView(
            OrionCosmicHomeScreen(
                context = this,
                connected = accessToken.isNotBlank(),
                onChat = { showChat() },
                onVoice = { showVoice() },
                onIntelligence = { showIntelligence() },
                onMemory = { showMemory() },
                onModules = { showModules() },
                onSettings = { showSettings() },
                onStopVoice = { stopOfflineVoice() }
            )
        )
    }

    // ------------------------------------------------
    // CHAT
    // ------------------------------------------------

    private fun showChat() {

        page = "MESSAGERIE"
        createBase("MESSAGERIE")

        scroll = ScrollView(this)

        conversation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(conversation)

        content.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        history.forEach {
            addMessageView(it)
        }

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        input = EditText(this).apply {
            hint = "Écrire à ORION..."
            setTextColor(textColor())
            setHintTextColor(Color.GRAY)
            textSize = 15f
            setSingleLine(true)
        }

        composer.addView(
            input,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val send = makeButton("➤")

        send.setOnClickListener {
            val message = input.text.toString().trim()

            if (message.isNotEmpty()) {
                input.text.clear()
                processMessage(message)
            }
        }

        composer.addView(send)

        content.addView(composer)
    }

    private fun addMessageView(message: String) {

        val user = message.startsWith("MOI:")

        val bubble = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(if (user) Color.WHITE else textColor())
            setPadding(15, 12, 15, 12)
            background = rounded(
                if (user) accent else panel,
                20
            )
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (user) Gravity.END else Gravity.START
        }

        row.addView(
            bubble,
            LinearLayout.LayoutParams(-2, -2).apply {
                setMargins(5, 6, 5, 6)
                width = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            }
        )

        conversation.addView(row)

        scroll.post {
            scroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun processMessage(message: String) {
        val userMessage = "MOI: $message"
        history.add(userMessage)
        orionRuntime.saveConversationEntry(userMessage)
        if (page == "MESSAGERIE") addMessageView(userMessage)

        val lower = message.lowercase(Locale.ROOT).trim()
        val command = commandEngine.parse(message)
        when {
            lower.contains("interface") || lower.contains("theme") -> chooseTheme()
            command.type == OrionCommandEngine.IntentType.OPEN_SETTINGS -> showSettings()
            command.type == OrionCommandEngine.IntentType.OPEN_MODULES -> showModules()
            command.type == OrionCommandEngine.IntentType.OPEN_CHAT -> showChat()
            command.type == OrionCommandEngine.IntentType.OPEN_MEMORY -> showMemory()
            command.type == OrionCommandEngine.IntentType.OPEN_VOICE -> showVoice()
            command.type == OrionCommandEngine.IntentType.OPEN_DOCUMENTS -> showDocuments()
            command.type == OrionCommandEngine.IntentType.OPEN_INTELLIGENCE -> showIntelligence()
            command.type == OrionCommandEngine.IntentType.STOP_SPEECH -> tts?.stop()
            command.type == OrionCommandEngine.IntentType.WEB_SEARCH -> showResearch(command.argument)
            lower.startsWith("traduis ") || lower.startsWith("traduire ") || lower.startsWith("traduction ") ->
                showTranslator(message.substringAfter(' ').trim())
            lower == "ouvre la recherche" || lower == "recherche web" -> showResearch()
            else -> sendToOrion(message)
        }
    }

    private fun saveHistory() {
        // Les conversations sont stockées au fil de l'eau dans SQLite chiffré.
        // Cette méthode ne réécrit jamais le contenu en clair dans les préférences.
    }

    private fun apiClient() = OrionApiClient(
        prefs.getString("api_base", "http://127.0.0.1:8002") ?: "http://127.0.0.1:8002"
    )

    private fun showServerLogin() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 8, 22, 0)
        }
        val username = EditText(this).apply { hint = "Nom d'utilisateur"; setSingleLine(true) }
        val password = EditText(this).apply {
            hint = "Mot de passe"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(username)
        box.addView(password)
        val dialog = AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle("Connexion au serveur ORION")
            .setView(box)
            .setPositiveButton("Se connecter", null)
            .setNegativeButton("Annuler", null)
            .create()
        dialog.setOnShowListener {
            val connectButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancelButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            connectButton.setOnClickListener {
                if (loginInProgress) return@setOnClickListener
                val user = username.text.toString().trim()
                val pass = password.text.toString()
                if (user.isBlank() || pass.isBlank()) {
                    Toast.makeText(this, "Renseigne les deux champs.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                // Une seule authentification à la fois : évite les POST en double
                // et les sockets fermées pendant que le serveur renvoie le jeton.
                loginInProgress = true
                connectButton.isEnabled = false
                connectButton.text = "Connexion…"
                cancelButton.isEnabled = false

                io.execute {
                    try {
                        val newToken = apiClient().login(user, pass)
                        securePrefs.edit().putString("access_token", newToken).apply()
                        accessToken = newToken
                        runOnUiThread {
                            loginInProgress = false
                            if (!isFinishing && !isDestroyed) {
                                Toast.makeText(this, "Serveur ORION authentifié.", Toast.LENGTH_SHORT).show()
                                dialog.dismiss()
                                pendingMessage?.let { queued ->
                                    pendingMessage = null
                                    sendToOrion(queued)
                                }
                            }
                        }
                    } catch (error: Exception) {
                        runOnUiThread {
                            loginInProgress = false
                            if (!isFinishing && !isDestroyed) {
                                connectButton.isEnabled = true
                                connectButton.text = "Se connecter"
                                cancelButton.isEnabled = true
                                val detail = "${error.javaClass.simpleName}: ${error.message ?: "Erreur réseau"}"
                                AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                    .setTitle("Connexion impossible")
                                    .setMessage(detail)
                                    .setPositiveButton("OK", null)
                                    .show()
                            }
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun configureServer() {
        val field = EditText(this).apply {
            setSingleLine(true)
            hint = "http://127.0.0.1:8002"
            setText(prefs.getString("api_base", "http://127.0.0.1:8002"))
        }
        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle("Adresse du serveur Termux")
            .setMessage("Sur le même téléphone, conserve 127.0.0.1:8002.")
            .setView(field)
            .setPositiveButton("Enregistrer") { _, _ ->
                val value = field.text.toString().trim().trimEnd('/')
                if (value.startsWith("http://") || value.startsWith("https://")) {
                    val previous = prefs.getString("api_base", "http://127.0.0.1:8002")
                    if (previous != value) {
                        accessToken = ""
                        securePrefs.edit().remove("access_token").apply()
                    }
                    prefs.edit().putString("api_base", value).apply()
                    if (accessToken.isBlank()) showServerLogin()
                } else {
                    Toast.makeText(this, "Adresse invalide.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun sendToOrion(message: String) {
        if (page == "VOIX") updateVoiceStatus("Traitement local ORION…")
        io.execute {
            var answer: String? = null
            val localStatus = orionRuntime.status()

            // Le GGUF n'est sollicité que si la bibliothèque, le modèle et la marge RAM sont disponibles.
            if (localStatus.nativeLibraryAvailable && localStatus.modelInstalled && localStatus.safeMemoryHeadroom) {
                answer = runCatching { orionRuntime.respond(message) }.getOrNull()
            }

            // Si le moteur local n'a pas de réponse générative exploitable, Termux peut prendre le relais.
            // Les commandes locales utiles (mémoire, connaissances, heure, etc.) restent prioritaires.
            val needsRemoteFallback = answer.isNullOrBlank() || answer.orEmpty().startsWith("J'ai bien reçu :")
            if (needsRemoteFallback && accessToken.isNotBlank()) {
                try {
                    answer = apiClient().chat(accessToken, message).text
                } catch (error: Exception) {
                    if (error.message?.contains("401") == true) {
                        accessToken = ""
                        securePrefs.edit().remove("access_token").apply()
                    }
                }
            }

            // Mode autonome de secours : commandes, date/heure et mémoire chiffrée.
            if (answer.isNullOrBlank() || answer.orEmpty().startsWith("J'ai bien reçu :")) {
                answer = runCatching { orionRuntime.respond(message) }
                    .getOrElse { "Le moteur local a rencontré une erreur : " + it.javaClass.simpleName + "." }
            }

            val finalAnswer = answer.orEmpty().ifBlank { "Je n'ai pas pu produire de réponse." }
            val response = "ORION: " + finalAnswer
            orionRuntime.saveConversationEntry(response)

            runOnUiThread {
                history.add(response)
                if (page == "MESSAGERIE") addMessageView(response)
                saveHistory()
                speak(finalAnswer)
                if (page == "VOIX") updateVoiceStatus("Réponse ORION prête.")
            }
        }
    }

    // ------------------------------------------------
    // VOICE
    // ------------------------------------------------

    private fun showVoice() {

        page = "VOIX"
        createBase("ASSISTANT VOCAL")

        addTitle("SYSTÈME VOCAL")

        voiceStatus = TextView(this).apply {
            text = "ÉTAT : EN ATTENTE"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(15, 35, 15, 35)
        }

        content.addView(voiceStatus)

        val listen = makeButton("🎙 PARLER À ORION")

        listen.setOnClickListener {
            startListening()
        }

        content.addView(listen)

        val language = makeButton(if (voiceLanguage == "fr") "LANGUE : FRANÇAIS" else "LANGUAGE: ENGLISH")
        language.setOnClickListener {
            switchVoiceLanguage()
            language.text = if (voiceLanguage == "fr") "LANGUE : FRANÇAIS" else "LANGUAGE: ENGLISH"
        }
        content.addView(language)

        val wake = makeButton(if (wakeMode) "MODE RÉVEIL : ACTIVÉ" else "MODE RÉVEIL : DÉSACTIVÉ")
        wake.setOnClickListener {
            wakeMode = !wakeMode
            awake = !wakeMode
            wake.text = if (wakeMode) "MODE RÉVEIL : ORION" else "MODE RÉVEIL : DÉSACTIVÉ"
        }
        content.addView(wake)

        val stop = makeButton("■ ARRÊTER LA VOIX")
        stop.setOnClickListener {
            stopOfflineVoice()
            tts?.stop()
        }
        content.addView(stop)

        addCard(
            "INFORMATIONS",
            "Reconnaissance française et synthèse vocale Android.",
        ) {
            speak("Le système vocal est prêt.")
        }
    }

    private fun startListening() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        if (voiceBound) {
            stopOfflineVoice()
            return
        }
        val intent = Intent(this, VoiceRecognitionService::class.java).apply {
            action = VoiceRecognitionService.ACTION_START
            putExtra(VoiceRecognitionService.EXTRA_LANGUAGE, voiceLanguage)
        }
        ContextCompat.startForegroundService(this, intent)
        voiceBound = bindService(Intent(this, VoiceRecognitionService::class.java), voiceConnection, Context.BIND_AUTO_CREATE)
        updateVoiceStatus("Chargement du modèle Vosk hors ligne…")
    }

    private fun stopOfflineVoice() {
        startService(Intent(this, VoiceRecognitionService::class.java).setAction(VoiceRecognitionService.ACTION_STOP))
        if (voiceBound) runCatching { unbindService(voiceConnection) }
        voiceBound = false
        voiceService = null
        updateVoiceStatus("Reconnaissance vocale arrêtée.")
    }

    private fun handleOfflineTranscript(raw: String) {
        val normalized = VoiceCommandParser.normalize(raw)
        if (normalized.isBlank()) return
        if (VoiceCommandParser.isSleepCommand(raw, voiceLanguage)) {
            awake = false
            updateVoiceStatus("ORION en veille vocale. Prononce la phrase de réveil.")
            return
        }
        val wake = VoiceCommandParser.wakePhrases(voiceLanguage).firstOrNull { normalized.startsWith(it) }
        if (wakeMode && !awake) {
            if (wake == null) {
                updateVoiceStatus("En attente du mot de réveil…")
                return
            }
            awake = true
            val remainder = VoiceCommandParser.removeWakePhrase(raw, wake)
            updateVoiceStatus("ORION réveillé.")
            if (remainder.isNotBlank()) processMessage(remainder)
            return
        }
        val command = if (wake != null) VoiceCommandParser.removeWakePhrase(raw, wake) else raw
        if (command.isNotBlank()) {
            if (page == "MESSAGERIE") processMessage(command) else executeVoiceCommand(command)
        }
    }

    private fun executeVoiceCommand(command: String) {
        val normalized = VoiceCommandParser.normalize(command)
        when {
            normalized.contains("parametre") || normalized.contains("settings") -> showSettings()
            normalized.contains("module") -> showModules()
            normalized.contains("message") || normalized.contains("chat") -> showChat()
            normalized.contains("memoire") || normalized.contains("memory") -> showMemory()
            normalized.contains("stop") || normalized.contains("silence") -> tts?.stop()
            else -> processMessage(command)
        }
    }

    private fun updateVoiceStatus(message: String) {
        runOnUiThread {
            if (::voiceStatus.isInitialized) voiceStatus.text = "ÉTAT : $message"
        }
    }

    private fun switchVoiceLanguage() {
        if (voiceBound) {
            Toast.makeText(this, "Arrête l'écoute avant de changer de langue.", Toast.LENGTH_SHORT).show()
            return
        }
        voiceLanguage = if (voiceLanguage == "fr") "en" else "fr"
        prefs.edit().putString("voice_language", voiceLanguage).apply()
        tts?.language = if (voiceLanguage == "fr") Locale.FRANCE else Locale.US
        if (::voiceStatus.isInitialized) {
            voiceStatus.text = if (voiceLanguage == "fr") "ÉTAT : modèle français prêt" else "STATUS: English model ready"
        }
    }

    private fun speak(message: String) {

        if (tts?.isSpeaking == true) {
            tts?.stop()
        }

        tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "ORION_SPEECH"
        )
    }

    override fun onInit(status: Int) {

        if (status == TextToSpeech.SUCCESS) {
            tts?.language = if (voiceLanguage == "fr") Locale.FRANCE else Locale.US
        }
    }

    // ------------------------------------------------
    // MODULES
    // ------------------------------------------------

    private fun showModules() {

        page = "MODULES"
        createBase("MODULES")

        addTitle("ARCHITECTURE ORION")

        addCard(
            "🧠 INTELLIGENCE ARTIFICIELLE",
            "Moteur IA ORION raccordé au serveur Termux par API authentifiée.",
        ) {
            showIntelligence()
        }

        addCard(
            "🎙 VOIX",
            "Reconnaissance et synthèse vocale.",
        ) {
            showVoice()
        }

        addCard(
            "📚 MÉMOIRE",
            "Conservation locale des conversations.",
        ) {
            showMemory()
        }

        addCard(
            "🌐 RECHERCHE",
            "Recherche locale dans les connaissances et documents, puis recherche Internet à la demande.",
        ) { showResearch() }

        addCard(
            "📁 FICHIERS",
            "Importer, lire et rechercher des documents conservés dans ORION_DATA.",
        ) { showDocuments() }

        addCard(
            "🌍 TRADUCTION FR ↔ EN",
            "Traduction neuronale sur l'appareil après téléchargement initial des modèles.",
        ) { showTranslator() }

        addCard(
            "🧠 APPRENTISSAGE CONTRÔLÉ",
            "Enregistrer manuellement un résultat utile dans la base de connaissances locale.",
        ) { showResearch() }

        addCard(
            "⚙ SYSTÈME",
            "Commandes Android avec autorisations.",
        ) {
            showModuleInfo("Système", "Les actions Android seront ajoutées progressivement.")
        }
    }

    private fun showModuleInfo(title: String, description: String) {

        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle(title)
            .setMessage(description)
            .setPositiveButton("Compris", null)
            .show()
    }

    // ------------------------------------------------
    // INTELLIGENCE
    // ------------------------------------------------

    private fun showIntelligence() {
        page = "INTELLIGENCE"
        createBase("INTELLIGENCE")
        addTitle("ÉTAT DU MOTEUR")
        val status = orionRuntime.status()
        addCard(
            "MODÈLE GGUF LOCAL",
            if (status.modelInstalled) "Modèle importé : " + status.modelName else "Aucun modèle importé. ORION conserve son mode local de base."
        ) { chooseLocalModel() }
        addCard(
            "CHARGER / REMPLACER UN MODÈLE",
            "Import privé avec contrôle du format GGUF, limite de taille et réserve de stockage."
        ) { chooseLocalModel() }
        addCard(
            "RUNTIME NATIF",
            if (status.nativeLibraryAvailable) "Bibliothèque llama.cpp intégrée à cette compilation." else "Bibliothèque llama.cpp absente de cette compilation."
        ) {}
        addCard(
            "PROTECTION MÉMOIRE",
            if (!status.modelInstalled) "Importe d'abord un modèle GGUF."
            else if (status.safeMemoryHeadroom) "Marge RAM suffisante détectée pour tenter le chargement."
            else "Marge RAM insuffisante : ORION refusera le chargement pour protéger le téléphone."
        ) {}
        addCard(
            "SERVEUR TERMUX FACULTATIF",
            if (accessToken.isBlank()) "Non connecté : l'APK reste autonome." else "Session Termux authentifiée."
        ) { configureServer() }
        addCard(
            "MÉMOIRE CHIFFRÉE",
            "Historique local conservé dans SQLite avec une clé Android Keystore."
        ) { showMemory() }
    }

    // ------------------------------------------------
    // MEMORY
    // ------------------------------------------------

    private fun showMemory() {
        page = "MÉMOIRE"
        createBase("MÉMOIRE")
        addTitle("HISTORIQUE LOCAL")
        if (history.isEmpty()) {
            addCard("AUCUN MESSAGE", "Les conversations apparaîtront ici.") {}
        } else {
            history.forEach { message ->
                addCard(message, "Conversation enregistrée sur cet appareil.") {}
            }
        }

        addTitle("MÉMOIRE PERSONNELLE")
        val enabled = orionRuntime.personalMemoryEnabled()
        addCard(
            if (enabled) "MÉMOIRE PERSONNELLE : ACTIVÉE" else "MÉMOIRE PERSONNELLE : DÉSACTIVÉE",
            if (enabled) "ORION peut enregistrer uniquement les faits que tu lui demandes explicitement de retenir."
            else "Active cette fonction pour autoriser l'enregistrement explicite de souvenirs non sensibles."
        ) {
            orionRuntime.setPersonalMemoryEnabled(!orionRuntime.personalMemoryEnabled())
            showMemory()
        }
        addCard("CONSULTER LES SOUVENIRS", "Afficher les informations personnelles mémorisées localement.") {
            val summary = runCatching { orionRuntime.personalMemorySummary() }.getOrElse { "Mémoire indisponible : ${it.message}" }
            AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                .setTitle("SOUVENIRS ORION").setMessage(summary.take(10000))
                .setPositiveButton("Fermer", null).show()
        }

        if (accessToken.isNotBlank()) {
            addCard(
                "SYNCHRONISER AVEC TERMUX",
                "Fusionner jusqu'aux 500 souvenirs personnels les plus récents de chaque espace local. Les conversations restent séparées et les doublons ne remplacent pas les métadonnées Termux."
            ) {
                AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                    .setTitle("Synchroniser la mémoire ?")
                    .setMessage("Les souvenirs personnels seront échangés avec le serveur Termux configuré sur cet appareil (127.0.0.1). Les données seront fusionnées sans effacer les souvenirs existants. L'historique des conversations ne sera pas transféré.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Synchroniser") { _, _ ->
                        val token = accessToken
                        Toast.makeText(this, "Synchronisation ORION en cours…", Toast.LENGTH_SHORT).show()
                        io.execute {
                            try {
                                val configuredBase = prefs.getString("api_base", "http://127.0.0.1:8002").orEmpty()
                                val endpoint = java.net.URI(configuredBase)
                                require(endpoint.scheme == "http" && endpoint.host in setOf("127.0.0.1", "localhost", "::1")) {
                                    "Pour protéger tes souvenirs, la synchronisation est limitée au serveur Termux local (127.0.0.1)."
                                }
                                val local = JSONArray(orionRuntime.exportPersonalMemorySnapshot())
                                val outbound = JSONArray()
                                for (index in 0 until local.length()) {
                                    val item = local.getJSONObject(index)
                                    outbound.put(JSONObject()
                                        .put("content", item.optString("content"))
                                        .put("title", "Souvenir Android")
                                        .put("category", item.optString("category", "general"))
                                        .put("source", "android-sync"))
                                }
                                val client = apiClient()
                                val pushed = client.importMemories(token, outbound)
                                val remote = client.exportMemories(token)
                                val inbound = JSONArray()
                                for (index in 0 until remote.length()) {
                                    val item = remote.optJSONObject(index) ?: continue
                                    val category = item.optString("category", "general")
                                    if (category == "conversation") continue
                                    inbound.put(JSONObject()
                                        .put("content", item.optString("content"))
                                        .put("category", category)
                                        .put("createdAt", System.currentTimeMillis()))
                                }
                                val pulled = orionRuntime.importPersonalMemorySnapshot(inbound.toString())
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        Toast.makeText(this, "Synchronisation terminée : ${pushed} éléments envoyés, ${pulled} fusionnés.", Toast.LENGTH_LONG).show()
                                        showMemory()
                                    }
                                }
                            } catch (error: Exception) {
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                            .setTitle("Synchronisation interrompue")
                                            .setMessage(error.message ?: "Le serveur Termux est indisponible. Les données déjà fusionnées restent conservées.")
                                            .setPositiveButton("OK", null).show()
                                    }
                                }
                            }
                        }
                    }.show()
            }
        }


        if (accessToken.isNotBlank()) {
            addCard(
                "SYNCHRONISER LES CONNAISSANCES",
                "Fusionner les références Web et notes locales avec Termux, sans remplacer les entrées existantes."
            ) {
                AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                    .setTitle("Synchroniser les connaissances ?")
                    .setMessage("Les références seront fusionnées avec la base chiffrée Termux locale. Les doublons sont ignorés et aucune entrée existante n'est supprimée. Le transfert reste sur cet appareil.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Synchroniser") { _, _ ->
                        val token = accessToken
                        io.execute {
                            try {
                                val configuredBase = prefs.getString("api_base", "http://127.0.0.1:8002").orEmpty()
                                val endpoint = java.net.URI(configuredBase)
                                require(endpoint.scheme == "http" && endpoint.host in setOf("127.0.0.1", "localhost", "::1")) {
                                    "La synchronisation est limitée au serveur Termux local (127.0.0.1)."
                                }
                                val local = JSONArray(orionRuntime.exportKnowledgeSnapshot())
                                val outbound = JSONArray()
                                for (index in 0 until local.length()) {
                                    val item = local.getJSONObject(index)
                                    val source = item.optString("source", "manual")
                                    val safeSource = when {
                                        source.startsWith("http://") || source.startsWith("https://") -> source
                                        source.startsWith("local:") -> source
                                        else -> "local:" + source.take(250)
                                    }
                                    outbound.put(JSONObject()
                                        .put("title", item.optString("title"))
                                        .put("content", item.optString("content"))
                                        .put("source", safeSource))
                                }
                                val client = apiClient()
                                val pushed = client.importKnowledge(token, outbound)
                                val remote = client.exportKnowledge(token)
                                val inbound = JSONArray()
                                for (index in 0 until remote.length()) {
                                    val item = remote.optJSONObject(index) ?: continue
                                    inbound.put(JSONObject()
                                        .put("id", item.optString("id"))
                                        .put("title", item.optString("title"))
                                        .put("content", item.optString("content"))
                                        .put("source", item.optString("source_url", "local:termux"))
                                        .put("createdAt", System.currentTimeMillis()))
                                }
                                val pulled = orionRuntime.importKnowledgeSnapshot(inbound.toString())
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        Toast.makeText(this, "Connaissances synchronisées : $pushed envoyées, $pulled nouvelles entrées.", Toast.LENGTH_LONG).show()
                                        showMemory()
                                    }
                                }
                            } catch (error: Exception) {
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                            .setTitle("Synchronisation interrompue")
                                            .setMessage(error.message ?: "Le serveur Termux est indisponible. Les données déjà fusionnées restent conservées.")
                                            .setPositiveButton("OK", null).show()
                                    }
                                }
                            }
                        }
                    }.show()
            }
        }

        addCard("EFFACER LES SOUVENIRS", "Supprimer les souvenirs personnels, sans toucher à l'historique de conversation.") {
            AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                .setTitle("Effacer les souvenirs ?")
                .setMessage("Cette suppression est distincte de l'historique et ne peut pas être annulée.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ ->
                    val removed = runCatching { orionRuntime.clearPersonalMemory() }.getOrDefault(0)
                    Toast.makeText(this, "Souvenirs supprimés : $removed", Toast.LENGTH_LONG).show()
                    showMemory()
                }.show()
        }

        addTitle("HISTORIQUE")
        val clear = makeButton("EFFACER L'HISTORIQUE")
        clear.setOnClickListener {
            AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                .setTitle("Effacer l'historique ?")
                .setMessage("Cette opération supprimera les conversations enregistrées.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ ->
                    history.clear()
                    orionRuntime.clearConversation()
                    prefs.edit().remove("history").apply()
                    showMemory()
                }.show()
        }
        content.addView(clear)
    }

    // ------------------------------------------------
    // PARAMÈTRES
    // ------------------------------------------------

    private fun showSettings() {

        page = "PARAMÈTRES"
        createBase("PARAMÈTRES")

        addTitle("APPARENCE")

        addCard(
            "CHOISIR UNE INTERFACE",
            "JARVIS, FUTURISTE, MINIMALISTE ou PERSONNALISÉE."
        ) {
            chooseTheme()
        }

        addCard(
            "INTERFACE ACTUELLE",
            theme
        ) {
            chooseTheme()
        }

        addTitle("RECHERCHE ET CONFIDENTIALITÉ")
        val autoSearch = orionRuntime.autoWebSearchEnabled()
        addCard(
            if (autoSearch) "RECHERCHE WEB AUTOMATIQUE : ACTIVÉE" else "RECHERCHE WEB AUTOMATIQUE : DÉSACTIVÉE",
            if (autoSearch) "Si ORION ne trouve aucune réponse locale, la question peut être envoyée à Internet. Désactive cette option à tout moment."
            else "Par défaut, tes questions restent locales. Active cette option pour autoriser une recherche Internet lorsqu'ORION ne sait pas répondre."
        ) {
            orionRuntime.setAutoWebSearchEnabled(!autoSearch)
            showSettings()
        }

        addTitle("SERVEUR ET CONNEXION")
        addCard(
            "SERVEUR TERMUX",
            prefs.getString("api_base", "http://127.0.0.1:8002") ?: "http://127.0.0.1:8002"
        ) { configureServer() }
        addCard(
            "SESSION",
            if (accessToken.isBlank()) "Non connecté" else "Authentifié"
        ) { if (accessToken.isBlank()) showServerLogin() else {
            val old = accessToken
            accessToken = ""
            securePrefs.edit().remove("access_token").apply()
            io.execute { runCatching { apiClient().logout(old) } }
            showSettings()
        } }

        addTitle("SYSTÈME")

        addCard(
            "SYSTÈME VOCAL",
            "Configurer et tester la voix."
        ) {
            showVoice()
        }

        addCard(
            "MESSAGERIE",
            "Ouvrir les conversations."
        ) {
            showChat()
        }

        addCard(
            "MÉMOIRE",
            "Consulter l'historique local."
        ) {
            showMemory()
        }

        addCard(
            "INFORMATIONS",
            "ORION ULTIMATE — Version 3.1.0"
        ) {}
    }

    private fun chooseTheme() {

        val themes = arrayOf(
            "JARVIS",
            "FUTURISTE",
            "MINIMALISTE",
            "PERSONNALISE"
        )

        val selected = themes.indexOf(theme).coerceAtLeast(0)

        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle("Choisir une interface")
            .setSingleChoiceItems(themes, selected) { dialog, which ->

                theme = themes[which]

                prefs.edit()
                    .putString("interface", theme)
                    .apply()

                dialog.dismiss()

                saveTheme()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun chooseLocalModel() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, MODEL_PICK_REQUEST)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == DOCUMENT_PICK_REQUEST) {
            io.execute {
                try {
                    val imported = documentStore.importDocument(uri)
                    runOnUiThread {
                        Toast.makeText(this, "Document importé et chiffré : " + imported.name, Toast.LENGTH_LONG).show()
                        if (page == "FICHIERS") showDocuments()
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                            .setTitle("Import du document impossible")
                            .setMessage(error.message ?: "Format non pris en charge ou fichier trop volumineux.")
                            .setPositiveButton("OK", null).show()
                    }
                }
            }
            return
        }
        if (requestCode != MODEL_PICK_REQUEST) return
        io.execute {
            try {
                val imported = orionRuntime.importModel(uri)
                runOnUiThread {
                    Toast.makeText(this, "Modèle importé : " + imported.name, Toast.LENGTH_LONG).show()
                    if (page == "INTELLIGENCE") showIntelligence()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                        .setTitle("Import du modèle impossible")
                        .setMessage(error.message ?: "Fichier GGUF invalide ou espace insuffisant.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    // ------------------------------------------------
    // DOCUMENTS, RECHERCHE ET TRADUCTION
    // ------------------------------------------------

    private fun chooseDocument() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "text/plain", "text/markdown", "text/csv", "text/html",
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, DOCUMENT_PICK_REQUEST)
    }

    private fun showDocuments() {
        page = "FICHIERS"
        createBase("DOCUMENTS")
        addTitle("BIBLIOTHÈQUE LOCALE")
        val files = runCatching { documentStore.list() }.getOrDefault(emptyList())
        addCard("IMPORTER UN DOCUMENT", "PDF, DOCX, TXT, MD, CSV ou HTML · maximum 10 Mo.") { chooseDocument() }
        if (files.isEmpty()) {
            addCard("BIBLIOTHÈQUE VIDE", "Importe un document pour le consulter hors connexion.") {}
        } else {
            files.forEach { file ->
                addCard(file.name, "Texte extrait chiffré · ${file.length()} octets") {
                    io.execute {
                        val text = runCatching { documentStore.read(file) }.getOrElse { "Lecture impossible : ${it.message}" }
                        runOnUiThread {
                            AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                .setTitle(file.name).setMessage(text.take(12000))
                                .setPositiveButton("Fermer", null)
                                .setNeutralButton("Supprimer") { _, _ ->
                                    if (documentStore.delete(file)) showDocuments()
                                }.show()
                        }
                    }
                }
            }
        }
    }

    private fun showResearch(initialQuery: String = "") {
        val field = EditText(this).apply { hint = "Sujet à rechercher"; setSingleLine(true); setText(initialQuery) }
        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle("RECHERCHE ORION").setView(field)
            .setPositiveButton("Rechercher", null).setNegativeButton("Annuler", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val query = field.text.toString().trim()
                        if (query.length < 2) {
                            field.error = "Saisis au moins deux caractères."
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        io.execute {
                            val local = runCatching { documentStore.search(query) }.getOrDefault(emptyList())
                            val online = runCatching { webSearch.search(query, 6) }.getOrDefault(emptyList())
                            val learned = runCatching { knowledge.search(query, 4) }.getOrDefault(emptyList())
                            runOnUiThread {
                                val summary = buildString {
                                    append("CONNAISSANCES LOCALES\n")
                                    append(if (learned.isEmpty()) "Aucun résultat.\n" else learned.joinToString("\n") { "• ${it.title}: ${it.content.take(220)}" } + "\n")
                                    append("\nDOCUMENTS\n")
                                    append(if (local.isEmpty()) "Aucun passage trouvé.\n" else local.joinToString("\n") { "• ${it.first.name}: ${it.second.take(260)}" } + "\n")
                                    append("\nINTERNET\n")
                                    append(if (online.isEmpty()) "Aucun résultat web (connexion ou moteur indisponible)." else online.joinToString("\n\n") { "• ${it.title}\n${it.snippet}\n${it.url}" })
                                }
                                val resultsDialog = AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                    .setTitle("Résultats : ${query.take(60)}")
                                    .setMessage(summary.take(12000))
                                    .setPositiveButton("Terminé", null)
                                    .setNeutralButton("Enregistrer un résultat", null)
                                    .create()
                                resultsDialog.setOnShowListener {
                                    resultsDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                                        if (online.isEmpty()) {
                                            Toast.makeText(this, "Aucun résultat Internet à enregistrer.", Toast.LENGTH_SHORT).show()
                                            return@setOnClickListener
                                        }
                                        val labels = online.map { it.title }.toTypedArray()
                                        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                                            .setTitle("Choisir un résultat à mémoriser")
                                            .setItems(labels) { _, index ->
                                                val item = online[index]
                                                val saved = knowledge.learn(item.title, item.snippet + "\nSource : " + item.url, item.url)
                                                Toast.makeText(this, if (saved) "Résultat enregistré dans les connaissances locales." else "Enregistrement impossible.", Toast.LENGTH_LONG).show()
                                            }.setNegativeButton("Annuler", null).show()
                                    }
                                }
                                resultsDialog.show()
                            }
                        }
                    }
                }
                dialog.show()
            }
    }

    private fun showTranslator(initialText: String = "") {
        val field = EditText(this).apply {
            hint = "Texte à traduire (5 000 caractères maximum)"
            setText(initialText)
            minLines = 4
            gravity = Gravity.TOP
        }
        val directions = arrayOf("Anglais → Français", "Français → Anglais")
        var selected = 0
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, directions)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { selected = position }
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 0)
            addView(field)
            addView(spinner)
        }
        val dialog = AlertDialog.Builder(this, R.style.CosmicDialogTheme)
            .setTitle("TRADUCTEUR HORS LIGNE").setView(box)
            .setPositiveButton("Traduire", null).setNegativeButton("Annuler", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val source = field.text.toString().trim()
                if (source.isBlank()) { field.error = "Saisis un texte."; return@setOnClickListener }
                dialog.dismiss()
                io.execute {
                    val direction = if (selected == 0) OfflineTranslator.Direction.EN_TO_FR else OfflineTranslator.Direction.FR_TO_EN
                    val translated = runCatching { OfflineTranslator.translate(source, direction) }
                    runOnUiThread {
                        AlertDialog.Builder(this, R.style.CosmicDialogTheme)
                            .setTitle(if (translated.isSuccess) "TRADUCTION" else "TRADUCTION INDISPONIBLE")
                            .setMessage(translated.getOrElse { "Erreur : ${it.message ?: "modèle indisponible"}" }.take(12000))
                            .setPositiveButton("Fermer", null).show()
                    }
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------
    // AUTORISATIONS
    // ------------------------------------------------

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == 101 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startListening()

        } else if (requestCode == 101) {

            Toast.makeText(
                this,
                "Autorisation microphone nécessaire.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ------------------------------------------------
    // NAVIGATION
    // ------------------------------------------------

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {

        when (page) {

            "ACCUEIL" -> super.onBackPressed()

            else -> showHome()
        }
    }

    // ------------------------------------------------
    // FERMETURE PROPRE
    // ------------------------------------------------

    override fun onDestroy() {

        if (voiceBound) stopOfflineVoice()
        io.shutdown()
        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}
