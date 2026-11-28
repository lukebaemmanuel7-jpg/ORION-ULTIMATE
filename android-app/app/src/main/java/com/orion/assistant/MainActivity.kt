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

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var orionBrain: com.orion.assistant.core.OrionBrainOrchestrator
    private lateinit var documentEngine: com.orion.assistant.core.OrionDocumentEngine
    private lateinit var backupEngine: com.orion.assistant.core.OrionBackupEngine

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        orionBrain = com.orion.assistant.core.OrionBrainOrchestrator(applicationContext)
        documentEngine = com.orion.assistant.core.OrionDocumentEngine(applicationContext)
        backupEngine = com.orion.assistant.core.OrionBackupEngine(applicationContext)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)

        theme = prefs.getString("interface", "JARVIS") ?: "JARVIS"

        val savedMessages = orionBrain.memory.recentMessages(500).map { message ->
            if (message.role == "user") "MOI: ${message.text}" else "ORION: ${message.text}"
        }
        history.addAll(
            if (savedMessages.isNotEmpty()) savedMessages
            else prefs.getStringSet("history", emptySet())?.toList() ?: emptyList()
        )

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
        createBase("CENTRE DE COMMANDE")

        val orb = TextView(this).apply {
            text = "◉\nORION"
            gravity = Gravity.CENTER
            textSize = 29f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            setPadding(20, 35, 20, 35)
            background = rounded(panel, 100)
            elevation = 10f
        }

        orb.setOnClickListener {
            speak("ORION est opérationnel. En attente de vos instructions.")
        }

        content.addView(
            orb,
            LinearLayout.LayoutParams(-1, 230).apply {
                setMargins(0, 10, 0, 20)
            }
        )

        addTitle("CENTRE DE COMMANDE")

        addCard(
            "💬 MESSAGERIE",
            "Communiquer avec ORION",
        ) {
            showChat()
        }

        addCard(
            "🎙 ASSISTANT VOCAL",
            "Reconnaissance et synthèse vocale",
        ) {
            showVoice()
        }

        addCard(
            "🧠 INTELLIGENCE",
            "État du moteur IA et informations",
        ) {
            showIntelligence()
        }

        addCard(
            "📚 MÉMOIRE",
            "Historique, faits mémorisés et connaissances",
        ) {
            showMemory()
        }

        addCard(
            "📁 DOCUMENTS",
            "Importer et consulter les documents locaux",
        ) {
            showDocuments()
        }

        addCard(
            "🧩 MODULES",
            "Accéder aux différents modules",
        ) {
            showModules()
        }

        addCard(
            "⚙ PARAMÈTRES",
            "Personnalisation et configuration",
        ) {
            showSettings()
        }
    }

    // ------------------------------------------------
    // CHAT
    // ------------------------------------------------

    private fun showChat() {

        if (orionBrain.security.isConfigured() && !orionBrain.security.isAuthenticated) {
            requestSecurityUnlock { showChat() }
            return
        }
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
            textIsSelectable = true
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
        addMessageView(userMessage)

        val result = orionBrain.process(message)
        val response = "ORION: ${result.text}"
        history.add(response)
        addMessageView(response)

        prefs.edit()
            .putStringSet("history", history.toSet())
            .apply()

        val action = result.action
        when (action?.type) {
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_SETTINGS -> showSettings()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_MODULES -> showModules()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_CHAT -> showChat()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_VOICE -> showVoice()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_DOCUMENTS -> showDocuments()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_INTELLIGENCE -> showIntelligence()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_MEMORY -> showMemory()
            com.orion.assistant.core.OrionCommandEngine.IntentType.STOP_SPEECH -> tts?.stop()
            com.orion.assistant.core.OrionCommandEngine.IntentType.WEB_SEARCH -> {
                AlertDialog.Builder(this)
                    .setTitle("Recherche Internet")
                    .setMessage("Autoriser l'ouverture du navigateur pour : ${action?.argument.orEmpty()} ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Continuer") { _, _ ->
                        val opened = orionBrain.launchWebSearch(action.argument)
                        if (!opened) Toast.makeText(this, "Impossible d'ouvrir le navigateur.", Toast.LENGTH_LONG).show()
                    }
                    .show()
            }
            else -> Unit
        }

        if (action?.type != com.orion.assistant.core.OrionCommandEngine.IntentType.STOP_SPEECH) {
            speak(result.text)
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

        val stop = makeButton("■ ARRÊTER LA VOIX")

        stop.setOnClickListener {
            speechRecognizer?.cancel()
            tts?.stop()
            voiceStatus.text = "ÉTAT : ARRÊTÉ"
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
        val result = orionBrain.process(command)
        updateVoiceStatus(result.text)
        val action = result.action
        when (action?.type) {
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_SETTINGS -> showSettings()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_MODULES -> showModules()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_CHAT -> showChat()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_VOICE -> showVoice()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_DOCUMENTS -> showDocuments()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_INTELLIGENCE -> showIntelligence()
            com.orion.assistant.core.OrionCommandEngine.IntentType.OPEN_MEMORY -> showMemory()
            com.orion.assistant.core.OrionCommandEngine.IntentType.STOP_SPEECH -> tts?.stop()
            com.orion.assistant.core.OrionCommandEngine.IntentType.WEB_SEARCH -> {
                AlertDialog.Builder(this)
                    .setTitle("Recherche Internet")
                    .setMessage("Autoriser l'ouverture du navigateur pour : ${action?.argument.orEmpty()} ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Continuer") { _, _ -> orionBrain.launchWebSearch(action?.argument.orEmpty()) }
                    .show()
            }
            else -> Unit
        }
        if (action?.type != com.orion.assistant.core.OrionCommandEngine.IntentType.STOP_SPEECH) {
            speak(result.text)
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
            "Moteur IA local : intégration à réaliser.",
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
            "Module de recherche Internet : à connecter.",
        ) {
            showModuleInfo("Recherche", "Le connecteur Internet reste à intégrer.")
        }

        addCard(
            "📁 FICHIERS",
            "Importer des documents texte et archiver les PDF.",
        ) {
            showDocuments()
        }

        addCard(
            "⚙ SYSTÈME",
            "Commandes Android avec autorisations.",
        ) {
            showModuleInfo("Système", "Les actions Android seront ajoutées progressivement.")
        }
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

        addTitle("ÉTAT DU MOTEUR")

        addCard(
            "MOTEUR IA",
            "Runtime génératif GGUF non actif : inventaire des modèles uniquement.",
        ) {}

        addCard(
            "MODÈLES LOCAUX",
            "Dossier : " + orionBrain.models.directory().absolutePath + "\n" +
                orionBrain.models.installedModels().joinToString("\n") { it.name }.ifBlank { "Aucun modèle GGUF installé." },
        ) {}

        addCard(
            "IMPORTER UN MODÈLE GGUF",
            "Copier un modèle local dans le dossier privé ORION. Le runtime d'inférence reste à intégrer.",
        ) {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(picker, 204)
        }

        addCard(
            "TRAITEMENT LOCAL",
            "Architecture préparée pour une intégration locale.",
        ) {}

        addCard(
            "MÉMOIRE",
            "Historique conversationnel enregistré localement.",
        ) {
            showMemory()
        }

        addCard(
            "DOCUMENTS",
            "${documentEngine.count()} document(s) archivé(s).",
        ) {
            showDocuments()
        }

        addCard(
            "SAUVEGARDE EXPORTABLE",
            "Exporter mémoire, connaissances, documents, dictionnaires et modèles.",
        ) {
            if (orionBrain.security.isConfigured() && !orionBrain.security.isAuthenticated) {
                requestSecurityUnlock { startBackupExport() }
            } else {
                startBackupExport()
            }
        }

        addCard(
            "RESTAURER UNE SAUVEGARDE",
            "Importer une archive ORION créée précédemment. Les fichiers de même nom seront remplacés.",
        ) {
            if (orionBrain.security.isConfigured() && !orionBrain.security.isAuthenticated) {
                requestSecurityUnlock { startBackupRestore() }
            } else {
                startBackupRestore()
            }
        }

        addCard(
            "PROCHAINE ÉTAPE",
            "Intégration d'un modèle compatible avec les ressources du téléphone.",
        ) {}
    }

    // ------------------------------------------------
    // MEMORY
    // ------------------------------------------------

    private fun showMemory() {

        if (orionBrain.security.isConfigured() && !orionBrain.security.isAuthenticated) {
            requestSecurityUnlock { showMemory() }
            return
        }
        page = "MÉMOIRE"
        createBase("MÉMOIRE")

        addTitle("MÉMOIRE PERSONNELLE")
        val facts = orionBrain.memory.facts()
        if (facts.isEmpty()) {
            addCard("AUCUN FAIT MÉMORISÉ", "Dis « retiens que ... » pour enregistrer une information.") {}
        } else {
            facts.asReversed().forEach { fact ->
                addCard(fact.key, fact.value) {}
            }
        }
        addCard("BASE DE CONNAISSANCES", "${orionBrain.knowledge.count()} entrée(s) apprises. Utilise « cherche dans mes connaissances ... » pour les retrouver.") {}

        addTitle("HISTORIQUE LOCAL")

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
                    orionBrain.memory.clearConversation()

                    prefs.edit()
                        .remove("history")
                        .apply()

                    showMemory()
                }
                .show()
        }

        content.addView(clear)
    }

    // ------------------------------------------------
    // DOCUMENTS
    // ------------------------------------------------

    private fun startBackupExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "ORION_DATA_BACKUP.zip")
        }
        startActivityForResult(intent, 203)
    }

    private fun startBackupRestore() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
        }
        startActivityForResult(intent, 205)
    }

    private fun showDocuments() {
        if (orionBrain.security.isConfigured() && !orionBrain.security.isAuthenticated) {
            requestSecurityUnlock { showDocuments() }
            return
        }
        page = "DOCUMENTS"
        createBase("DOCUMENTS")
        addTitle("BIBLIOTHÈQUE LOCALE")
        addCard("IMPORTER UN DOCUMENT", "Sélectionner un fichier texte, PDF ou autre document depuis le téléphone.") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/pdf", "application/json", "application/xml"))
            }
            startActivityForResult(picker, 202)
        }
        addTitle("RECHERCHE DANS LES DOCUMENTS")
        val documentQuery = EditText(this).apply {
            hint = "Ex. : télécommunication, fibre optique..."
            setTextColor(textColor())
            setHintTextColor(Color.GRAY)
            textSize = 15f
            setSingleLine(true)
        }
        content.addView(documentQuery, LinearLayout.LayoutParams(-1, -2))
        val searchButton = makeButton("RECHERCHER")
        searchButton.setOnClickListener {
            val query = documentQuery.text.toString().trim()
            if (query.length < 2) {
                Toast.makeText(this, "Saisis au moins deux caractères.", Toast.LENGTH_SHORT).show()
            } else {
                val matches = documentEngine.search(query, 5)
                val message = if (matches.isEmpty()) {
                    "Aucun passage indexé ne correspond à cette recherche."
                } else {
                    matches.joinToString("\\n\\n────────────────\\n\\n") { result ->
                        "DOCUMENT : ${result.documentName}\\nPERTINENCE : ${result.score}\\n\\n${result.passage.take(1400)}"
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle("Résultats documentaires")
                    .setMessage(message)
                    .setPositiveButton("Fermer", null)
                    .show()
            }
        }
        content.addView(searchButton)

        val docs = documentEngine.documents()
        if (docs.isEmpty()) addCard("BIBLIOTHÈQUE VIDE", "Les documents importés apparaîtront ici.") {}
        docs.asReversed().forEach { doc ->
            addCard(doc.name, "${doc.mimeType} • ${doc.size / 1024} Ko • " + if (doc.indexed) "texte indexé" else "archivé (format non indexé)") {}
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 205 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            AlertDialog.Builder(this)
                .setTitle("Restaurer les données ORION ?")
                .setMessage("Les fichiers portant le même nom seront remplacés. Les secrets de sécurité ne sont pas importés. Continuer ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Restaurer") { _, _ ->
                    val result = backupEngine.restoreFrom(uri)
                    Toast.makeText(this, result.fold({ "Restauration terminée : $it fichier(s)." }, { "Restauration refusée : ${it.message}" }), Toast.LENGTH_LONG).show()
                    showIntelligence()
                }
                .show()
            return
        }
        if (requestCode == 204 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val imported = orionBrain.models.importModel(uri)
            Toast.makeText(this, imported?.let { "Modèle importé : ${it.name}" } ?: "Import GGUF impossible. Vérifie le format et l'espace disponible.", Toast.LENGTH_LONG).show()
            showIntelligence()
            return
        }
        if (requestCode == 203 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val result = backupEngine.exportTo(uri)
            Toast.makeText(this, result.fold({ "Sauvegarde créée : $it fichier(s)." }, { "Échec de sauvegarde : ${it.message}" }), Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode == 202 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val imported = runCatching { documentEngine.import(uri) }.getOrNull()
            Toast.makeText(this, imported?.let { "Document importé : ${it.name}" } ?: "Import impossible.", Toast.LENGTH_LONG).show()
            showDocuments()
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
            "🔐 PROTECTION DES DONNÉES",
            if (orionBrain.security.isConfigured()) {
                "Code maître configuré. Session : " + if (orionBrain.security.isAuthenticated) "déverrouillée" else "verrouillée"
            } else {
                "Aucun code maître configuré."
            }
        ) {
            showSecuritySetup()
        }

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
            "ORION ULTIMATE — Version 0.4"
        ) {}
    }

    private fun showSecuritySetup() {
        if (orionBrain.security.isConfigured()) {
            requestSecurityUnlock {
                Toast.makeText(this, "Session ORION déverrouillée.", Toast.LENGTH_SHORT).show()
                showSettings()
            }
            return
        }
        val field = EditText(this).apply {
            hint = "Créer un code maître (8 caractères minimum)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Configurer la protection ORION")
            .setMessage("Le code n'est pas enregistré en clair. Il protège l'accès à la mémoire et aux documents.")
            .setView(field)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Créer") { _, _ ->
                val configured = orionBrain.security.configureMasterSecret(field.text.toString().toCharArray())
                Toast.makeText(this, if (configured) "Protection activée." else "Code invalide ou configuration impossible.", Toast.LENGTH_LONG).show()
                showSettings()
            }
            .show()
    }

    private fun requestSecurityUnlock(onUnlocked: () -> Unit) {
        val field = EditText(this).apply {
            hint = "Code maître"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Déverrouiller ORION")
            .setView(field)
            .setCancelable(false)
            .setNegativeButton("Annuler") { _, _ -> showHome() }
            .setPositiveButton("Déverrouiller") { _, _ ->
                val valid = orionBrain.security.verifyMasterSecret(field.text.toString().toCharArray())
                if (valid) onUnlocked() else {
                    Toast.makeText(this, "Code incorrect.", Toast.LENGTH_LONG).show()
                    showHome()
                }
            }
            .show()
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

        speechRecognizer?.destroy()
        speechRecognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}
