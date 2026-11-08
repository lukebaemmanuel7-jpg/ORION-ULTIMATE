package com.orion.assistant

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.app.AlertDialog
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import com.orion.assistant.core.GgufModelStore
import com.orion.assistant.core.LlamaCppBridge
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("orion_settings", MODE_PRIVATE) }
    private val memoryPolicy by lazy { PersonalMemoryPolicy(this) }
    private val personalMemory by lazy { PersonalMemoryStore(this) }
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private val history = mutableListOf<OrionAiClient.Turn>()
    private var speech: TextToSpeech? = null
    private var requestInProgress = false
    private var dueRoutinePromptShown = false
    private var dueTaskPromptShown = false
    private val ggufStore by lazy { GgufModelStore(this) }
    private val knowledgeStore by lazy { LocalKnowledgeStore(this) }
    // COMMAND_CENTER est le thème initial ; les autres palettes restent sélectionnables et persistantes.
    private val selectedInterface: String get() = prefs.getString("orion_interface", "COMMAND_CENTER").orEmpty()
    private val cyan: Int get() = when (selectedInterface) {
        "REACTOR" -> Color.rgb(56, 232, 208)
        "STEALTH" -> Color.rgb(255, 184, 77)
        "MATRIX" -> Color.rgb(91, 255, 143)
        else -> Color.rgb(85, 223, 255)
    }
    private val backgroundColor: Int get() = when (selectedInterface) {
        "REACTOR" -> Color.rgb(3, 17, 22)
        "STEALTH" -> Color.rgb(19, 13, 8)
        "MATRIX" -> Color.rgb(3, 17, 10)
        else -> Color.rgb(2, 8, 20)
    }
    private val cardColor: Int get() = when (selectedInterface) {
        "REACTOR" -> Color.rgb(7, 31, 37)
        "STEALTH" -> Color.rgb(39, 25, 12)
        "MATRIX" -> Color.rgb(7, 34, 17)
        else -> Color.rgb(7, 23, 48)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadHistory()
        speech = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                speech?.language = Locale.FRENCH
            }
        }
        buildHome()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun panel(color: Int = cardColor, stroke: Int = cyan, radius: Float = 22f) =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(2, stroke) }

    private fun text(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun buildHome() {
        val reactorMode = selectedInterface == "REACTOR"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(backgroundColor)
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(text("ORION", 23f, cyan, true))
        val interfaceLabel = when (selectedInterface) {
            "REACTOR" -> "HOLOGRAPHIC REACTOR"
            "STEALTH" -> "STEALTH TACTICAL HUD"
            "MATRIX" -> "MATRIX NEURAL DISPLAY"
            else -> "JARVIS COMMAND CENTER"
        }
        brand.addView(text(interfaceLabel, 9f, Color.LTGRAY, true))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val modulesButton = Button(this).apply {
            text = "MODULES"
            textSize = 9f
            isAllCaps = false
            setTextColor(cyan)
            background = panel()
            setOnClickListener { showModules() }
        }
        header.addView(modulesButton, LinearLayout.LayoutParams(dp(76), dp(44)).apply { setMargins(0, 0, 5, 0) })
        val interfaceButton = Button(this).apply {
            text = "INTERFACE"
            textSize = 9f
            isAllCaps = false
            setTextColor(cyan)
            background = panel()
            setOnClickListener { showInterfaceSettings() }
        }
        header.addView(interfaceButton, LinearLayout.LayoutParams(dp(86), dp(44)).apply { setMargins(0, 0, 6, 0) })
        val settings = Button(this).apply {
            text = "⚙"
            setTextColor(cyan)
            background = panel()
            setOnClickListener { showAiSettings() }
        }
        header.addView(settings, LinearLayout.LayoutParams(dp(48), dp(44)))
        root.addView(header)

        val dashboard = OrionDashboardView(this, selectedInterface)
        root.addView(dashboard, LinearLayout.LayoutParams(-1, dp(214)).apply { setMargins(0, dp(8), 0, dp(7)) })

        status = text("●  INITIALISATION DU CENTRE DE COMMANDE", 10f, Color.rgb(255, 195, 90), true)
        status.setPadding(3, 5, 3, 7)
        root.addView(status)

        val rowOne = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quickButton(rowOne, "APPLICATIONS") { showApps() }
        quickButton(rowOne, "WI-FI") { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        quickButton(rowOne, "ÉTAT SYSTÈME") { showCommandCenterModule() }
        root.addView(rowOne)
        val rowTwo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quickButton(rowTwo, "MÉMOIRE") { showMemory() }
        quickButton(rowTwo, "MOTEUR GGUF") { showLocalModelSettings() }
        quickButton(rowTwo, "INTERFACES") { showInterfaceSettings() }
        root.addView(rowTwo)

        scroll = ScrollView(this).apply { isFillViewport = false }
        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 6, 0, 6) }
        scroll.addView(messages)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, dp(5), 0, dp(5)) })
        history.takeLast(30).forEach { addBubble(if (it.role == "user") "VOUS" else "ORION", it.content) }

        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "Donne une instruction à ORION…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
            maxLines = 3
            background = panel()
            setPadding(13, 9, 13, 9)
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val voice = Button(this).apply {
            text = "🎙"
            isAllCaps = false
            setTextColor(cyan)
            background = panel()
            setOnClickListener { startVoiceInput() }
        }
        composer.addView(voice, LinearLayout.LayoutParams(dp(48), dp(52)).apply { setMargins(dp(5), 0, 0, 0) })
        val send = Button(this).apply {
            text = "ENVOYER"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = panel(Color.rgb(0, 95, 155))
            setOnClickListener { sendMessage() }
        }
        composer.addView(send, LinearLayout.LayoutParams(-2, dp(52)).apply { setMargins(dp(6), 0, 0, 0) })
        root.addView(composer)
        setContentView(root)
        if (history.isEmpty()) addBubble("ORION", "Centre de commande prêt. Configure le moteur IA dans ⚙ pour activer la compréhension et le raisonnement.")
        refreshStatus()
    }

    private fun quickButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val b = Button(this).apply {
            text = label
            textSize = 9f
            isAllCaps = false
            setTextColor(cyan)
            background = panel()
            setOnClickListener { action() }
        }
        parent.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
    }

    private fun addBubble(who: String, body: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(13, 10, 13, 10)
            background = panel(if (who == "VOUS") Color.rgb(7, 48, 83) else cardColor,
                if (who == "VOUS") Color.rgb(29, 131, 201) else Color.rgb(24, 100, 160), 18f)
        }
        card.addView(text(who, 11f, cyan, true))
        card.addView(text(body, 14f).apply { setPadding(0, 5, 0, 0) })
        messages.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 4, 0, 4) })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun sendMessage() {
        val message = input.text.toString().trim()
        if (message.isEmpty()) return
        if (requestInProgress) {
            Toast.makeText(this, "ORION traite déjà une demande. Patiente un instant.", Toast.LENGTH_SHORT).show()
            return
        }
        requestInProgress = true
        input.setText("")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
        addBubble("VOUS", message)
        history += OrionAiClient.Turn("user", message)
        saveHistory()

        // Routage local des demandes de navigation : aucun appel au LLM n'est nécessaire.
        val destination = detectModuleIntent(message)
        if (destination != null) {
            val (label, action) = destination
            val answer = "Je t'oriente vers le module $label."
            history += OrionAiClient.Turn("assistant", answer)
            saveHistory()
            addBubble("ORION • ORCHESTRATION", answer)
            status.text = "●  MODULE : ${label.uppercase(Locale.getDefault())}"
            action()
            requestInProgress = false
            return
        }

        // Ouverture d'application : commande locale, avec confirmation obligatoire.
        val appName = detectLocalAppIntent(message)
        if (appName != null) {
            AlertDialog.Builder(this)
                .setTitle("CONFIRMER L’OUVERTURE")
                .setMessage("ORION va rechercher l’application portant exactement le nom « $appName » et l’ouvrir. Continuer ?")
                .setNegativeButton("ANNULER") { _, _ -> requestInProgress = false }
                .setPositiveButton("CONFIRMER") { _, _ ->
                    val action = org.json.JSONObject().put("type", "open_app").put("app", appName)
                    val result = OrionActionExecutor(this).executeIfRequested(action, message)
                        ?: "Commande non reconnue. Vérifie le nom exact de l’application."
                    history += OrionAiClient.Turn("assistant", result)
                    saveHistory()
                    addBubble("ORION • ACTION LOCALE", result)
                    status.text = "●  ACTION ANDROID"
                    requestInProgress = false
                }
                .setOnCancelListener { requestInProgress = false }
                .show()
            return
        }

        status.text = "●  ORION ANALYSE VOTRE DEMANDE…"

        worker.execute {
            try {
                val memoryAnswer = processMemoryCommand(message)
                if (memoryAnswer != null) {
                    history += OrionAiClient.Turn("assistant", memoryAnswer)
                    saveHistory()
                    runOnUiThread {
                        addBubble("ORION", memoryAnswer)
                        speakIfEnabled(memoryAnswer)
                        status.text = "●  MÉMOIRE LOCALE"
                    }
                    return@execute
                }
                if (prefs.getString("ai_mode", "LOCAL") == "LOCAL") {
                    // Les commandes système explicites ne doivent pas attendre le chargement du LLM.
                    val localAction = localSettingsAction(message)
                    if (localAction != null) {
                        val actionAnswer = OrionActionExecutor(this).executeIfRequested(localAction, message)
                        if (actionAnswer != null) {
                            history += OrionAiClient.Turn("assistant", actionAnswer)
                            saveHistory()
                            runOnUiThread {
                                addBubble("ORION", actionAnswer)
                                status.text = "●  COMMANDE ANDROID EXÉCUTÉE"
                            }
                            return@execute
                        }
                    }
                    val modelFile = ggufStore.activeFile() ?: throw IllegalStateException("Importe d'abord un modèle GGUF dans le module GGUF.")
                    val bridge = LlamaCppBridge.shared
                    runOnUiThread { status.text = "●  CHARGEMENT DU MODÈLE GGUF…" }
                    ensureLocalModelLoaded(modelFile, bridge)
                    runOnUiThread { status.text = "●  GÉNÉRATION DE LA RÉPONSE…" }
                    val localPrompt = buildLocalPrompt()
                    val generatedAnswer = bridge.generate(localPrompt, 48)
                    val actionMessage = OrionActionExecutor(this)
                        .executeIfRequested(localSettingsAction(message), message)
                    val answer = if (actionMessage != null) "$generatedAnswer\\n\\n$actionMessage" else generatedAnswer
                    history += OrionAiClient.Turn("assistant", answer)
                    saveHistory()
                    runOnUiThread {
                        addBubble("ORION • IA LOCALE", answer)
                        speakIfEnabled(answer)
                        status.text = "●  MOTEUR GGUF LOCAL ACTIF"
                    }
                    return@execute
                }
                val endpoint = prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).orEmpty()
                val model = prefs.getString("ai_model", DEFAULT_AI_MODEL).orEmpty()
                val key = SecretStore.get(this)
                if (endpoint.isBlank() || model.isBlank()) {
                    throw IllegalStateException("Configure l'adresse du moteur et le nom du modèle dans ⚙.")
                }
                if (key.isBlank()) {
                    throw IllegalStateException("Ajoute ta clé API OpenAI dans ⚙ pour activer le moteur connecté.")
                }
                val requestTurns = mutableListOf<OrionAiClient.Turn>()
                if (memoryPolicy.isEnabled()) {
                    val saved = personalMemory.latest(12)
                    if (saved.isNotEmpty()) {
                        requestTurns += OrionAiClient.Turn(
                            "system",
                            "SOUVENIRS PERSONNELS EXPLICITEMENT ENREGISTRÉS PAR L'UTILISATEUR (à utiliser seulement s'ils sont pertinents) :\n" +
                                saved.joinToString("\n• ", prefix = "• ").take(3500)
                        )
                    }
                }
                requestTurns += history.takeLast(24)
                val result = OrionAiClient.respond(endpoint, model, key, requestTurns)
                val actionMessage = OrionActionExecutor(this).executeIfRequested(result.action, message)
                val answer = if (actionMessage != null) "${result.answer}\n\n$actionMessage" else result.answer
                history += OrionAiClient.Turn("assistant", answer)
                saveHistory()
                runOnUiThread {
                    addBubble("ORION", answer)
                    speakIfEnabled(answer)
                    status.text = "●  IA CONNECTÉE"
                }
            } catch (e: Exception) {
                val error = e.message ?: e.javaClass.simpleName.ifBlank { "Erreur inconnue" }
                history += OrionAiClient.Turn("assistant", "Diagnostic : $error")
                saveHistory()
                runOnUiThread {
                    addBubble("ORION • DIAGNOSTIC", "Traitement interrompu : $error")
                    status.text = "●  ÉCHEC DU MOTEUR — VOIR LE DIAGNOSTIC"
                    status.setTextColor(Color.rgb(255, 120, 100))
                }
            } finally {
                runOnUiThread { requestInProgress = false }
            }
        }
    }

    /**
     * Actions hors-ligne volontairement limitées aux réglages Android non sensibles.
     * Une formulation impérative explicite est exigée avant d'ouvrir un écran système.
     */
    /**
     * Route les demandes de navigation clairement formulées vers les modules locaux.
     * Les requêtes ambiguës restent traitées par le moteur conversationnel.
     */
    private fun detectModuleIntent(raw: String): Pair<String, () -> Unit>? {
        val command = normalizeMemoryCommand(raw)
        val explicit = Regex("^(ouvre|ouvrir|affiche|afficher|va dans|aller dans|montre|montrer|accede a|acceder a|lance le module)\\b")
            .containsMatchIn(command)
        if (!explicit) return null

        return when {
            command.contains("memoire") || command.contains("souvenir") ->
                "Mémoire" to { showMemory() }
            command.contains("connaissance") || command.contains("document") || command.contains("bibliotheque") ->
                "Connaissances" to { showKnowledgeModule() }
            command.contains("mission") || command.contains("projet") ->
                "Centre de missions" to { showMissionsModule() }
            command.contains("tache") || command.contains("todo") ->
                "Gestionnaire de tâches" to { showTasksModule() }
            command.contains("routine") || command.contains("automatisation") || command.contains("planning") ->
                "Automatisations" to { showRoutinesModule() }
            command.contains("voix") || command.contains("vocal") || command.contains("reconnaissance") ->
                "Centre vocal" to { showVoiceModule() }
            command.contains("gguf") || command.contains("modele") || command.contains("moteur ia") ->
                "Moteur IA local" to { showLocalModelSettings() }
            command.contains("confidentialite") || command.contains("securite") ->
                "Confidentialité et sécurité" to { showPrivacyModule() }
            command.contains("apparence") || command.contains("interface") || command.contains("theme") ->
                "Personnalisation" to { showInterfaceSettings() }
            command.contains("etat systeme") || command.contains("diagnostic") || command.contains("tableau de bord") ->
                "État système" to { showCommandCenterModule() }
            command.contains("action android") || command.contains("reglages android") ->
                "Actions Android" to { showAndroidActions() }
            command.contains("module") || command.contains("centre de commande") ->
                "Centre des modules" to { showModules() }
            else -> null
        }
    }

    /**
     * Détecte uniquement une demande explicite d'ouverture d'application.
     * Le lancement reste soumis à confirmation et à une correspondance exacte du nom visible.
     */
    private fun detectLocalAppIntent(raw: String): String? {
        var command = normalizeMemoryCommand(raw)
        val verb = Regex("^(?:s il te plait )?(?:peux tu )?(?:ouvre|ouvrir|lance|lancer|demarre|demarrer)\\b")
        if (!verb.containsMatchIn(command)) return null
        command = command.replace(verb, "").trim()
        command = command.replace(Regex("^(?:l application|application|l app|app)\\s+"), "").trim()
        command = command.trim().trimEnd('.', '!', '?', ',')
        if (command.isBlank() || command.length > 80) return null
        // Écarter les demandes de réglages déjà traitées par le routeur système.
        if (command in setOf("wifi", "wi fi", "bluetooth", "parametres", "reglages", "systeme")) return null
        return command
    }

    private fun localSettingsAction(raw: String): org.json.JSONObject? {
        val command = normalizeMemoryCommand(raw)
        if (!Regex("^(ouvre|ouvrir|lance|lancer|demarre|demarrer)\\b").containsMatchIn(command)) return null
        val target = when {
            command.contains("wifi") || command.contains("wi fi") -> "wifi"
            command.contains("bluetooth") -> "bluetooth"
            command.contains("parametres") || command.contains("reglages") ||
                command.contains("parametre systeme") || command.contains("systeme") -> "system"
            else -> return null
        }
        return org.json.JSONObject().put("type", "open_settings").put("target", target)
    }

    /**
     * Construit un prompt court pour le contexte 512 tokens des téléphones modestes.
     * La question actuelle est ajoutée en dernier et n'est jamais sacrifiée au profit
     * d'anciens échanges ou de souvenirs.
     */
    private fun buildLocalPrompt(): String {
        val currentQuestion = history.lastOrNull { it.role == "user" }?.content.orEmpty().takeLast(320)
        val previousTurns = history.dropLast(if (history.lastOrNull()?.role == "user") 1 else 0)
            .takeLast(2)
        val memories = if (memoryPolicy.isEnabled()) personalMemory.latest(2)
            .joinToString("; ").take(80) else ""
        val knowledge = knowledgeStore.search(currentQuestion, 2)
        return buildString {
            // Garder le début du prompt : le couper supprimait le rôle système et le format Qwen.
            append("<|im_start|>system\nTu es ORION, assistant francophone. Réponds clairement, utilement et honnêtement.\n")
            if (memories.isNotBlank()) append("Mémoire utile : ").append(memories).append("\n")
            knowledge.forEach { (name, excerpt) ->
                append("Extrait du document « ").append(name).append(" » : ")
                    .append(excerpt.take(300)).append("\n")
            }
            previousTurns.forEach { turn ->
                val role = if (turn.role == "user") "user" else "assistant"
                append("<|im_start|>").append(role).append("\n")
                    .append(turn.content.takeLast(55)).append("<|im_end|>\n")
            }
            append("<|im_end|>\n<|im_start|>user\n")
                .append(currentQuestion).append("<|im_end|>\n<|im_start|>assistant\n")
        }
    }
    private fun showLocalModelSettings() {
        val model = ggufStore.activeFile()
        val localToggle = CheckBox(this).apply {
            text = "Utiliser le moteur local (sans API)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        }
        val nativeState = if (LlamaCppBridge.available) "disponible" else "INDISPONIBLE"
        val bridge = LlamaCppBridge.shared
        val loaded = model != null && bridge.isLoaded(model.absolutePath)
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val ramMb = memoryInfo.availMem / (1024 * 1024)
        val modelInfo = if (model == null) "Aucun modèle importé." else
            "Modèle : ${model.name}\nTaille : ${model.length() / (1024 * 1024)} Mo\nFichier : ${model.absolutePath}"
        val engineState = when {
            !LlamaCppBridge.available -> "BIBLIOTHÈQUE NATIVE INDISPONIBLE"
            model == null -> "MODÈLE GGUF ABSENT"
            loaded -> "MODÈLE CHARGÉ EN MÉMOIRE — PRÊT"
            else -> "MODÈLE IMPORTÉ — PAS ENCORE CHARGÉ"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 8)
            addView(text("$modelInfo\nBibliothèque native : $nativeState\nÉtat réel : $engineState\nRAM disponible : ${ramMb} Mo", 13f, Color.LTGRAY))
            addView(localToggle)
            addView(text("Le modèle est chargé à la première demande ou avec le bouton ACTIVER après import. Si une demande reste bloquée, le statut de traitement permettra de distinguer chargement et génération.", 12f, Color.LTGRAY))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("MOTEUR IA LOCAL — GGUF")
            .setView(box)
            .setPositiveButton("ENREGISTRER", null)
            .setNeutralButton("IMPORTER UN GGUF", null)
            .setNegativeButton("FERMER", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (localToggle.isChecked && ggufStore.activeFile() == null) {
                    Toast.makeText(this, "Importe d'abord un modèle GGUF.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                prefs.edit().putString("ai_mode", if (localToggle.isChecked) "LOCAL" else "ONLINE").apply()
                refreshStatus()
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(pick, REQUEST_GGUF_IMPORT)
            }
        }
        dialog.show()
    }

    private fun importGguf(uri: Uri) {
        status.text = "●  IMPORTATION DU MODÈLE GGUF…"
        worker.execute {
            try {
                val file = ggufStore.import(uri)
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("Modèle importé")
                        .setMessage("${file.name}\n${file.length() / (1024 * 1024)} Mo\n\nVeux-tu activer le moteur local ?")
                        .setPositiveButton("ACTIVER") { _, _ ->
                            prefs.edit().putString("ai_mode", "LOCAL").apply()
                            loadLocalModel(file.absolutePath)
                        }
                        .setNegativeButton("PLUS TARD", null)
                        .show()
                    status.text = "●  MODÈLE GGUF IMPORTÉ"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "●  IMPORT GGUF ÉCHOUÉ"
                    Toast.makeText(this, e.message ?: "Erreur d'importation.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun ensureLocalModelLoaded(modelFile: java.io.File, bridge: LlamaCppBridge = LlamaCppBridge.shared) {
        if (bridge.isLoaded(modelFile.absolutePath)) return
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val required = modelFile.length() + 450L * 1024 * 1024
        check(memoryInfo.availMem > required) {
            "Mémoire vive disponible insuffisante pour ce modèle. Ferme les applications inutilisées ou choisis un GGUF plus petit."
        }
        check(bridge.load(modelFile.absolutePath, 512)) {
            "Le modèle n'a pas pu être chargé par llama.cpp. Vérifie sa compatibilité et la mémoire disponible."
        }
    }

    private fun loadLocalModel(path: String) {
        status.text = "●  CHARGEMENT DU MODÈLE LOCAL…"
        worker.execute {
            try {
                val modelFile = java.io.File(path)
                ensureLocalModelLoaded(modelFile)
                runOnUiThread {
                    status.text = "●  MOTEUR GGUF LOCAL ACTIF"
                    Toast.makeText(this, "Moteur local prêt.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "●  MOTEUR LOCAL INDISPONIBLE"
                    Toast.makeText(this, e.message ?: "Erreur de chargement.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showInterfaceSettings() {
        val modes = arrayOf("COMMAND_CENTER", "REACTOR", "STEALTH", "MATRIX")
        val choices = arrayOf(
            "JARVIS COMMAND CENTER — bleu holographique (par défaut)",
            "RÉACTEUR HOLOGRAPHIQUE — cyan énergétique",
            "STEALTH TACTICAL HUD — ambre tactique",
            "MATRIX NEURAL DISPLAY — vert numérique"
        )
        val selected = modes.indexOf(selectedInterface).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("CHOISIR L'INTERFACE ORION")
            .setSingleChoiceItems(choices, selected) { dialog, which ->
                prefs.edit().putString("orion_interface", modes[which]).apply()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton("FERMER", null)
            .show()
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 0, 20, 0) }
        val voiceToggle = CheckBox(this).apply {
            text = "Lire les réponses à voix haute"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("voice_read_aloud", false)
        }
        box.addView(voiceToggle)
        val memoryToggle = CheckBox(this).apply {
            text = "Activer la mémoire personnelle (souvenirs uniquement sur demande explicite)"
            setTextColor(Color.WHITE)
            isChecked = memoryPolicy.isEnabled()
        }
        box.addView(memoryToggle)
        fun field(hintText: String, value: String, secret: Boolean = false): EditText {
            val edit = EditText(this).apply {
                hint = hintText; setText(value); textSize = 14f
                if (secret) inputType = 129
            }
            box.addView(edit)
            return edit
        }
        val endpoint = field("URL API Chat Completions (OpenAI préconfiguré)", prefs.getString("ai_endpoint", "https://api.openai.com/v1/chat/completions").orEmpty())
        val model = field("Modèle OpenAI (gpt-5.6-terra préconfiguré)", prefs.getString("ai_model", "gpt-5.6-terra").orEmpty())
        val key = field("Clé API OpenAI (obligatoire pour le moteur connecté)", SecretStore.get(this), true)
        AlertDialog.Builder(this)
            .setTitle("CONFIGURATION DU MOTEUR IA CONNECTÉ")
            .setMessage("Le mode local reste prioritaire et fonctionne sans clé API après import d’un modèle GGUF. Tu peux configurer ici un fournisseur distant compatible avec l’API Chat Completions. L’adresse, le modèle et la clé sont facultatifs tant que tu utilises le mode local. Les appels distants peuvent entraîner des frais selon le fournisseur.")
            .setView(box)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                prefs.edit().putString("ai_endpoint", endpoint.text.toString().trim())
                    .putString("ai_model", model.text.toString().trim())
                    .remove("ai_key").apply()
                SecretStore.put(this, key.text.toString())
                memoryPolicy.setEnabled(memoryToggle.isChecked)
                prefs.edit().putBoolean("voice_read_aloud", voiceToggle.isChecked).apply()
                refreshStatus()
                Toast.makeText(this, "Configuration enregistrée", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("ANNULER", null)
            .show()
    }

    private fun processMemoryCommand(raw: String): String? {
        val normalized = normalizeMemoryCommand(raw)

        val rememberPattern = Regex(
            "^(souviens[- ]toi que|retiens que|mémorise que|memorise que|n['’]oublie pas que)\\s*",
            RegexOption.IGNORE_CASE
        )
        val rememberMatch = rememberPattern.find(raw)
        if (rememberMatch != null) {
            val fact = raw.substring(rememberMatch.range.last + 1).trim()
            val rejection = memoryPolicy.validate(fact)
            if (rejection != null) return rejection
            val id = personalMemory.remember(fact)
            return if (id > 0L) "Souvenir enregistré localement et chiffré. Tu peux le consulter ou le supprimer dans le module MÉMOIRE."
                else "Je n'ai pas pu enregistrer ce souvenir sur cet appareil."
        }

        if (normalized.startsWith("qu est ce que tu sais de ") || normalized.startsWith("que sais tu de ")) {
            val query = raw.replace(
                Regex("(?i)^(qu.?est-ce que tu sais de|que sais-tu de|que sais tu de)\\s*"),
                ""
            ).trim()
            if (query.isBlank()) return "Précise le sujet que tu veux retrouver dans ta mémoire."
            val found = personalMemory.search(query)
            return if (found.isEmpty()) "Je n'ai trouvé aucun souvenir correspondant à « $query »."
                else "Voici les souvenirs correspondants :\n• " + found.joinToString("\n• ")
        }

        val forgetPattern = Regex(
            "^(oublie|supprime de ma mémoire|supprime de ma memoire|efface de ma mémoire|efface de ma memoire)\\s*",
            RegexOption.IGNORE_CASE
        )
        val forgetMatch = forgetPattern.find(raw)
        if (forgetMatch != null) {
            val query = raw.substring(forgetMatch.range.last + 1).trim()
            if (query.isBlank()) return "Précise quel souvenir tu veux oublier."
            val removed = personalMemory.forget(query)
            return if (removed > 0) "$removed souvenir(s) supprimé(s) de la mémoire locale."
                else "Aucun souvenir correspondant n'a été trouvé."
        }

        if (normalized in setOf("ma memoire", "mes souvenirs", "qu est ce que tu te rappelles")) {
            val found = personalMemory.latest(15)
            return if (found.isEmpty()) "Ma mémoire personnelle est vide. Tu peux dire : « Souviens-toi que… » après avoir activé la mémoire dans les réglages."
                else "Voici mes souvenirs récents :\n• " + found.joinToString("\n• ")
        }

        if (normalized.contains("combien de souvenirs") || normalized == "etat de la memoire") {
            return "La mémoire personnelle contient ${personalMemory.count()} souvenir(s)."
        }
        return null
    }

    private fun normalizeMemoryCommand(value: String): String =
        java.text.Normalizer.normalize(value.lowercase(Locale.FRENCH), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun showMemory() {
        val entries = personalMemory.latest(30)
        val dialog = AlertDialog.Builder(this)
            .setTitle("MÉMOIRE PERSONNELLE — ${personalMemory.count()}")
            .setPositiveButton("FERMER", null)
            .setNeutralButton("TOUT EFFACER") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Effacer tous les souvenirs ?")
                    .setMessage("Cette suppression est définitive pour la mémoire personnelle locale. L'historique des conversations n'est pas concerné.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("EFFACER") { _, _ ->
                        val removed = personalMemory.clearAll()
                        Toast.makeText(this, "$removed souvenir(s) supprimé(s).", Toast.LENGTH_SHORT).show()
                        showMemory()
                    }
                    .show()
            }
        if (entries.isEmpty()) {
            dialog.setMessage("Aucun souvenir enregistré. ORION n'enregistre que les informations que tu demandes explicitement de retenir.")
        } else {
            dialog.setItems(entries.map { it.take(90) }.toTypedArray()) { _, index ->
                val selected = entries[index]
                AlertDialog.Builder(this)
                    .setTitle("SOUVENIR ENREGISTRÉ")
                    .setMessage(selected)
                    .setNegativeButton("FERMER", null)
                    .setPositiveButton("SUPPRIMER CE SOUVENIR") { _, _ ->
                        val removed = personalMemory.deleteExact(selected)
                        Toast.makeText(this, if (removed) "Souvenir supprimé." else "Ce souvenir n'a pas pu être supprimé.", Toast.LENGTH_SHORT).show()
                        showMemory()
                    }
                    .show()
            }
        }
        dialog.show()
    }

    private fun commandCenterReport(): String {
        val activityManager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val totalRamMb = memory.totalMem / (1024 * 1024)
        val freeRamMb = memory.availMem / (1024 * 1024)
        val usedRamMb = (memory.totalMem - memory.availMem).coerceAtLeast(0) / (1024 * 1024)
        val storage = StatFs(filesDir.absolutePath)
        val totalStorageMb = storage.totalBytes / (1024 * 1024)
        val freeStorageMb = storage.availableBytes / (1024 * 1024)
        val batteryManager = getSystemService(BATTERY_SERVICE) as BatteryManager
        val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val modelFile = ggufStore.activeFile()
        val native = LlamaCppBridge.available
        val loaded = modelFile != null && native && LlamaCppBridge.shared.isLoaded(modelFile.absolutePath)
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val engine = when {
            !localMode -> "Mode connecté sélectionné"
            !native -> "Bibliothèque native indisponible"
            modelFile == null -> "Aucun modèle GGUF importé"
            loaded -> "Modèle chargé en mémoire"
            else -> "Modèle importé, chargement à la demande"
        }
        val docs = runCatching { knowledgeStore.list().size }.getOrDefault(0)
        val memories = runCatching { personalMemory.count() }.getOrDefault(0)
        val batteryText = if (battery in 0..100) "$battery %" else "Indisponible"
        return buildString {
            append("APPAREIL\n")
            append("${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\n")
            append("RESSOURCES\n")
            append("RAM utilisée estimée : ${usedRamMb} Mo / ${totalRamMb} Mo\n")
            append("RAM disponible : ${freeRamMb} Mo\n")
            append("Stockage de la zone application : ${freeStorageMb} Mo libres / ${totalStorageMb} Mo\n")
            append("Batterie : $batteryText\n\n")
            append("INTELLIGENCE ORION\n")
            append("Mode : ${if (localMode) "local" else "connecté"}\n")
            append("Bibliothèque native : ${if (native) "disponible" else "indisponible"}\n")
            append("Moteur : $engine\n")
            append("Modèle : ${modelFile?.name ?: "aucun"}")
            if (modelFile != null) append(" (${modelFile.length() / (1024 * 1024)} Mo)")
            append("\n\nDONNÉES LOCALES\n")
            append("Souvenirs : $memories\n")
            append("Documents : $docs / 20\n")
            append("Messages en mémoire de session : ${history.size}\n")
            append("Lecture vocale : ${if (prefs.getBoolean("voice_read_aloud", false)) "activée" else "désactivée"}")
        }
    }

    private fun showCommandCenterModule() {
        val report = text(commandCenterReport(), 13f, Color.LTGRAY).apply {
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        val scrollReport = ScrollView(this).apply {
            addView(report)
            isFillViewport = true
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("ORION • ÉTAT DU SYSTÈME")
            .setView(scrollReport)
            .setPositiveButton("FERMER", null)
            .setNeutralButton("ACTUALISER", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                report.text = commandCenterReport()
                Toast.makeText(this, "État du système actualisé.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun refreshStatus() {
        val configured = !prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).isNullOrBlank() &&
            !prefs.getString("ai_model", DEFAULT_AI_MODEL).isNullOrBlank() && SecretStore.get(this).isNotBlank()
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val model = ggufStore.activeFile()
        val nativeReady = LlamaCppBridge.available
        val loaded = model != null && nativeReady && LlamaCppBridge.shared.isLoaded(model.absolutePath)
        status.text = when {
            localMode && !nativeReady -> "●  BIBLIOTHÈQUE GGUF INDISPONIBLE"
            localMode && model == null -> "●  MODÈLE GGUF REQUIS"
            localMode && loaded -> "●  MOTEUR GGUF ACTIF — MODÈLE CHARGÉ"
            localMode -> "●  MODÈLE GGUF IMPORTÉ — EN ATTENTE DE CHARGEMENT"
            configured -> "●  MOTEUR IA CONFIGURÉ — PRÊT À COMMUNIQUER"
            else -> "●  CŒUR ORION — CONFIGURATION REQUISE"
        }
        status.setTextColor(if ((localMode && nativeReady && model != null) || (!localMode && configured)) Color.rgb(80, 240, 170) else Color.rgb(255, 195, 90))
    }

    private fun showModules() {
        val entries = OrionModuleRegistry.modules
        fun stateLabel(id: String, state: OrionModuleState): String {
            if (id == "local_model") {
                val model = ggufStore.activeFile()
                val loaded = model != null && LlamaCppBridge.available &&
                    LlamaCppBridge.shared.isLoaded(model.absolutePath)
                return when {
                    !LlamaCppBridge.available -> "Bibliothèque native indisponible"
                    model == null -> "Modèle à importer"
                    loaded -> "Prêt — modèle chargé"
                    else -> "Modèle importé — chargement à la demande"
                }
            }
            return when (state) {
                OrionModuleState.DISABLED -> "Désactivé"
                OrionModuleState.READY -> "Prêt"
                OrionModuleState.RUNNING -> "En cours"
                OrionModuleState.NEEDS_PERMISSION -> "Permission au premier usage"
                OrionModuleState.NEEDS_CONFIGURATION -> "Configuration nécessaire"
                OrionModuleState.ERROR -> "Erreur — diagnostic requis"
            }
        }
        val labels = entries.map { module ->
            "${module.title}\n${module.subtitle} • ${stateLabel(module.id, module.state)}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("ORION • CENTRE DES MODULES")
            .setItems(labels) { _, index ->
                when (entries[index].id) {
                    "assistant" -> {
                        input.requestFocus()
                        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                            .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                    }
                    "local_model" -> showLocalModelSettings()
                    "diagnostics" -> showCommandCenterModule()
                    "memory" -> showMemory()
                    "voice" -> showVoiceModule()
                    "android_actions" -> showAndroidActions()
                    "appearance" -> showInterfaceSettings()
                    "privacy" -> showPrivacyModule()
                    "knowledge" -> showKnowledgeModule()
                    "tasks" -> showTasksModule()
                    "missions" -> showMissionsModule()
                    "routines" -> showRoutinesModule()
                }
            }
            .setNegativeButton("FERMER", null)
            .show()
    }

    private fun showVoiceModule() {
        val enabled = CheckBox(this).apply {
            text = "Lire automatiquement les réponses d'ORION"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("voice_read_aloud", false)
        }
        val engineStatus = when {
            speech == null -> "Synthèse vocale en cours d'initialisation ou indisponible."
            else -> "Synthèse vocale Android initialisée. La qualité et la voix dépendent des services installés sur le téléphone."
        }
        val info = text(
            "COMMANDES VOCALES\n\n" +
                "• Reconnaissance : utilise le service vocal Android disponible.\n" +
                "• Lecture : ORION peut prononcer ses réponses en français.\n" +
                "• Le mot de réveil permanent n'est pas encore activé.\n\n" +
                engineStatus,
            13f, Color.LTGRAY
        )
        var voiceDialog: AlertDialog? = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(8))
            addView(enabled)
            addView(info)
            addView(Button(this@MainActivity).apply {
                text = "LANCER LA RECONNAISSANCE VOCALE"
                isAllCaps = false
                setTextColor(cyan)
                background = panel()
                setOnClickListener {
                    voiceDialog?.dismiss()
                    startVoiceInput()
                }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("ORION • CENTRE VOCAL")
            .setView(content)
            .setPositiveButton("ENREGISTRER", null)
            .setNeutralButton("TESTER LA VOIX", null)
            .setNegativeButton("FERMER", null)
            .create()
        voiceDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                prefs.edit().putBoolean("voice_read_aloud", enabled.isChecked).apply()
                Toast.makeText(this, "Préférences vocales enregistrées.", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val engine = speech
                if (engine == null) {
                    Toast.makeText(this, "Le service vocal n'est pas encore prêt.", Toast.LENGTH_LONG).show()
                } else {
                    engine.language = Locale.FRENCH
                    engine.speak(
                        "Bonjour. Le centre vocal ORION fonctionne.",
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "orion-voice-test"
                    )
                }
            }
        }
        dialog.show()
    }

    private fun showAndroidActions() {
        val actions = arrayOf("Ouvrir les réglages Wi-Fi", "Ouvrir les réglages Bluetooth", "Ouvrir les réglages système")
        AlertDialog.Builder(this)
            .setTitle("ACTIONS ANDROID AUTORISÉES")
            .setItems(actions) { _, index ->
                val action = when (index) {
                    0 -> Settings.ACTION_WIFI_SETTINGS
                    1 -> Settings.ACTION_BLUETOOTH_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                runCatching { startActivity(Intent(action)) }
                    .onFailure { Toast.makeText(this, "Action indisponible : ${it.message}", Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton("ANNULER", null)
            .show()
    }

    private fun showPrivacyModule() {
        val model = ggufStore.activeFile()
        val modelInfo = model?.let { "${it.name} • ${it.length() / (1024 * 1024)} Mo" } ?: "Aucun modèle GGUF importé"
        AlertDialog.Builder(this)
            .setTitle("CONFIDENTIALITÉ & SÉCURITÉ")
            .setMessage(
                "• Le modèle GGUF sélectionné est exécuté localement.\n" +
                "• La mémoire personnelle est stockée localement et chiffrée.\n" +
                "• Les fonctions réseau restent facultatives.\n" +
                "• Les actions Android disponibles ouvrent les panneaux système ; elles ne modifient pas les réglages en silence.\n\n" +
                "Modèle : $modelInfo\n\n" +
                "Les connexions externes et les permissions supplémentaires devront être activées explicitement."
            )
            .setPositiveButton("COMPRIS", null)
            .show()
    }


    private fun showKnowledgeModule() {
        val docs = knowledgeStore.list().sortedBy { it.name.lowercase() }
        val labels = if (docs.isEmpty()) arrayOf("Aucun document importé") else
            docs.map { "▤  ${it.name}" }.toTypedArray()
        val builder = AlertDialog.Builder(this)
            .setTitle("BIBLIOTHÈQUE LOCALE • ${docs.size}/20")
            .setItems(labels) { _, index ->
                if (docs.isNotEmpty()) showKnowledgeDocument(docs[index].id)
            }
            .setPositiveButton("RECHERCHER") { _, _ -> promptKnowledgeSearch() }
            .setNeutralButton("IMPORTER") { _, _ ->
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/*"
                }
                startActivityForResult(pick, REQUEST_KNOWLEDGE_IMPORT)
            }
        if (docs.isNotEmpty()) {
            builder.setNegativeButton("EFFACER TOUT") { _, _ ->
                AlertDialog.Builder(this).setTitle("Effacer la bibliothèque ?")
                    .setMessage("Les ${docs.size} documents seront supprimés du stockage local chiffré.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("EFFACER") { _, _ ->
                        val count = knowledgeStore.clear()
                        Toast.makeText(this, "$count document(s) supprimé(s).", Toast.LENGTH_SHORT).show()
                        showKnowledgeModule()
                    }.show()
            }
        } else {
            builder.setNegativeButton("FERMER", null)
        }
        builder.show()
    }

    private fun promptKnowledgeSearch() {
        val input = android.widget.EditText(this).apply {
            hint = "Ex. : réseau, électronique, cours..."
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("RECHERCHE DANS LES DOCUMENTS")
            .setMessage("ORION recherche les passages pertinents dans les textes importés.")
            .setView(input)
            .setNegativeButton("ANNULER", null)
            .setPositiveButton("RECHERCHER") { _, _ ->
                val query = input.text.toString().trim()
                if (query.isBlank()) {
                    Toast.makeText(this, "Saisis un terme de recherche.", Toast.LENGTH_SHORT).show()
                } else {
                    val hits = knowledgeStore.search(query, 10)
                    val message = if (hits.isEmpty()) "Aucun passage correspondant dans la bibliothèque." else
                        hits.mapIndexed { index, hit ->
                            "${index + 1}. ${hit.first}\\n\\n…${hit.second.take(620)}…"
                        }.joinToString("\\n\\n────────────────\\n\\n")
                    AlertDialog.Builder(this)
                        .setTitle("RÉSULTATS • ${hits.size}")
                        .setMessage(message)
                        .setPositiveButton("FERMER", null)
                        .setNeutralButton("BIBLIOTHÈQUE") { _, _ -> showKnowledgeModule() }
                        .show()
                }
            }.show()
    }

    private fun showKnowledgeDocument(id: String) {
        val selected = knowledgeStore.get(id) ?: run {
            Toast.makeText(this, "Document indisponible.", Toast.LENGTH_SHORT).show()
            showKnowledgeModule()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(selected.name)
            .setMessage(selected.text.take(5000))
            .setNeutralButton("SUPPRIMER") { _, _ ->
                AlertDialog.Builder(this).setTitle("Supprimer ce document ?")
                    .setMessage("Seul « ${selected.name} » sera retiré de la bibliothèque.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ ->
                        val removed = knowledgeStore.delete(id)
                        Toast.makeText(this, if (removed) "Document supprimé." else "Document déjà absent.", Toast.LENGTH_SHORT).show()
                        showKnowledgeModule()
                    }.show()
            }
            .setPositiveButton("FERMER", null)
            .show()
    }

    private fun importKnowledgeDocument(uri: Uri) {
        worker.execute {
            try {
                val name = knowledgeStore.import(uri)
                runOnUiThread {
                    Toast.makeText(this, "Document ajouté : " + name, Toast.LENGTH_LONG).show()
                    status.text = "●  CONNAISSANCES LOCALES ACTUALISÉES"
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, e.message ?: "Importation impossible.", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun loadTasks(): JSONArray = runCatching {
        JSONArray(prefs.getString("orion_tasks_v1", "[]") ?: "[]")
    }.getOrDefault(JSONArray())

    private fun saveTasks(items: JSONArray) {
        prefs.edit().putString("orion_tasks_v1", items.toString()).apply()
    }

    private fun showTasksModule() {
        val tasks = loadTasks()
        if (tasks.length() == 0) {
            AlertDialog.Builder(this)
                .setTitle("ORION • GESTIONNAIRE DE TÂCHES")
                .setMessage("Aucune tâche enregistrée. Crée une tâche pour commencer. Les tâches restent stockées dans l'espace privé de l'application.")
                .setPositiveButton("CRÉER UNE TÂCHE") { _, _ -> createTask() }
                .setNegativeButton("FERMER", null).show()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(6))
            setBackgroundColor(backgroundColor)
        }
        val search = EditText(this).apply {
            hint = "Rechercher une tâche…"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            background = panel()
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val filter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Toutes", "À faire", "Terminées", "Urgentes"))
        }
        val summary = text("", 11f, Color.LTGRAY, true).apply { setPadding(0, dp(8), 0, dp(6)) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val listScroll = ScrollView(this).apply { isFillViewport = false; addView(list) }
        root.addView(search)
        root.addView(filter, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(0, dp(5), 0, 0) })
        root.addView(summary)
        root.addView(listScroll, LinearLayout.LayoutParams(-1, dp(390)))

        val dialog = AlertDialog.Builder(this)
            .setTitle("ORION • TÂCHES")
            .setView(root)
            .setPositiveButton("AJOUTER", null)
            .setNeutralButton("NETTOYER TERMINÉES", null)
            .setNegativeButton("FERMER", null)
            .create()

        fun render() {
            val query = search.text.toString().trim().lowercase(Locale.getDefault())
            val mode = filter.selectedItemPosition
            val all = (0 until tasks.length()).mapNotNull { index ->
                tasks.optJSONObject(index)?.let { index to it }
            }
            val visible = all.filter { (_, item) ->
                val title = item.optString("title", "Tâche")
                val matchesText = query.isBlank() || title.lowercase(Locale.getDefault()).contains(query)
                val done = item.optBoolean("done", false)
                val matchesMode = when (mode) {
                    1 -> !done
                    2 -> done
                    3 -> item.optString("priority", "Normale") == "Urgente" && !done
                    else -> true
                }
                matchesText && matchesMode
            }
            val doneCount = all.count { it.second.optBoolean("done", false) }
            summary.text = "${visible.size} résultat(s) • ${all.size} tâches • $doneCount terminée(s)"
            list.removeAllViews()
            if (visible.isEmpty()) {
                list.addView(text("Aucune tâche ne correspond à ce filtre.", 13f, Color.LTGRAY)
                    .apply { setPadding(dp(8), dp(18), dp(8), dp(18)) })
                return
            }
            visible.forEach { (originalIndex, item) ->
                val done = item.optBoolean("done", false)
                val title = item.optString("title", "Tâche")
                val due = item.optLong("dueAt", 0L)
                val overdue = due > 0L && due < System.currentTimeMillis() && !done
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = panel(cardColor, if (overdue) Color.rgb(255, 110, 110) else cyan, 16f)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { dialog.dismiss(); showTaskDetails(originalIndex) }
                }
                row.addView(text((if (done) "✓  " else "○  ") + title, 13f, Color.WHITE, true))
                val dueLabel = if (due > 0L) java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, Locale.getDefault()
                ).format(java.util.Date(due)) else "Sans échéance"
                row.addView(text("Priorité : ${item.optString("priority", "Normale")} • " +
                    (if (overdue) "EN RETARD" else dueLabel), 10f,
                    if (overdue) Color.rgb(255, 135, 135) else Color.LTGRAY)
                    .apply { setPadding(0, dp(4), 0, 0) })
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(7)) })
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        filter.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { render() }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                createTask()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Nettoyer les tâches terminées ?")
                    .setMessage("Seules les tâches déjà terminées seront supprimées. Les tâches en cours et les missions inachevées seront conservées.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("NETTOYER") { _, _ ->
                        val remaining = JSONArray()
                        for (i in 0 until tasks.length()) {
                            val item = tasks.optJSONObject(i) ?: continue
                            if (!item.optBoolean("done", false)) remaining.put(item)
                        }
                        saveTasks(remaining)
                        showTasksModule()
                    }.show()
            }
        }
        render()
        dialog.show()
    }


    private fun missionTasks(tasks: JSONArray, goal: String): List<JSONObject> =
        (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }.filter { it.optString("mission") == goal }

    private fun missionTasksAll(tasks: JSONArray): List<JSONObject> =
        (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }.filter { it.optString("mission").isNotBlank() }

    private fun missionPriorityLabel(value: String): String = when (value) {
        "Urgente" -> "URGENTE"
        "Importante" -> "IMPORTANTE"
        else -> "NORMALE"
    }

    private fun showMissionsModule() {
        val tasks = loadTasks()
        val missions = missionTasksAll(tasks).map { it.optString("mission") }.distinct().sortedWith(
            compareBy<String> { goal ->
                val first = missionTasks(tasks, goal).firstOrNull() ?: JSONObject()
                when (first.optString("missionPriority", "Normale")) { "Urgente" -> 0; "Importante" -> 1; else -> 2 }
            }.thenBy { goal ->
                val due = missionTasks(tasks, goal).firstOrNull()?.optLong("missionDueAt", 0L) ?: 0L
                if (due > 0L) due else Long.MAX_VALUE
            })
        if (missions.isEmpty()) {
            AlertDialog.Builder(this).setTitle("ORION • CENTRE DE MISSIONS")
                .setMessage("Aucune mission active. Crée une mission pour obtenir un plan en plusieurs étapes.")
                .setPositiveButton("NOUVELLE MISSION") { _, _ -> planMission() }
                .setNegativeButton("FERMER", null).show()
            return
        }
        val allSteps = missionTasksAll(tasks)
        val completed = allSteps.count { it.optBoolean("done", false) }
        val overdue = missions.count { goal ->
            val group = missionTasks(tasks, goal)
            val due = group.firstOrNull()?.optLong("missionDueAt", 0L) ?: 0L
            due > 0L && due < System.currentTimeMillis() && group.any { !it.optBoolean("done", false) }
        }
        val urgent = missions.count { goal -> missionTasks(tasks, goal).firstOrNull()?.optString("missionPriority", "Normale") == "Urgente" }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(8)); setBackgroundColor(backgroundColor) }
        root.addView(text("VUE D’ENSEMBLE • OBJECTIFS", 11f, cyan, true))
        root.addView(text("$completed / ${allSteps.size} étapes terminées", 21f, Color.WHITE, true).apply { setPadding(0, dp(5), 0, dp(10)) })
        val overall = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = if (allSteps.isEmpty()) 0 else completed * 100 / allSteps.size
            progressTintList = android.content.res.ColorStateList.valueOf(cyan)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.DKGRAY)
        }
        root.addView(overall, LinearLayout.LayoutParams(-1, dp(9)))
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(12)) }
        fun metric(value: String, label: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = panel()
            setPadding(dp(6), dp(10), dp(6), dp(10));
            addView(text(value, 20f, cyan, true)); addView(text(label, 9f, Color.LTGRAY))
        }
        stats.addView(metric(missions.size.toString(), "MISSIONS"), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, dp(5), 0) })
        stats.addView(metric(overdue.toString(), "EN RETARD"), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        stats.addView(metric(urgent.toString(), "URGENTES"), LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(5), 0, 0, 0) })
        root.addView(stats)
        val section = text("MISSIONS ET PROGRESSION", 10f, Color.LTGRAY, true).apply { setPadding(0, dp(6), 0, dp(8)) }
        root.addView(section)
        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        missions.forEach { goal ->
            val group = missionTasks(tasks, goal)
            val first = group.firstOrNull() ?: JSONObject()
            val done = group.count { it.optBoolean("done", false) }
            val percent = done * 100 / group.size.coerceAtLeast(1)
            val due = first.optLong("missionDueAt", 0L)
            val isLate = due > 0L && due < System.currentTimeMillis() && done < group.size
            val dueLabel = if (due <= 0L) "Aucune échéance" else
                (if (isLate) "EN RETARD • " else "Échéance • ") + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, Locale.getDefault()).format(java.util.Date(due))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = panel(cardColor, if (isLate) Color.rgb(255, 105, 105) else cyan)
                setPadding(dp(14), dp(12), dp(14), dp(12)); isClickable = true; isFocusable = true
                setOnClickListener { showMissionDetails(goal) }
            }
            val titleRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            titleRow.addView(text(goal, 14f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
            val badge = text(missionPriorityLabel(first.optString("missionPriority", "Normale")), 9f, if (isLate) Color.rgb(255, 125, 125) else cyan, true)
            titleRow.addView(badge)
            card.addView(titleRow)
            card.addView(text("$done / ${group.size} étapes • $percent %", 11f, Color.LTGRAY).apply { setPadding(0, dp(7), 0, dp(5)) })
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = percent; progressTintList = android.content.res.ColorStateList.valueOf(cyan)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.DKGRAY)
            }
            card.addView(bar, LinearLayout.LayoutParams(-1, dp(7)))
            card.addView(text(dueLabel, 10f, if (isLate) Color.rgb(255, 130, 130) else Color.LTGRAY).apply { setPadding(0, dp(7), 0, 0) })
            cards.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(9)) })
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        val dialog = AlertDialog.Builder(this).setTitle("ORION • TABLEAU DE MISSIONS")
            .setView(scroll).setPositiveButton("NOUVELLE MISSION", null).setNegativeButton("FERMER", null).create()
        root.addView(cards)
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { dialog.dismiss(); planMission() } }
        dialog.show()
    }

    private fun showMissionDetails(goal: String) {
        val tasks = loadTasks()
        val group = missionTasks(tasks, goal).sortedBy { it.optString("title").substringBefore(" • ").substringBefore("/").toIntOrNull() ?: Int.MAX_VALUE }
        if (group.isEmpty()) { showMissionsModule(); return }
        val first = group.first()
        val completed = group.count { it.optBoolean("done", false) }
        val due = first.optLong("missionDueAt", 0L)
        val dueText = if (due <= 0L) "Non définie" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(due))
        val overdue = due > 0L && due < System.currentTimeMillis() && completed < group.size
        val labels = group.mapIndexed { index, item ->
            val title = item.optString("title")
            (if (item.optBoolean("done", false)) "✓  " else "○  ") + (index + 1) + ". " + title.substringAfter(" • ", title)
        }.toTypedArray()
        val message = goal + "\nProgression : " + (completed * 100 / group.size) + " %\nPriorité : " + first.optString("missionPriority", "Normale") + "\nÉchéance : " + dueText + if (overdue) "\n⚠ EN RETARD" else ""
        val dialog = AlertDialog.Builder(this).setTitle("MISSION • " + completed + "/" + group.size)
            .setMessage(message).setItems(labels) { _, index -> editMissionStep(goal, group[index].optString("id"), index, group) }
            .setPositiveButton("SUPPRIMER LA MISSION", null).setNeutralButton("PRIORITÉ / ÉCHÉANCE", null)
            .setNegativeButton("RETOUR", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dialog.dismiss(); editMissionSettings(goal) }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                AlertDialog.Builder(this).setTitle("Supprimer cette mission ?")
                    .setMessage("Toutes les étapes de cette mission seront supprimées. Les tâches indépendantes seront conservées.")
                    .setNegativeButton("ANNULER", null).setPositiveButton("SUPPRIMER") { _, _ ->
                        val latest = loadTasks(); val kept = JSONArray()
                        for (i in 0 until latest.length()) {
                            val item = latest.optJSONObject(i) ?: continue
                            if (item.optString("mission") != goal) kept.put(item)
                        }
                        saveTasks(kept); showMissionsModule()
                    }.show()
            }
        }
        dialog.show()
    }

    private fun editMissionSettings(goal: String) {
        val tasks = loadTasks(); val group = missionTasks(tasks, goal)
        if (group.isEmpty()) return
        val first = group.first()
        val options = listOf("Normale", "Importante", "Urgente")
        val priority = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options)
            setSelection(options.indexOf(first.optString("missionPriority", "Normale")).coerceAtLeast(0))
        }
        var dueAt = first.optLong("missionDueAt", 0L).takeIf { it > 0L }
        val dueLabel = text(if (dueAt == null) "Aucune échéance définie" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(dueAt!!)), 12f, Color.LTGRAY)
        val choose = Button(this).apply {
            text = "DÉFINIR L’ÉCHÉANCE"; isAllCaps = false; setOnClickListener {
                val initial = Calendar.getInstance().apply { timeInMillis = dueAt ?: System.currentTimeMillis() }
                DatePickerDialog(this@MainActivity, { _, y, m, d ->
                    val selected = Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(Calendar.MILLISECOND, 0) }
                    TimePickerDialog(this@MainActivity, { _, h, min ->
                        selected.set(Calendar.HOUR_OF_DAY, h); selected.set(Calendar.MINUTE, min)
                        dueAt = selected.timeInMillis
                        dueLabel.text = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(dueAt!!))
                    }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true).show()
                }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val clear = Button(this).apply { text = "RETIRER L’ÉCHÉANCE"; isAllCaps = false; setOnClickListener { dueAt = null; dueLabel.text = "Aucune échéance définie" } }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), dp(8))
            addView(text("Priorité globale", 12f, Color.LTGRAY)); addView(priority)
            addView(dueLabel.apply { setPadding(0, dp(12), 0, dp(5)) }); addView(choose); addView(clear)
        }
        val dialog = AlertDialog.Builder(this).setTitle("PARAMÈTRES DE MISSION").setView(box)
            .setPositiveButton("ENREGISTRER", null).setNegativeButton("ANNULER", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (dueAt != null && dueAt!! <= System.currentTimeMillis()) {
                    Toast.makeText(this, "Choisis une échéance future ou retire-la.", Toast.LENGTH_LONG).show(); return@setOnClickListener
                }
                val latest = loadTasks()
                for (i in 0 until latest.length()) {
                    val item = latest.optJSONObject(i) ?: continue
                    if (item.optString("mission") != goal) continue
                    item.put("missionPriority", priority.selectedItem.toString())
                    if (dueAt == null) item.remove("missionDueAt") else item.put("missionDueAt", dueAt!!)
                }
                saveTasks(latest); dialog.dismiss(); showMissionDetails(goal)
            }
        }
        dialog.show()
    }

    private fun editMissionStep(goal: String, taskId: String, stepIndex: Int, ordered: List<JSONObject>) {
        val latest = loadTasks()
        val target = (0 until latest.length()).mapNotNull { latest.optJSONObject(it) }.firstOrNull { it.optString("id") == taskId } ?: return
        val currentTitle = target.optString("title")
        val editor = EditText(this).apply { setText(currentTitle.substringAfter(" • ", currentTitle)); setSingleLine(false) }
        val isDone = target.optBoolean("done", false)
        val previousDone = stepIndex == 0 || ordered.take(stepIndex).all { it.optBoolean("done", false) }
        val dialog = AlertDialog.Builder(this).setTitle("ÉTAPE " + (stepIndex + 1))
            .setMessage(if (previousDone) "Modifie le titre ou mets à jour l’état de cette étape." else "Termine d’abord les étapes précédentes pour respecter les dépendances.")
            .setView(editor).setPositiveButton("ENREGISTRER", null)
            .setNeutralButton(if (isDone) "RÉOUVRIR" else "TERMINER", null).setNegativeButton("RETOUR", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = editor.text.toString().trim()
                if (value.isBlank()) { editor.error = "Le titre est obligatoire"; return@setOnClickListener }
                target.put("title", (stepIndex + 1).toString() + "/" + ordered.size + " • " + value.take(110))
                saveTasks(latest); dialog.dismiss(); showMissionDetails(goal)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (!isDone && !previousDone) {
                    Toast.makeText(this, "Termine d’abord les étapes précédentes.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                target.put("done", !isDone)
                saveTasks(latest); dialog.dismiss(); showMissionDetails(goal)
            }
        }
        dialog.show()
    }

    /** Propose un découpage local en étapes ; aucune action externe n’est lancée. */
    private fun planMission() {
        val goalInput = EditText(this).apply {
            hint = "Ex. Préparer un exposé sur les télécommunications"
            minLines = 2
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("ORION • NOUVELLE MISSION")
            .setMessage("Décris ton objectif. ORION proposera des étapes à valider avant leur ajout.")
            .setView(goalInput)
            .setPositiveButton("GÉNÉRER LE PLAN", null)
            .setNegativeButton("ANNULER", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val goal = goalInput.text.toString().trim().take(180)
                if (goal.isBlank()) { goalInput.error = "Décris la mission"; return@setOnClickListener }
                dialog.dismiss()
                val normalized = normalizeMemoryCommand(goal)
                val steps = when {
                    normalized.contains("cours") || normalized.contains("etude") || normalized.contains("expose") || normalized.contains("apprendre") ->
                        listOf("Définir l’objectif et les notions à couvrir", "Rassembler les cours et sources utiles", "Étudier les notions et prendre des notes", "Préparer une synthèse ou un plan", "Relire et finaliser")
                    normalized.contains("application") || normalized.contains("develop") || normalized.contains("projet") || normalized.contains("creer") ->
                        listOf("Préciser le résultat attendu", "Découper le travail en livrables", "Réaliser une première version", "Tester et corriger", "Vérifier le résultat final")
                    else ->
                        listOf("Clarifier le résultat attendu", "Lister les ressources nécessaires", "Réaliser la première étape", "Vérifier l’avancement", "Relire et terminer la mission")
                }
                val preview = steps.mapIndexed { index, step -> "${index + 1}. $step" }.joinToString("\n")
                AlertDialog.Builder(this).setTitle("PLAN PROPOSÉ • ${steps.size} ÉTAPES")
                    .setMessage("Mission : $goal\n\n$preview\n\nPlan indicatif : aucune action ne sera exécutée automatiquement.")
                    .setPositiveButton("VALIDER ET CRÉER") { _, _ ->
                        val tasks = loadTasks()
                        steps.forEachIndexed { index, step ->
                            tasks.put(JSONObject().put("id", UUID.randomUUID().toString())
                                .put("title", "${index + 1}/${steps.size} • $step".take(120))
                                .put("priority", if (index == 0) "Importante" else "Normale")
                                .put("done", false).put("createdAt", System.currentTimeMillis()).put("mission", goal))
                        }
                        saveTasks(tasks)
                        Toast.makeText(this, "Mission ajoutée au gestionnaire de tâches.", Toast.LENGTH_LONG).show()
                        showTasksModule()
                    }.setNegativeButton("ANNULER", null).show()
            }
        }
        dialog.show()
    }
    private fun createTask() {
        val title = EditText(this).apply { hint = "Ex. Réviser un cours"; setSingleLine(true) }
        val priority = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Normale", "Importante", "Urgente"))
        }
        var dueAt: Long? = null
        val dueLabel = text("Aucune échéance définie", 12f, Color.LTGRAY)
        val chooseDue = Button(this).apply {
            text = "CHOISIR UNE ÉCHÉANCE"; isAllCaps = false; setTextColor(cyan); background = panel()
            setOnClickListener {
                val initial = Calendar.getInstance().apply { timeInMillis = dueAt ?: System.currentTimeMillis() }
                DatePickerDialog(this@MainActivity, { _, year, month, day ->
                    val selected = Calendar.getInstance().apply {
                        set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    TimePickerDialog(this@MainActivity, { _, hour, minute ->
                        selected.set(Calendar.HOUR_OF_DAY, hour); selected.set(Calendar.MINUTE, minute)
                        dueAt = selected.timeInMillis
                        dueLabel.text = "Échéance : " + java.text.DateFormat.getDateTimeInstance().format(selected.time)
                    }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true).show()
                }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val clearDue = Button(this).apply {
            text = "RETIRER L ECHEANCE"; isAllCaps = false
            setOnClickListener { dueAt = null; dueLabel.text = "Aucune échéance définie" }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), dp(8))
            addView(title)
            addView(text("Priorité", 12f, Color.LTGRAY).apply { setPadding(0, dp(10), 0, dp(3)) })
            addView(priority); addView(dueLabel.apply { setPadding(0, dp(12), 0, dp(4)) })
            addView(chooseDue); addView(clearDue)
        }
        val dialog = AlertDialog.Builder(this).setTitle("NOUVELLE TÂCHE").setView(box)
            .setPositiveButton("ENREGISTRER", null).setNegativeButton("ANNULER", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = title.text.toString().trim()
                if (value.isBlank()) { title.error = "Le titre est obligatoire"; return@setOnClickListener }
                if (dueAt != null && dueAt!! <= System.currentTimeMillis()) {
                    Toast.makeText(this, "Choisis une échéance future.", Toast.LENGTH_LONG).show(); return@setOnClickListener
                }
                val task = JSONObject().put("id", UUID.randomUUID().toString()).put("title", value.take(120))
                    .put("priority", priority.selectedItem.toString()).put("done", false)
                    .put("createdAt", System.currentTimeMillis()).put("reminded", false)
                dueAt?.let { task.put("dueAt", it) }
                saveTasks(loadTasks().put(task)); dialog.dismiss()
                Toast.makeText(this, "Tâche enregistrée localement.", Toast.LENGTH_SHORT).show(); showTasksModule()
            }
        }
        dialog.show()
    }
    private fun showTaskDetails(index: Int) {
        val tasks = loadTasks()
        if (index !in 0 until tasks.length()) return
        val item = tasks.optJSONObject(index) ?: return
        val done = item.optBoolean("done", false)
        val created = java.text.DateFormat.getDateTimeInstance().format(
            java.util.Date(item.optLong("createdAt", System.currentTimeMillis()))
        )
        val dueAt = item.optLong("dueAt", 0L)
        val dueText = if (dueAt > 0L) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(dueAt)) else "Aucune"
        val dialog = AlertDialog.Builder(this)
            .setTitle(item.optString("title", "Tâche"))
            .setMessage(
                "Priorité : ${item.optString("priority", "Normale")}\n" +
                    "Créée : $created\n" +
                    "Échéance : $dueText\n" +
                    "État : ${if (done) "Terminée" else "À faire"}"
            )
            .setPositiveButton(if (done) "RÉOUVRIR" else "MARQUER TERMINÉE") { _, _ ->
                item.put("done", !done)
                saveTasks(tasks)
                showTasksModule()
            }
            .setNeutralButton("MODIFIER", null)
            .setNegativeButton("FERMER", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                editTask(index)
            }
        }
        dialog.show()
    }

    private fun editTask(index: Int) {
        val tasks = loadTasks()
        if (index !in 0 until tasks.length()) return
        val item = tasks.optJSONObject(index) ?: return
        val title = EditText(this).apply {
            setText(item.optString("title", ""))
            setSingleLine(true)
            hint = "Titre de la tâche"
        }
        val priorities = listOf("Normale", "Importante", "Urgente")
        val priority = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, priorities)
            setSelection(priorities.indexOf(item.optString("priority", "Normale")).coerceAtLeast(0))
        }
        var dueAt = item.optLong("dueAt", 0L).takeIf { it > 0L }
        val dueLabel = text(
            dueAt?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) }
                ?: "Aucune échéance définie", 12f, Color.LTGRAY
        )
        val chooseDue = Button(this).apply {
            text = "CHOISIR DATE ET HEURE"
            isAllCaps = false
            setOnClickListener {
                val initial = Calendar.getInstance().apply { timeInMillis = dueAt ?: System.currentTimeMillis() }
                DatePickerDialog(this@MainActivity, { _, year, month, day ->
                    val selected = Calendar.getInstance().apply {
                        set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    TimePickerDialog(this@MainActivity, { _, hour, minute ->
                        selected.set(Calendar.HOUR_OF_DAY, hour); selected.set(Calendar.MINUTE, minute)
                        dueAt = selected.timeInMillis
                        dueLabel.text = java.text.DateFormat.getDateTimeInstance().format(selected.time)
                    }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true).show()
                }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val clearDue = Button(this).apply {
            text = "RETIRER L’ÉCHÉANCE"
            isAllCaps = false
            setOnClickListener { dueAt = null; dueLabel.text = "Aucune échéance définie" }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(8))
            addView(title)
            addView(text("Priorité", 12f, Color.LTGRAY).apply { setPadding(0, dp(8), 0, dp(3)) })
            addView(priority)
            addView(dueLabel.apply { setPadding(0, dp(10), 0, dp(4)) })
            addView(chooseDue)
            addView(clearDue)
        }
        val dialog = AlertDialog.Builder(this).setTitle("MODIFIER LA TÂCHE")
            .setView(box).setPositiveButton("ENREGISTRER", null)
            .setNeutralButton("SUPPRIMER", null).setNegativeButton("ANNULER", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = title.text.toString().trim()
                if (value.isBlank()) { title.error = "Le titre est obligatoire"; return@setOnClickListener }
                if (dueAt != null && dueAt!! <= System.currentTimeMillis()) {
                    Toast.makeText(this, "Choisis une échéance future.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                item.put("title", value.take(120))
                item.put("priority", priority.selectedItem.toString())
                if (dueAt == null) item.remove("dueAt") else item.put("dueAt", dueAt!!)
                item.put("reminded", false)
                saveTasks(tasks)
                dialog.dismiss()
                showTasksModule()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setTitle("Supprimer cette tâche ?")
                    .setMessage("Cette suppression ne concerne que cette tâche.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ ->
                        val latest = loadTasks()
                        val updated = JSONArray()
                        for (i in 0 until latest.length()) if (i != index) updated.put(latest.getJSONObject(i))
                        saveTasks(updated)
                        dialog.dismiss()
                        showTasksModule()
                    }.show()
            }
        }
        dialog.show()
    }

    private fun loadRoutines(): JSONArray = runCatching {
        JSONArray(prefs.getString("orion_routines_v1", "[]") ?: "[]")
    }.getOrDefault(JSONArray())

    private fun saveRoutines(items: JSONArray) {
        prefs.edit().putString("orion_routines_v1", items.toString()).apply()
    }

    private fun routineActionLabel(action: String): String = when (action) {
        "wifi" -> "Ouvrir les réglages Wi-Fi"
        "bluetooth" -> "Ouvrir les réglages Bluetooth"
        else -> "Ouvrir les réglages système"
    }

    private fun runRoutineAction(action: String) {
        val intentAction = when (action) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        runCatching { startActivity(Intent(intentAction)) }
            .onFailure { Toast.makeText(this, "Action indisponible : ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun showRoutinesModule() {
        val routines = loadRoutines()
        val labels = (0 until routines.length()).map { index ->
            val item = routines.optJSONObject(index) ?: JSONObject()
            val at = item.optLong("at", 0L)
            val state = if (item.optBoolean("done", false)) "Terminée" else if (!item.optBoolean("enabled", true)) "Désactivée" else if (at <= System.currentTimeMillis()) "À valider" else "Programmée"
            val date = if (at > 0L) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, Locale.getDefault()).format(java.util.Date(at)) else "Sans date"
            "${item.optString("title", "Routine")}\n${routineActionLabel(item.optString("action"))} • $date • $state"
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this).setTitle("ORION • AUTOMATISATIONS (${routines.length()})")
            .setItems(labels) { _, index -> showRoutineDetails(index) }
            .setPositiveButton("CRÉER", null).setNegativeButton("FERMER", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { dialog.dismiss(); createRoutine() } }
        dialog.show()
    }

    private fun createRoutine() {
        val name = EditText(this).apply { hint = "Nom de la routine"; setSingleLine(true) }
        val action = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Ouvrir les réglages Wi-Fi", "Ouvrir les réglages Bluetooth", "Ouvrir les réglages système"))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), dp(8)); addView(name); addView(action) }
        val dialog = AlertDialog.Builder(this).setTitle("NOUVELLE ROUTINE").setMessage("Choisis un nom et une action Android autorisée.").setView(box)
            .setPositiveButton("CHOISIR LA DATE", null).setNegativeButton("ANNULER", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = name.text.toString().trim()
            if (title.isBlank()) { name.error = "Nom obligatoire"; return@setOnClickListener }
            dialog.dismiss(); chooseRoutineDate(title, action.selectedItemPosition)
        } }
        dialog.show()
    }

    private fun chooseRoutineDate(title: String, actionIndex: Int) {
        val now = Calendar.getInstance().apply { add(Calendar.MINUTE, 5) }
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute ->
                val scheduled = Calendar.getInstance().apply { set(year, month, day, hour, minute, 0); set(Calendar.MILLISECOND, 0) }
                if (scheduled.timeInMillis <= System.currentTimeMillis()) { Toast.makeText(this, "Choisis une date future.", Toast.LENGTH_LONG).show(); return@TimePickerDialog }
                val action = when (actionIndex) { 0 -> "wifi"; 1 -> "bluetooth"; else -> "settings" }
                val items = loadRoutines()
                items.put(JSONObject().put("id", UUID.randomUUID().toString()).put("title", title).put("action", action).put("at", scheduled.timeInMillis).put("enabled", true).put("done", false))
                saveRoutines(items); Toast.makeText(this, "Routine enregistrée.", Toast.LENGTH_SHORT).show(); showRoutinesModule()
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show()
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun showRoutineDetails(index: Int) {
        val items = loadRoutines(); if (index !in 0 until items.length()) return
        val item = items.optJSONObject(index) ?: return
        val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.optLong("at")))
        AlertDialog.Builder(this).setTitle(item.optString("title"))
            .setMessage("${routineActionLabel(item.optString("action"))}\nPrévue : $date\n\nL’action nécessite toujours une confirmation.")
            .setPositiveButton("EXÉCUTER") { _, _ -> confirmRunRoutine(item) }
            .setNeutralButton("SUPPRIMER") { _, _ -> val updated = JSONArray(); for (i in 0 until items.length()) if (i != index) updated.put(items.getJSONObject(i)); saveRoutines(updated); showRoutinesModule() }
            .setNegativeButton("FERMER", null).show()
    }

    private fun confirmRunRoutine(item: JSONObject) {
        AlertDialog.Builder(this).setTitle("CONFIRMER L’ACTION")
            .setMessage("ORION va ouvrir : ${routineActionLabel(item.optString("action"))}. Continuer ?")
            .setNegativeButton("ANNULER", null)
            .setPositiveButton("CONFIRMER") { _, _ -> markRoutineDone(item.optString("id")); runRoutineAction(item.optString("action")) }.show()
    }

    private fun markRoutineDone(id: String) {
        val items = loadRoutines(); val updated = JSONArray()
        for (i in 0 until items.length()) { val item = items.optJSONObject(i) ?: continue; if (item.optString("id") == id) item.put("done", true).put("enabled", false); updated.put(item) }
        saveRoutines(updated)
    }

    private fun checkDueRoutines() {
        if (dueRoutinePromptShown || isFinishing) return
        val items = loadRoutines(); val now = System.currentTimeMillis()
        val due = (0 until items.length()).mapNotNull { items.optJSONObject(it) }.firstOrNull { it.optBoolean("enabled", true) && !it.optBoolean("done", false) && it.optLong("at", Long.MAX_VALUE) <= now } ?: return
        dueRoutinePromptShown = true
        AlertDialog.Builder(this).setTitle("ROUTINE À CONFIRMER")
            .setMessage("${due.optString("title")} est arrivée à échéance. Exécuter ${routineActionLabel(due.optString("action"))} ?")
            .setPositiveButton("EXÉCUTER") { _, _ -> dueRoutinePromptShown = false; markRoutineDone(due.optString("id")); runRoutineAction(due.optString("action")) }
            .setNegativeButton("IGNORER") { _, _ -> dueRoutinePromptShown = false; markRoutineDone(due.optString("id")); window.decorView.postDelayed({ checkDueRoutines() }, 300) }
            .setOnCancelListener { dueRoutinePromptShown = false }.show()
    }

    private fun checkDueTasks() {
        if (dueTaskPromptShown || isFinishing) return
        val tasks = loadTasks()
        val now = System.currentTimeMillis()
        val dueIndex = (0 until tasks.length()).firstOrNull { index ->
            val item = tasks.optJSONObject(index) ?: return@firstOrNull false
            !item.optBoolean("done", false) && !item.optBoolean("reminded", false) && item.optLong("dueAt", Long.MAX_VALUE) <= now
        } ?: return
        val task = tasks.optJSONObject(dueIndex) ?: return
        task.put("reminded", true); saveTasks(tasks); dueTaskPromptShown = true
        AlertDialog.Builder(this).setTitle("ÉCHÉANCE DE TÂCHE")
            .setMessage("« " + task.optString("title") + " » est arrivée à échéance.")
            .setPositiveButton("MARQUER TERMINÉE") { _, _ ->
                dueTaskPromptShown = false; task.put("done", true); saveTasks(tasks)
                window.decorView.postDelayed({ checkDueTasks() }, 300)
            }
            .setNeutralButton("RAPPELER DANS 1 H") { _, _ ->
                dueTaskPromptShown = false; task.put("dueAt", System.currentTimeMillis() + 60L * 60L * 1000L)
                task.put("reminded", false); saveTasks(tasks)
            }
            .setNegativeButton("FERMER", null)
            .setOnDismissListener { dueTaskPromptShown = false }
            .show()
    }

    override fun onResume() {
        super.onResume()
        window.decorView.postDelayed({ checkDueRoutines() }, 350)
        window.decorView.postDelayed({ checkDueTasks() }, 1200)
    }
    private fun showPlannedModule(title: String, description: String) {
        AlertDialog.Builder(this)
            .setTitle("ORION • $title")
            .setMessage(description)
            .setPositiveButton("COMPRIS", null)
            .show()
    }

    private fun showApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0).sortedBy {
            it.loadLabel(packageManager).toString().lowercase(Locale.getDefault())
        }
        val labels = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Applications installées").setItems(labels) { _, index ->
            packageManager.getLaunchIntentForPackage(apps[index].activityInfo.packageName)?.let { startActivity(it) }
        }.setNegativeButton("FERMER", null).show()
    }

    private fun loadHistory() {
        history.clear()
        history.addAll(ConversationStore.load(this))
    }

    private fun saveHistory() {
        if (!ConversationStore.save(this, history)) {
            runOnUiThread {
                Toast.makeText(this, "Impossible de sécuriser l'historique sur cet appareil.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Parle à ORION…")
        }
        try {
            startActivityForResult(intent, REQUEST_VOICE_INPUT)
        } catch (_: Exception) {
            Toast.makeText(this, "Aucun service de reconnaissance vocale n'est disponible sur cet appareil.", Toast.LENGTH_LONG).show()
        }
    }

    private fun speakIfEnabled(message: String) {
        if (prefs.getBoolean("voice_read_aloud", false)) {
            speech?.speak(message.take(3500), TextToSpeech.QUEUE_FLUSH, null, "orion-response")
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the minimum SDK")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_KNOWLEDGE_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importKnowledgeDocument(it) }
            return
        }
        if (requestCode == REQUEST_GGUF_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importGguf(it) }
            return
        }
        if (requestCode == REQUEST_VOICE_INPUT && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                input.setText(spoken)
                input.setSelection(input.text.length)
                sendMessage()
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        speech?.stop()
        speech?.shutdown()
        try { LlamaCppBridge.shared.unload() } catch (_: Exception) { }
        speech = null
        super.onDestroy()
    }

    companion object {
        private const val DEFAULT_AI_ENDPOINT = ""
        private const val DEFAULT_AI_MODEL = ""
        private const val REQUEST_VOICE_INPUT = 4107
        private const val REQUEST_GGUF_IMPORT = 4108
        private const val REQUEST_KNOWLEDGE_IMPORT = 4109
    }
}
