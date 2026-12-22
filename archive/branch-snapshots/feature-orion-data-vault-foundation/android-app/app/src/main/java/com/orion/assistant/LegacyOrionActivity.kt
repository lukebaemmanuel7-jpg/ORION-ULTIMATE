package com.orion.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import android.graphics.drawable.GradientDrawable
import java.util.Locale
import android.os.Handler
import android.os.Looper
import android.net.Uri
import com.orion.assistant.core.GgufModelStore
import com.orion.assistant.core.LlamaCppBridge
import com.orion.assistant.core.NativeOrionEngine
import com.orion.assistant.core.DocumentStore
import com.orion.assistant.core.ReminderScheduler
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.WebSearchClient
import java.util.concurrent.Executors

class LegacyOrionActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var prefs: android.content.SharedPreferences

    private var theme = "JARVIS"
    private var page = "ACCUEIL"

    private var accent = Color.rgb(0, 190, 255)
    private var background = Color.rgb(5, 12, 25)
    private var panel = Color.rgb(12, 27, 48)

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private lateinit var conversation: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var voiceStatus: TextView

    private val history = mutableListOf<String>()
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var modelStore: GgufModelStore
    private lateinit var localEngine: NativeOrionEngine
    private lateinit var documentStore: DocumentStore
    private lateinit var reminderScheduler: ReminderScheduler
    private lateinit var orionCore: OrionCore
    private val webSearchClient = WebSearchClient()
    private val llama = LlamaCppBridge.shared
    @Volatile private var modelLoaded = false
    private val MODEL_PICK_REQUEST = 220
    private val DOCUMENT_PICK_REQUEST = 221

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)
        // Une seule instance de chaque sous-système : l'interface et VoiceService
        // partagent le même cerveau, la même mémoire, les mêmes documents et le même modèle.
        orionCore = OrionCore.get(applicationContext)
        modelStore = orionCore.models
        localEngine = orionCore.memory
        documentStore = orionCore.documents
        reminderScheduler = ReminderScheduler(applicationContext)

        theme = prefs.getString("interface", "JARVIS") ?: "JARVIS"

        // Chat history is encrypted at rest in SQLite (AES-GCM / Android Keystore).
        runCatching { history.addAll(localEngine.conversationHistory(200)) }
            .onFailure { Toast.makeText(this, "Historique chiffré indisponible : ${it.message}", Toast.LENGTH_LONG).show() }
        if (history.isEmpty()) {
            // One-time migration from old plaintext preferences. StringSet order
            // cannot be reconstructed, so its entries are imported deterministically.
            val legacyJson = prefs.getString("history_json", null)
            if (legacyJson != null) runCatching {
                val array = org.json.JSONArray(legacyJson)
                for (i in 0 until array.length()) array.optString(i).takeIf { it.isNotBlank() }?.let(history::add)
            }
            if (history.isEmpty()) history.addAll(prefs.getStringSet("history", emptySet())?.toList()?.sorted() ?: emptyList())
            val migrated = runCatching { localEngine.saveConversationEntries(history.takeLast(200)) }.getOrDefault(false)
            if (!migrated) Toast.makeText(this, "Migration de l'ancien historique impossible : les anciennes données sont conservées.", Toast.LENGTH_LONG).show()
            else prefs.edit().remove("history_json").remove("history").apply()
        } else {
            prefs.edit().remove("history_json").remove("history").apply()
        }
        while (history.size > 200) history.removeAt(0)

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
            setBackgroundColor(this@LegacyOrionActivity.background)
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
        createBase("CENTRE DE COMMANDE")

        val scrollHome = ScrollView(this).apply { isFillViewport = true }
        val board = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(2, 4, 2, 18)
        }
        scrollHome.addView(board)
        content.addView(scrollHome, LinearLayout.LayoutParams(-1, -1))

        val status = TextView(this).apply {
            text = "●  SYSTÈME : ACTIF     •     ORION ULTIMATE 0.6.1"
            textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 235, 190)); gravity = Gravity.CENTER
            setPadding(8, 12, 8, 12); background = rounded(panel, 18)
        }
        board.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 12 })

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(12, 20, 12, 20); background = rounded(panel, 28); elevation = 8f
        }
        val emblem = TextView(this).apply {
            text = "◉"; textSize = 74f; gravity = Gravity.CENTER
            setTextColor(accent); typeface = Typeface.DEFAULT_BOLD
        }
        hero.addView(emblem)
        hero.addView(TextView(this).apply {
            text = "O R I O N"; textSize = 30f; gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD; setTextColor(accent)
        })
        hero.addView(TextView(this).apply {
            text = "ASSISTANT PERSONNEL INTELLIGENT"; textSize = 11f
            gravity = Gravity.CENTER; setTextColor(textColor()); setPadding(0, 4, 0, 10)
        })
        hero.addView(TextView(this).apply {
            text = "Votre système est prêt.\nComment puis-je vous assister ?"
            textSize = 16f; gravity = Gravity.CENTER; setTextColor(textColor())
        })
        board.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 14 })

        addDashboardSection(board, "ACTIONS RAPIDES")
        addDashboardAction(board, "🎙  PARLER À ORION", "Démarrer une conversation vocale") { showVoice() }
        addDashboardAction(board, "💬  CONVERSER", "Écrire à ORION et consulter les réponses") { showChat() }
        addDashboardAction(board, "🔎  RECHERCHE INTELLIGENTE", "Rechercher sur le Web") { promptWebSearch() }
        addDashboardAction(board, "＋  CRÉER UNE TÂCHE", "Créer un rappel sur cet appareil") { showReminders() }

        addDashboardSection(board, "CENTRE DE CONTRÔLE")
        addDashboardAction(board, "🧠  MOTEUR D'INTELLIGENCE", "Modèle GGUF, chargement et état du moteur") { showIntelligence() }
        addDashboardAction(board, "📚  MÉMOIRE ET CONTEXTE", "Historique et souvenirs locaux") { showMemory() }
        addDashboardAction(board, "📄  DOCUMENTS", "Importer et rechercher dans vos fichiers") { showDocuments() }
        addDashboardAction(board, "🧩  MODULES ET OUTILS", "Explorer les capacités disponibles") { showModules() }
        addDashboardAction(board, "📊  DIAGNOSTIC SYSTÈME", "Informations de l'appareil et disponibilité") { showDiagnostics() }
        addDashboardAction(board, "⚙  PARAMÈTRES ET INTERFACES", "Choisir le thème et configurer ORION") { showSettings() }

        val footer = TextView(this).apply {
            text = "ORION ULTIMATE  •  CONFIDENTIALITÉ LOCALE  •  MODE ${theme}"
            textSize = 10f; gravity = Gravity.CENTER; setTextColor(accent)
            setPadding(8, 18, 8, 10)
        }
        board.addView(footer)
    }

    private fun addDashboardSection(parent: LinearLayout, label: String) {
        parent.addView(TextView(this).apply {
            text = label; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent); setPadding(6, 14, 6, 6)
        })
    }

    private fun addDashboardAction(parent: LinearLayout, title: String, detail: String, action: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; isFocusable = true
            setPadding(16, 13, 16, 13); background = rounded(panel, 18); elevation = 3f
            setOnClickListener { action() }
        }
        card.addView(TextView(this).apply {
            text = title; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(accent)
        })
        card.addView(TextView(this).apply {
            text = detail; textSize = 12f; setTextColor(textColor()); setPadding(0, 4, 0, 0)
        })
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(0, 4, 0, 6)
        })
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

        val mic = makeButton("🎙")

        mic.setOnClickListener {
            startListening()
        }

        composer.addView(mic)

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
        val clean = message.trim().take(4000)
        if (clean.isEmpty()) return
        val userMessage = "MOI: $clean"
        history.add(userMessage)
        trimHistory()
        addMessageView(userMessage)
        val waiting = TextView(this).apply {
            text = "ORION : analyse en cours…"
            setTextColor(accent)
            setPadding(12, 10, 12, 10)
        }
        conversation.addView(waiting)
        worker.execute {
            val answer = try {
                orionCore.respond(clean)
            } catch (e: Exception) {
                "Une erreur du moteur ORION est survenue : ${e.message ?: "erreur inconnue"}. Réessaie."
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                conversation.removeView(waiting)
                val response = "ORION: $answer"
                history.add(response)
                trimHistory()
                addMessageView(response)
                if (prefs.getBoolean("auto_speak", false)) speak(answer)
            }
        }
    }

    private fun trimHistory() {
        while (history.size > 200) history.removeAt(0)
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

        val stop = makeButton("■ ARRÊTER LA VOIX")

        stop.setOnClickListener {
            speechRecognizer?.cancel()
            tts?.stop()
            voiceStatus.text = "ÉTAT : ARRÊTÉ"
        }

        content.addView(stop)

        addCard(
            "ACTIVER LA VEILLE VOCALE",
            "Écoute continue avec notification visible. Android peut limiter cette fonction; elle nécessite le microphone autorisé et doit être démarrée depuis l'application ouverte."
        ) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 102)
            } else {
                runCatching {
                    val serviceIntent = Intent(this, VoiceService::class.java).setAction(VoiceService.ACTION_START)
                    if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                    voiceStatus.text = "ÉTAT : VEILLE VOCALE ACTIVE"
                }.onFailure {
                    Toast.makeText(this, "Impossible de démarrer la veille : ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        addCard("ARRÊTER LA VEILLE VOCALE", "Arrêter le service microphone en arrière-plan.") {
            stopService(Intent(this, VoiceService::class.java).setAction(VoiceService.ACTION_STOP))
            voiceStatus.text = "ÉTAT : VEILLE ARRÊTÉE"
        }

        addCard(
            "INFORMATIONS",
            "Reconnaissance française et synthèse vocale Android.",
        ) {
            speak("Le système vocal est prêt.")
        }
    }

    private fun startListening() {

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(
                this,
                "Reconnaissance vocale indisponible",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                101
            )
            return
        }

        if (speechRecognizer == null) {

            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)

            speechRecognizer?.setRecognitionListener(
                object : RecognitionListener {

                    override fun onReadyForSpeech(params: Bundle?) {
                        updateVoiceStatus("ÉCOUTE EN COURS")
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {}

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        updateVoiceStatus("ANALYSE")
                    }

                    override fun onError(error: Int) {
                        updateVoiceStatus("EN ATTENTE")
                    }

                    override fun onResults(results: Bundle?) {

                        val words = results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                        val message = words?.firstOrNull()

                        if (!message.isNullOrBlank()) {

                            if (page == "MESSAGERIE") {
                                input.setText(message)
                                processMessage(message)
                                input.text.clear()
                            } else {
                                executeVoiceCommand(message)
                            }
                        }

                        updateVoiceStatus("EN ATTENTE")
                    }

                    override fun onPartialResults(partialResults: Bundle?) {}

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                }
            )
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer?.startListening(intent)
    }

    private fun executeVoiceCommand(command: String) {

        when {

            command.contains("paramètre", true) -> {
                showSettings()
            }

            command.contains("module", true) -> {
                showModules()
            }

            command.contains("message", true) -> {
                showChat()
            }

            command.contains("mémoire", true) -> {
                showMemory()
            }

            command.contains("arrête", true) -> {
                tts?.stop()
            }

            else -> {
                speak("Commande reçue. Le moteur IA complet n'est pas encore connecté.")
            }
        }
    }

    private fun updateVoiceStatus(status: String) {

        runOnUiThread {
            if (::voiceStatus.isInitialized) {
                voiceStatus.text = "ÉTAT : $status"
            }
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
            tts?.language = Locale.FRANCE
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
            "Moteur local llama.cpp et modèles GGUF.",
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

        addCard("🔎 RECHERCHE INTERNET", "Recherche les résultats dans ORION, puis ouvre une source si tu la sélectionnes. La requête est envoyée sur Internet uniquement après confirmation.") { promptWebSearch() }
        addCard("📄 DOCUMENTS LOCAUX", "Importer TXT, MD, CSV, HTML, PDF et DOCX dans l'espace privé d'ORION.") { showDocuments() }
        addCard("⏰ RAPPELS", "Programmer une notification locale.") { showReminders() }
        addCard("📱 DIAGNOSTIC APPAREIL", "Consulter les informations système en lecture seule.") { showDiagnostics() }
    }

    private fun showModuleInfo(title: String, description: String) {

        AlertDialog.Builder(this)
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
        addTitle("MOTEUR LOCAL GGUF")
        val model = modelStore.activeFile()
        addCard("ÉTAT DU MOTEUR", when {
            (modelLoaded || llama.isLoaded()) -> "Modèle chargé : ${model?.name ?: "GGUF"}"
            !LlamaCppBridge.available -> "Bibliothèque native non compilée ou indisponible."
            model != null -> "Modèle importé : ${model.name}. Chargement requis."
            else -> "Aucun modèle GGUF importé."
        }) {}
        addCard("📥 IMPORTER UN MODÈLE GGUF", "Choisir un fichier .gguf depuis le stockage Android.") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, MODEL_PICK_REQUEST)
        }
        addCard("⚡ CHARGER LE MODÈLE", "Chargement CPU avec contexte limité pour préserver la mémoire du téléphone.") {
            val file = modelStore.activeFile()
            if (file == null) {
                Toast.makeText(this, "Importe d'abord un fichier GGUF.", Toast.LENGTH_LONG).show()
            } else if (!LlamaCppBridge.available) {
                showModuleInfo("Moteur natif indisponible", "La bibliothèque llama.cpp n'a pas encore été compilée dans l'APK. Compile le projet avec Android NDK et CMake.")
            } else {
                Toast.makeText(this, "Chargement du modèle…", Toast.LENGTH_SHORT).show()
                worker.execute {
                    val ok = try { orionCore.loadActiveModel(640) } catch (_: Exception) { false }
                    modelLoaded = ok
                    mainHandler.post {
                        Toast.makeText(this, if (ok) "Modèle chargé. Tu peux discuter avec ORION." else "Échec du chargement. Vérifie le GGUF et la mémoire disponible.", Toast.LENGTH_LONG).show()
                        showIntelligence()
                    }
                }
            }
        }
        addCard("DÉCHARGER LE MODÈLE", "Libérer la mémoire utilisée par le moteur IA.") {
            worker.execute {
                orionCore.unloadModel(); modelLoaded = false
                mainHandler.post { showIntelligence() }
            }
        }
        addCard("MÉMOIRE LOCALE", "Souvenirs chiffrés disponibles pour le contexte conversationnel.") { showMemory() }
        addCard("MOTEUR DE SECOURS", "Sans GGUF chargé, ORION conserve ses commandes locales de base et indique clairement ses limites.") {}
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == DOCUMENT_PICK_REQUEST) { handleDocumentResult(requestCode, resultCode, data); return }
        if (requestCode == MODEL_PICK_REQUEST && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            worker.execute {
                if (llama.isLoaded()) {
                    runCatching { orionCore.unloadModel() }
                    modelLoaded = false
                }
                val result = runCatching { modelStore.import(uri) }
                mainHandler.post {
                    result.onSuccess {
                        Toast.makeText(this, "Modèle importé : ${it.name}", Toast.LENGTH_LONG).show()
                        showIntelligence()
                    }.onFailure {
                        Toast.makeText(this, "Import impossible : ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    // ------------------------------------------------
    // MEMORY
    // ------------------------------------------------

    private fun showMemory() {

        page = "MÉMOIRE"
        createBase("MÉMOIRE")

        addTitle("HISTORIQUE LOCAL")
        addCard("SOUVENIRS PERSONNELS", localEngine.memorySummary().take(1800)) {}
        addCard("EFFACER LES SOUVENIRS", "Supprimer les souvenirs personnels. L'historique de conversation est conservé.") {
            AlertDialog.Builder(this).setTitle("Effacer les souvenirs ?")
                .setMessage("Cette action est définitive. L'historique des conversations ne sera pas supprimé.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ ->
                    val count = runCatching { localEngine.clearMemoryAfterConfirmation() }.getOrDefault(0)
                    Toast.makeText(this, "$count souvenir(s) supprimé(s).", Toast.LENGTH_LONG).show()
                    showMemory()
                }.show()
        }

        if (history.isEmpty()) {

                        addCard(
                "AUCUN MESSAGE",
                "Les conversations apparaîtront ici."
            ) {}

        } else {

            history.forEach { message ->

                addCard(
                    message,
                    "Conversation enregistrée sur cet appareil."
                ) {}
            }
        }

        val clear = makeButton("EFFACER L'HISTORIQUE")

        clear.setOnClickListener {

            AlertDialog.Builder(this)
                .setTitle("Effacer l'historique ?")
                .setMessage(
                    "Cette opération supprimera les conversations enregistrées."
                )
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ ->

                    history.clear()
                    runCatching { localEngine.clearConversationHistory() }
                    prefs.edit().remove("history_json").remove("history").apply()
                    showMemory()
                }
                .show()
        }

        content.addView(clear)
    }

    // ------------------------------------------------
    // RECHERCHE WEB / DOCUMENTS / RAPPELS / DIAGNOSTIC
    // ------------------------------------------------

    private fun promptWebSearch() {
        val field = EditText(this).apply { hint = "Que veux-tu rechercher ?"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Recherche Internet").setView(field)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Rechercher") { _, _ ->
                val query = field.text.toString().trim()
                if (query.isNotBlank()) {
                    Toast.makeText(this, "Recherche Web en cours… (requête envoyée au moteur de recherche)", Toast.LENGTH_SHORT).show()
                    worker.execute {
                        val result = runCatching { webSearchClient.search(query) }
                        mainHandler.post {
                            result.onSuccess { matches ->
                                if (matches.isEmpty()) {
                                    AlertDialog.Builder(this).setTitle("Aucun résultat")
                                        .setMessage("Aucun résultat exploitable n'a été retourné. Tu peux réessayer ou ouvrir la recherche dans le navigateur.")
                                        .setPositiveButton("Ouvrir le navigateur") { _, _ -> openWebSearch(query) }
                                        .setNegativeButton("Fermer", null).show()
                                } else {
                                    val labels = matches.mapIndexed { index, item ->
                                        "${index + 1}. ${item.title}\n${item.snippet.ifBlank { item.url }}"
                                    }.toTypedArray()
                                    AlertDialog.Builder(this).setTitle("Résultats Web — ${matches.size}")
                                        .setItems(labels) { _, which ->
                                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(matches[which].url))) }
                                                .onFailure { Toast.makeText(this, "Impossible d'ouvrir ce résultat.", Toast.LENGTH_SHORT).show() }
                                        }
                                        .setNeutralButton("Recherche navigateur") { _, _ -> openWebSearch(query) }
                                        .setPositiveButton("Fermer", null).show()
                                }
                            }.onFailure { error ->
                                AlertDialog.Builder(this).setTitle("Recherche indisponible")
                                    .setMessage("${error.message ?: "Erreur réseau"}\n\nLa recherche nécessite une connexion Internet. La requête n'est envoyée que lorsque tu appuies sur Rechercher.")
                                    .setPositiveButton("Ouvrir le navigateur") { _, _ -> openWebSearch(query) }
                                    .setNegativeButton("Fermer", null).show()
                            }
                        }
                    }
                }
            }.show()
    }

    private fun openWebSearch(query: String) {
        runCatching {
            val uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.onFailure { Toast.makeText(this, "Aucun navigateur compatible : ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun showDocuments() {
        page = "DOCUMENTS"
        createBase("DOCUMENTS")
        addTitle("BIBLIOTHÈQUE LOCALE")
        addCard("IMPORTER UN DOCUMENT", "Formats : TXT, MD, CSV, HTML, PDF et DOCX (10 Mo maximum). Les PDF scannés passent par un OCR local.") {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
            startActivityForResult(pick, DOCUMENT_PICK_REQUEST)
        }
        val searchField = EditText(this).apply { hint = "Rechercher dans les documents importés"; setTextColor(textColor()) }
        content.addView(searchField)
        val searchButton = makeButton("RECHERCHER DANS LES DOCUMENTS")
        searchButton.setOnClickListener {
            val matches = documentStore.search(searchField.text.toString())
            AlertDialog.Builder(this).setTitle("Résultats (${matches.size})")
                .setMessage(if (matches.isEmpty()) "Aucun résultat." else matches.joinToString("\n\n") { "${it.first.name}\n${it.second.take(500)}" })
                .setPositiveButton("OK", null).show()
        }
        content.addView(searchButton)
        val docs = documentStore.list()
        if (docs.isEmpty()) addCard("AUCUN DOCUMENT", "Importe un fichier TXT, PDF ou DOCX pour le consulter ici.") {}
        docs.forEach { file ->
            addCard(file.name, "${file.length()} octets — stockage privé ORION") {
                val body = runCatching { documentStore.read(file) }.getOrElse { "Lecture impossible : ${it.message}" }
                AlertDialog.Builder(this).setTitle(file.name).setMessage(body)
                    .setNeutralButton("Supprimer") { _, _ ->
                        if (documentStore.delete(file)) showDocuments()
                        else Toast.makeText(this, "Suppression impossible.", Toast.LENGTH_SHORT).show()
                    }.setPositiveButton("Fermer", null).show()
            }
        }
    }

    private fun showReminders() {
        page = "RAPPELS"
        createBase("RAPPELS")
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 103)
        }
        addTitle("PLANIFICATION LOCALE")
        addCard("CRÉER UN RAPPEL", "Définir un message et un délai en minutes. Une notification sera affichée à échéance.") {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
            val titleField = EditText(this).apply { hint = "Ex. Réviser les cours" }
            val delayField = EditText(this).apply { hint = "Délai en minutes"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
            box.addView(titleField); box.addView(delayField)
            AlertDialog.Builder(this).setTitle("Nouveau rappel").setView(box)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Programmer") { _, _ ->
                    val title = titleField.text.toString().trim()
                    val delay = delayField.text.toString().toLongOrNull()
                    runCatching {
                        require(delay != null) { "Indique un délai en minutes." }
                        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt().coerceAtLeast(1)
                        reminderScheduler.schedule(id, title, delay)
                        Toast.makeText(this, "Rappel programmé.", Toast.LENGTH_LONG).show()
                    }.onFailure { Toast.makeText(this, it.message ?: "Erreur", Toast.LENGTH_LONG).show() }
                }.show()
        }
        reminderScheduler.pending().forEach { (id, title, at) ->
            val whenText = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(java.util.Date(at))
            addCard(title, "Prévu le $whenText — toucher pour annuler.") {
                AlertDialog.Builder(this).setTitle("Annuler ce rappel ?").setMessage(title)
                    .setNegativeButton("Garder", null).setPositiveButton("Annuler le rappel") { _, _ -> reminderScheduler.cancel(id); showReminders() }.show()
            }
        }
        addCard("À SAVOIR", "Les rappels utilisent les alarmes Android non exactes. Le système peut les retarder en mode économie d'énergie. Autorise les notifications pour les voir.") {}
    }

    private fun showDiagnostics() {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val max = runtime.maxMemory() / (1024 * 1024)
        val model = modelStore.activeFile()?.let { "${it.name} (${it.length() / (1024 * 1024)} Mo)" } ?: "Aucun"
        val info = "Fabricant : ${android.os.Build.MANUFACTURER}\nModèle : ${android.os.Build.MODEL}\nAndroid : ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\nABI : ${android.os.Build.SUPPORTED_ABIS.joinToString()}\nMémoire processus : ${used} / ${max} Mo\nGGUF : $model\nMoteur natif : ${if (LlamaCppBridge.available) "disponible" else "indisponible"}\nRecherche Web : résultats intégrés (connexion requise)\nDocuments : ${documentStore.list().size}\nStockage privé libre : ${filesDir.usableSpace / (1024 * 1024)} Mo"
        AlertDialog.Builder(this).setTitle("Diagnostic ORION").setMessage(info).setPositiveButton("OK", null).show()
    }

    @Deprecated("Deprecated in Android")
    private fun handleDocumentResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != DOCUMENT_PICK_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        worker.execute {
            val result = runCatching { documentStore.importDocument(uri) }
            mainHandler.post {
                result.onSuccess { Toast.makeText(this, "Document importé : ${it.name}", Toast.LENGTH_LONG).show(); showDocuments() }
                    .onFailure { Toast.makeText(this, "Import impossible : ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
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

        addCard("LECTURE VOCALE AUTOMATIQUE", if (prefs.getBoolean("auto_speak", false)) "Activée — toucher pour désactiver." else "Désactivée — toucher pour activer.") {
            val enabled = !prefs.getBoolean("auto_speak", false)
            prefs.edit().putBoolean("auto_speak", enabled).apply()
            Toast.makeText(this, if (enabled) "Lecture vocale activée" else "Lecture vocale désactivée", Toast.LENGTH_SHORT).show()
            showSettings()
        }
        addCard("GESTION DU MODÈLE IA", "Importer, charger ou décharger un modèle GGUF.") { showIntelligence() }
        addCard("CONFIDENTIALITÉ", "Données locales, autorisations et limites des fonctions réseau.") {
            showModuleInfo("Confidentialité ORION", "Les conversations et souvenirs sont stockés dans l'espace privé de l'application. Le modèle GGUF est importé dans cet espace. La recherche Internet ouvre le navigateur externe. Aucun contrôle distant du téléphone ou des appareils n'est activé.")
        }
        addCard("INFORMATIONS", "ORION ULTIMATE — Version 0.3.1") { showDiagnostics() }
    }

    private fun chooseTheme() {

        val themes = arrayOf(
            "JARVIS",
            "FUTURISTE",
            "MINIMALISTE",
            "PERSONNALISE"
        )

        val selected = themes.indexOf(theme).coerceAtLeast(0)

        AlertDialog.Builder(this)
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

        if ((requestCode == 101 || requestCode == 102) &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            if (requestCode == 101) startListening() else showVoice()

        } else if (requestCode == 101 || requestCode == 102) {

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

        speechRecognizer?.destroy()
        speechRecognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null
        // Le moteur natif est partagé avec VoiceService : ne pas le décharger
        // lorsque l'écran se ferme ou change d'orientation.
        if (!worker.isShutdown) worker.shutdown()

        super.onDestroy()
    }
}
