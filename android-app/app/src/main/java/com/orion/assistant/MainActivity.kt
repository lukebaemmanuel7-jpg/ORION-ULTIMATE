package com.orion.assistant

import android.app.Activity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import android.app.AlertDialog
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.provider.MediaStore
import android.app.KeyguardManager
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.orion.assistant.core.GgufModelStore
import com.orion.assistant.core.OrionNeuralEngine
import com.orion.assistant.core.LocalChatTemplate
import com.orion.assistant.core.OrionAnswerEngine
import com.orion.assistant.core.OrionReasoningCore
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONArray
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : FragmentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("orion_settings", MODE_PRIVATE) }
    private val memoryPolicy by lazy { PersonalMemoryPolicy(this) }
    private val personalMemory by lazy { PersonalMemoryStore(this) }
    private val userProfile by lazy { OrionUserProfileStore(this) }
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var conversationDialog: Dialog? = null
    private var voiceConversationMode = false
    private val history = mutableListOf<OrionAiClient.Turn>()
    private val historyLock = Any()
    private val hudHandler = Handler(Looper.getMainLooper())
    private var hudDateText: TextView? = null
    private var hudTimeText: TextView? = null
    private var systemStatusView: TextView? = null
    private var engineStatusView: TextView? = null
    private var networkStatusView: TextView? = null
    private var networkIconView: OrionIconView? = null
    private var networkIconState: String = ""
    private var notificationControl: TextView? = null
    private val hudClockTick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            hudDateText?.text = SimpleDateFormat("dd MMM yyyy", Locale.FRENCH).format(java.util.Date(now)).uppercase(Locale.FRENCH)
            hudTimeText?.text = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(java.util.Date(now))
            updateConnectionStatus()
            hudHandler.postDelayed(this, 1000L)
        }
    }

    private fun historySnapshot(): List<OrionAiClient.Turn> = synchronized(historyLock) { history.toList() }

    private fun appendHistory(turn: OrionAiClient.Turn) {
        synchronized(historyLock) { history += turn }
    }
    private var speech: TextToSpeech? = null
    @Volatile private var speechReady = false
    @Volatile private var speechPlaybackActive = false
    @Volatile private var speechPausedByUser = false
    @Volatile private var speechManualReplay = false
    private var lastSpeechText = ""
    private var continuousSpeechRecognizer: SpeechRecognizer? = null
    private val continuousMicHandler = Handler(Looper.getMainLooper())
    @Volatile private var continuousMicEnabled = false
    private var activityResumed = false
    private var continuousListeningActive = false
    private var continuousStopCommandHandled = false
    private val wakePhraseGate = WakePhraseGate()
    private var stopSpeechButton: Button? = null
    private val pendingSpeechQueue = java.util.ArrayDeque<String>()
    private var speechUtteranceSequence = 0L
    private var requestInProgress = false
    private var isWritingResponse = false
    private var queuedBubbleAlreadyShown = false
    private val queuedCommands = java.util.ArrayDeque<String>()
    private var ownerAuthenticatedUntil = 0L
    private var pendingOwnerAction: (() -> Unit)? = null
    private var thinkingIndicator: View? = null
    private val thinkingAnimators = mutableListOf<android.animation.Animator>()
    private val ggufStore by lazy { GgufModelStore(this) }
    private val knowledgeBase by lazy { com.orion.assistant.core.LocalKnowledgeBase(this) }
    // JARVIS reste le profil par défaut ; les autres profils sont persistants.
    private val selectedInterface: String get() = prefs.getString("orion_interface_mode", "JARVIS") ?: "JARVIS"
    private val cyan: Int get() {
        val accent = prefs.getString("orion_accent", "BLUE")
        if (accent != "BLUE") return when (accent) {
            "CYAN" -> Color.rgb(74, 220, 235)
            "VIOLET" -> Color.rgb(155, 145, 245)
            "GREEN" -> Color.rgb(91, 205, 157)
            else -> Color.rgb(112, 190, 255)
        }
        return when (selectedInterface) {
            "NEO_DARK" -> Color.rgb(91, 224, 164)
            "SATELLITE" -> Color.rgb(255, 190, 92)
            "LIGHT_STARK" -> Color.rgb(42, 105, 190)
            "AURORA" -> Color.rgb(83, 226, 206)
            "CRIMSON" -> Color.rgb(255, 116, 157)
            else -> Color.rgb(112, 190, 255)
        }
    }
    private val backgroundColor: Int get() = when (selectedInterface) {
        "NEO_DARK" -> Color.rgb(7, 10, 15)
        "SATELLITE" -> Color.rgb(13, 17, 29)
        "LIGHT_STARK" -> Color.rgb(231, 238, 247)
        "AURORA" -> Color.rgb(5, 13, 28)
        "CRIMSON" -> Color.rgb(18, 5, 14)
        else -> Color.rgb(3, 8, 24)
    }
    private val cardColor: Int get() = when (selectedInterface) {
        "NEO_DARK" -> Color.rgb(17, 25, 29)
        "SATELLITE" -> Color.rgb(29, 30, 36)
        "LIGHT_STARK" -> Color.rgb(250, 252, 255)
        "AURORA" -> Color.rgb(13, 30, 49)
        "CRIMSON" -> Color.rgb(37, 13, 28)
        else -> Color.rgb(10, 23, 48)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (OrionApplication.showPreviousCrash(this)) return
        // Ne réactive le micro continu au démarrage que si l'utilisateur l'a explicitement enregistré.
        continuousMicEnabled = prefs.getBoolean("orion_continuous_mic_enabled", false)
        OrionApplication.setStage(this, "MainActivity.onCreate: début")
        // Migrate the prototype's invalid default model ID to a current API model.
        if (prefs.getString("ai_provider", null) == null) {
            prefs.edit().putString("ai_provider", "GEMINI")
                .putString("ai_model", DEFAULT_AI_MODEL).apply()
        } else if (prefs.getString("ai_model", null) in setOf("gpt-5.6-terra", "gpt-6.1-terra")) {
            prefs.edit().putString("ai_model", DEFAULT_AI_MODEL).apply()
        }
        // Corrige les anciennes configurations incohérentes : un identifiant Gemini
        // ne doit jamais être envoyé à l'API compatible OpenAI (ou inversement).
        val configuredProvider = prefs.getString("ai_provider", "GEMINI").orEmpty()
        val configuredModel = prefs.getString("ai_model", DEFAULT_AI_MODEL).orEmpty()
        if (configuredProvider.equals("OPENAI", true) && configuredModel.startsWith("gemini-", true)) {
            prefs.edit().putString("ai_provider", "GEMINI").apply()
        } else if (configuredProvider.equals("GEMINI", true) && configuredModel.startsWith("gpt-", true)) {
            prefs.edit().putString("ai_provider", "OPENAI").apply()
        }
        OrionApplication.setStage(this, "Initialisation des notifications")
        ensureNotificationChannel()
        OrionApplication.setStage(this, "Chargement de l'historique")
        loadHistory()
        OrionApplication.setStage(this, "Initialisation de la synthèse vocale")
        speech = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                val engine = speech
                val languageResult = engine?.setLanguage(Locale.FRENCH) ?: TextToSpeech.ERROR
                speechReady = languageResult != TextToSpeech.ERROR &&
                    languageResult != TextToSpeech.LANG_MISSING_DATA &&
                    languageResult != TextToSpeech.LANG_NOT_SUPPORTED
                if (speechReady) {
                    applyVoicePreferences()
                    engine?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            speechPlaybackActive = true
                            dispatchUi { updateSpeechPlaybackButton() }
                        }
                        override fun onDone(utteranceId: String?) {
                            hudHandler.postDelayed({
                                if (speech?.isSpeaking != true) {
                                    speechPlaybackActive = false
                                    dispatchUi { updateSpeechPlaybackButton() }
                                }
                            }, 300L)
                        }
                        @Deprecated("Deprecated by Android")
                        override fun onError(utteranceId: String?) {
                            speechPlaybackActive = false
                            dispatchUi { updateSpeechPlaybackButton() }
                        }
                    })

                    // Rejoue dans l'ordre tous les segments reçus avant la disponibilité du moteur.
                    var first = true
                    while (pendingSpeechQueue.isNotEmpty()) {
                        val segment = pendingSpeechQueue.removeFirst()
                        engine?.speak(
                            segment,
                            if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                            null,
                            "orion-pending-${++speechUtteranceSequence}"
                        )
                        first = false
                    }
                }
            } else {
                speechReady = false
            }
        }
        OrionApplication.setStage(this, "Construction du tableau de bord")
        buildHome()
        OrionApplication.setStage(this, "Accueil affiché")
        // Accueil vocal de session : indépendant de la disponibilité du moteur IA.
        speakOrion(sessionGreeting())
        if (intent?.action == Intent.ACTION_SEND) handleIncomingWebShare(intent)
        // Le chargement GGUF n'est plus lancé automatiquement au démarrage :
        // il sera effectué à la demande sur le worker, pour garder l'interface réactive.
    }

    private fun scheduleLocalModelWarmup() {
        if (prefs.getString("ai_mode", "LOCAL") != "LOCAL") return
        val modelFile = ggufStore.activeFile() ?: return
        status.text = "●  MODÈLE INSTALLÉ — CHARGEMENT EN ARRIÈRE-PLAN…"
        worker.execute {
            try {
                ensureLocalModelLoaded(modelFile)
                dispatchUi {
                    status.text = "●  MODÈLE CHARGÉ — TEST DE GÉNÉRATION NON EFFECTUÉ"
                    engineStatusView?.text = "Modèle chargé en mémoire. La capacité à répondre sera confirmée au premier message."
                    engineStatusView?.setTextColor(Color.rgb(130, 210, 255))
                    updateConnectionStatus()
                }
            } catch (e: Exception) {
                dispatchUi {
                    status.text = "●  MODÈLE INSTALLÉ — CHARGEMENT EN ATTENTE"
                    engineStatusView?.text = "Chargement différé : ${e.message ?: e.javaClass.simpleName}"
                    engineStatusView?.setTextColor(Color.rgb(255, 195, 90))
                    updateConnectionStatus()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_SEND) handleIncomingWebShare(intent)
    }

    /** Reçoit une URL partagée depuis Chrome ou un navigateur, puis demande confirmation avant téléchargement. */
    private fun handleIncomingWebShare(source: Intent) {
        if (source.type != "text/plain") return
        val sharedText = source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val sharedUrl = Regex("https?://[^\\s<>]+").find(sharedText)?.value?.trimEnd('.', ',', ';', ')', ']', '}')
        if (sharedUrl.isNullOrBlank()) {
            Toast.makeText(this, "Aucun lien web reconnu dans le partage.", Toast.LENGTH_LONG).show()
            return
        }
        val sharedTitle = source.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("ENREGISTRER DANS LA MÉMOIRE LOCALE")
            .setMessage("Télécharger cette page et l'indexer pour la consulter hors connexion ?\n\n$sharedUrl\n\nLe contenu restera dans le stockage privé d'ORION.")
            .setPositiveButton("TÉLÉCHARGER") { _, _ ->
                worker.execute {
                    try {
                        val page = com.orion.assistant.core.WebPageDownloader().download(sharedUrl)
                        val saved = knowledgeBase.saveWebPage(page.url, page.title.ifBlank { sharedTitle }, page.text)
                        dispatchUi {
                            Toast.makeText(this, "Page enregistrée hors ligne : ${saved.name}", Toast.LENGTH_LONG).show()
                            showKnowledgeSettings()
                        }
                    } catch (e: Exception) {
                        dispatchUi {
                            AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("TÉLÉCHARGEMENT IMPOSSIBLE")
                                .setMessage(e.message ?: "La page n'a pas pu être enregistrée.")
                                .setPositiveButton("OK", null).show()
                        }
                    }
                }
            }.setNegativeButton("ANNULER", null).show()
        setIntent(Intent(this, MainActivity::class.java))
    }

    /** Ignore worker callbacks queued after the Activity has been destroyed. */
    private fun dispatchUi(action: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) action()
        }
    }

    /** Analyse le ton du message pour adapter le style, sans prétendre diagnostiquer la personnalité. */
    private fun conversationStyleContext(message: String): String {
        val q = java.text.Normalizer.normalize(message.lowercase(Locale.FRENCH), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val mode = when {
            listOf("ennuie", "ennui", "triste", "fatigue", "seul", "stress", "deprime").any { q.contains(it) } ->
                "conversation détendue et attentive : accueille le ressenti sans dramatiser, propose un échange naturel ou une idée simple"
            listOf("mdr", "lol", "blague", "rigole", "drole", "haha").any { q.contains(it) } ->
                "humour léger et complice, répartie originale, jamais humiliant ni agressif"
            listOf("devoir", "cours", "etud", "exercice", "examen", "apprendre").any { q.contains(it) } ->
                "mode étude : pédagogue, patient, structuré, encourageant et précis"
            listOf("code", "bug", "android", "apk", "programme", "technique", "compiler").any { q.contains(it) } ->
                "mode technique : direct, rigoureux, concret, étapes vérifiables et vocabulaire adapté"
            listOf("science", "physique", "chimie", "recherche", "hypothese", "univers").any { q.contains(it) } ->
                "mode scientifique : curieux, méthodique, distingue faits, hypothèses et incertitudes"
            listOf("urgent", "important", "serieux", "problème", "probleme", "decision").any { q.contains(it) } ->
                "mode sérieux : calme, respectueux, clair et sans plaisanterie déplacée"
            else -> "conversation naturelle : chaleureuse, fluide, attentive, concise et capable de relancer avec une question pertinente"
        }
        return "STYLE DE CONVERSATION À ADAPTER : $mode. Observe uniquement les indices du message et du contexte récent; ne prétends pas connaître ou diagnostiquer le tempérament profond. Varie naturellement l'adresse : Emmanu en échange amical, chef pour mission ou technique, collègue pour étude/science, sans répéter le nom à chaque phrase. Tu peux engager une petite relance pertinente quand le contexte s'y prête, sans insister."
    }
    private fun sessionGreeting(): String {
        val greetings = listOf(
            "Bonjour, Emmanu. ORION est opérationnel et prêt à vous assister. Que souhaitez-vous accomplir aujourd'hui ?",
            "Bonjour, chef. Initialisation terminée. Tous les systèmes conversationnels sont disponibles. Je vous écoute.",
            "Bienvenue, monsieur. ORION est à votre disposition. Quelle mission souhaitez-vous me confier ?",
            "Ah, Emmanu, vous voilà enfin. Je commençais presque à croire que vous aviez trouvé un moyen de vous débrouiller sans moi. Que puis-je faire pour vous ?",
            "Chef, une nouvelle journée apporte de nouvelles possibilités. J'ai quelques pistes à vous proposer. Par quoi souhaitez-vous commencer ?",
            "Interface activée. Protocoles conversationnels initialisés. Intelligence ORION en ligne. En attente de vos instructions, Emmanu.",
            "Emmanu, j'ai besoin de votre attention. Une situation nécessite une analyse immédiate. Voici les informations disponibles.",
            "Alors, chef, que prépare-t-on aujourd'hui ? J'espère que cette fois, votre ambition a prévu un budget pour les imprévus.",
            "Excellent travail, Emmanu. Le résultat est à la hauteur de vos efforts. Je recommande de poursuivre dans cette direction.",
            "Très bien, chef. Je reste disponible lorsque vous souhaiterez reprendre nos activités. À bientôt, Emmanu."
        )
        val chosen = prefs.getInt("orion_greeting_index", -1)
        if (chosen in greetings.indices) return greetings[chosen]
        val recentUserText = historySnapshot().lastOrNull { it.role == "user" }?.content.orEmpty()
            .lowercase(Locale.FRENCH)
        if (recentUserText.contains("ennui") || recentUserText.contains("ennuie")) {
            return "Alors, Emmanu, on reprend notre discussion ? J'ai quelques idées pour chasser l'ennui, mais je peux aussi simplement discuter avec toi."
        }
        return when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Bonjour Emmanu. La journée démarre. Tu as quelque chose en tête ou on commence tranquillement par discuter ?"
            in 12..17 -> "Salut Emmanu. Comment se déroule ta journée ? Je suis prêt pour une mission, une étude ou une conversation tranquille."
            else -> "Bonsoir Emmanu. On fait le point sur la journée, on avance sur un projet, ou on discute un peu ?"
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun panel(color: Int = cardColor, stroke: Int = cyan, radius: Float = 22f) =
        hudPanel(color, stroke)

    private fun text(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            // Les libellés et contrôles restent tactiles ; la sélection est activée
            // explicitement uniquement dans les zones de contenu autorisées.
            setTextIsSelectable(false)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /**
     * Style commun à tous les champs de saisie : texte saisi et indication en blanc,
     * avec un accent cyan cohérent avec l'interface ORION.
     */
    private fun styleInputField(field: EditText): EditText {
        field.setTextColor(Color.WHITE)
        field.setHintTextColor(Color.WHITE)
        field.backgroundTintList = android.content.res.ColorStateList.valueOf(cyan)
        return field
    }

    private fun buildHome() {
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        // Le noyau ORION est désormais une véritable couche d'arrière-plan plein écran.
        // Les panneaux et commandes restent au premier plan, sans supprimer le visuel central.
        window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(backgroundColor))
            statusBarColor = backgroundColor
            navigationBarColor = backgroundColor
            if (Build.VERSION.SDK_INT >= 29) {
                isStatusBarContrastEnforced = false
                isNavigationBarContrastEnforced = false
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
            // Keep the foreground transparent so the planet dashboard remains visible.
            setBackgroundColor(Color.TRANSPARENT)
        }
        var reactorTouchTarget: OrionDashboardView? = null
        val layeredRoot = object : FrameLayout(this) {
            private var reactorGesture = false
            override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                val target = reactorTouchTarget
                if (target != null) {
                    val origin = IntArray(2)
                    target.getLocationOnScreen(origin)
                    val x = event.rawX - origin[0]
                    val y = event.rawY - origin[1]
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            reactorGesture = target.isReactorTouch(x, y)
                            if (reactorGesture) return true
                        }
                        android.view.MotionEvent.ACTION_MOVE -> if (reactorGesture) return true
                        android.view.MotionEvent.ACTION_UP -> if (reactorGesture) {
                            reactorGesture = false
                            if (target.isReactorTouch(x, y)) this@MainActivity.showConversationDialog(true)
                            return true
                        }
                        android.view.MotionEvent.ACTION_CANCEL -> if (reactorGesture) {
                            reactorGesture = false
                            return true
                        }
                    }
                }
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            setBackground(spaceBackgroundDrawable())
            clipChildren = false
            clipToPadding = false
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) insets.getInsets(WindowInsets.Type.systemBars()) else null
            view.setPadding(bars?.left ?: insets.systemWindowInsetLeft,
                bars?.top ?: insets.systemWindowInsetTop,
                bars?.right ?: insets.systemWindowInsetRight,
                bars?.bottom ?: insets.systemWindowInsetBottom)
            insets
        }

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pageScroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        pageScroll.addView(content)

        // Barre supérieure en trois zones : identité à gauche, états centrés exactement,
        // commandes nommées à droite. Le FrameLayout évite que les boutons décalent le centre.
        val header = FrameLayout(this).apply {
            setPadding(dp(2), dp(2), dp(2), dp(2))
            clipChildren = false
            clipToPadding = false
        }
        val identityColumn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Identité ORION agrandie : logo, nom complet, date et horloge restent alignés à gauche.
        identityColumn.addView(BlackHoleLogoView(this), LinearLayout.LayoutParams(dp(36), dp(36)))
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), 0, 0, 0)
        }
        brandText.addView(text("ORION", 14.5f, Color.rgb(238, 248, 255), true).apply {
            letterSpacing = .16f
            gravity = Gravity.START
        })
        brandText.addView(text("ASSISTANT INTELLIGENT", 6.6f, Color.rgb(159, 207, 242), true).apply {
            letterSpacing = .045f
            gravity = Gravity.START
            maxLines = 1
        })
        hudDateText = text("", 9.4f, Color.rgb(153, 236, 218), true).apply {
            gravity = Gravity.START
            maxLines = 1
        }
        hudTimeText = text("", 17.5f, Color.rgb(245, 250, 255), true).apply {
            gravity = Gravity.START
            maxLines = 1
        }
        brandText.addView(hudDateText)
        brandText.addView(hudTimeText)
        identityColumn.addView(brandText)
        header.addView(identityColumn, FrameLayout.LayoutParams(dp(138), dp(64), Gravity.START or Gravity.CENTER_VERTICAL))

        // Une seule ligne centrale : statut système, icône réseau conservée et état de connexion.
        val statusColumn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(7), dp(5), dp(7))
            background = hudPanel(cardColor, cyan)
        }
        systemStatusView = text("● ACTIF", 7.3f, Color.rgb(91, 242, 159), true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val initialNetworkIcon = OrionIconView(this, "wifi", Color.rgb(91, 220, 255))
        networkIconView = initialNetworkIcon
        statusColumn.addView(systemStatusView)
        statusColumn.addView(initialNetworkIcon,
            LinearLayout.LayoutParams(dp(17), dp(17)).apply {
                leftMargin = dp(5)
                rightMargin = dp(3)
            })
        val networkLabel = text("CONNECTÉ", 7.3f, Color.rgb(202, 235, 255), true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }
        networkStatusView = networkLabel
        statusColumn.addView(networkLabel)
        header.addView(statusColumn, FrameLayout.LayoutParams(dp(132), dp(42), Gravity.CENTER))

        val headerActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        notificationControl = hudControlButton(
            if (prefs.getBoolean("orion_notifications_enabled", true)) "🔔" else "🔕",
            "NOTIFICATIONS", "Notifications ORION : activer ou désactiver"
        ) { toggleOrionNotifications() }
        notificationControl?.textSize = 7.2f
        headerActions.addView(notificationControl, LinearLayout.LayoutParams(dp(61), dp(47)).apply {
            rightMargin = dp(2)
        })
        val settingsControl = hudControlButton("⚙", "PARAMÈTRES", "Ouvrir les paramètres et le menu ORION") {
            showSettingsMenu()
        }
        settingsControl.textSize = 7.2f
        headerActions.addView(settingsControl, LinearLayout.LayoutParams(dp(61), dp(47)))
        header.addView(headerActions, FrameLayout.LayoutParams(dp(124), dp(47), Gravity.END or Gravity.CENTER_VERTICAL))
        content.addView(header, LinearLayout.LayoutParams(-1, dp(68)).apply { bottomMargin = dp(4) })
        hudHandler.removeCallbacks(hudClockTick)
        hudClockTick.run()

        // Le visuel du centre est dessiné derrière toute l'interface, à l'échelle de l'écran.
        // Il conserve sa zone interactive au centre pour ouvrir la conversation ORION.
        val dashboard = OrionDashboardView(
            this,
            selectedInterface,
            prefs.getFloat("orion_halo_intensity", 0.72f),
            prefs.getFloat("orion_orbit_speed", 0.65f),
            prefs.getBoolean("orion_constellations_enabled", true),
            prefs.getString("orion_planet_style", "OCEAN").orEmpty(),
            prefs.getFloat("orion_planet_scale", 1.0f),
            prefs.getFloat("orion_planet_atmosphere", 0.72f)
        ).apply {
            contentDescription = "Planète bleue ORION en arrière-plan. Toucher la planète pour ouvrir les messages."
            isClickable = true
            var reactorGesture = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        reactorGesture = isReactorTouch(event.x, event.y)
                        if (reactorGesture) view.parent.requestDisallowInterceptTouchEvent(true)
                        reactorGesture
                    }
                    android.view.MotionEvent.ACTION_MOVE -> reactorGesture && isReactorTouch(event.x, event.y)
                    android.view.MotionEvent.ACTION_UP -> {
                        val activate = reactorGesture && isReactorTouch(event.x, event.y)
                        reactorGesture = false
                        if (activate) showConversationDialog(true)
                        activate
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        reactorGesture = false
                        false
                    }
                    else -> false
                }
            }
        }
        reactorTouchTarget = dashboard
        layeredRoot.addView(dashboard, FrameLayout.LayoutParams(-1, -1))
        // Espace flexible : ancre le bloc de bienvenue et les deux panneaux d'état
        // au bas de la zone défilante, juste au-dessus des actions rapides.
        content.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        // Accueil ORION : déplacé vers la partie basse du tableau de bord.
        val welcomePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = hudPanel(cardColor, cyan)
            isClickable = true
            isFocusable = true
            contentDescription = "Bienvenue Emmanuel. Ouvrir l'onglet des messages ORION."
            setOnClickListener { showConversationDialog(false) }
        }
        welcomePanel.addView(text("BIENVENUE, EMMANUEL", 11f, Color.rgb(203, 228, 255), true).apply {
            gravity = Gravity.CENTER
            isClickable = false
        })
        welcomePanel.addView(text("TOUCHER POUR OUVRIR LES MESSAGES", 7f, Color.rgb(125, 178, 211), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
            isClickable = false
        })
        status = text("●  ORION EST À VOTRE ÉCOUTE", 7.5f, Color.rgb(160, 215, 226), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        welcomePanel.addView(status)
        content.addView(welcomePanel, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(7)
            bottomMargin = dp(5)
        })

        content.addView(text("STATUT DU MOTEUR IA", 9f, cyan, true).apply {
            setPadding(dp(3), dp(8), 0, dp(4))
        })
        val engineCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = panel()
        }
        val model = ggufStore.activeFile()
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val selectedProvider = prefs.getString("ai_provider", "GEMINI").orEmpty()
        val remoteEndpointReady = selectedProvider.equals("GEMINI", true) ||
            !prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).isNullOrBlank()
        val engineReady = if (localMode) model != null && OrionNeuralEngine.shared.isAvailable() && OrionNeuralEngine.shared.isLoaded(model.absolutePath)
            else SecretStore.get(this).isNotBlank() && remoteEndpointReady
        val engineHeading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        engineHeading.addView(OrionIconView(this, "engine", cyan), LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(7) })
        engineHeading.addView(text(if (engineReady) "CONFIGURATION DISPONIBLE" else "CONFIGURATION À TERMINER", 11f,
            if (engineReady) Color.rgb(47, 220, 77) else Color.rgb(255, 195, 90), true))
        engineCard.addView(engineHeading)
        engineStatusView = text(if (localMode) (model?.name ?: "Aucun modèle GGUF importé")
            else if (engineReady) "Connexion configurée ; disponibilité distante à vérifier lors d'une requête."
            else "Ajoute une clé API dans les réglages ou configure un modèle local.",
            10f, Color.rgb(207, 232, 255)).apply { setPadding(0, dp(3), 0, 0) }
        engineCard.addView(engineStatusView)
        content.addView(engineCard)

        content.addView(text("ÉTAT DU SYSTÈME", 9f, cyan, true).apply {
            setPadding(dp(3), dp(6), 0, dp(4))
        })
        val info = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val totalRam = (info.totalMem / (1024 * 1024)).coerceAtLeast(1)
        val freeRam = info.availMem / (1024 * 1024)
        val ramPercent = (((totalRam - freeRam).coerceAtLeast(0) * 100) / totalRam).toInt().coerceIn(0, 100)
        val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val storagePercent = (((stat.totalBytes - stat.availableBytes).coerceAtLeast(0L) * 100L) / stat.totalBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
        val systemPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(6), dp(5), dp(6))
            background = panel()
        }
        metricCard(systemPanel, "CPU", "cpu", "—", Runtime.getRuntime().availableProcessors().toString() + " cœurs", null) { showCpuDetails() }
        metricCard(systemPanel, "RAM", "ram", "$ramPercent %", "$freeRam Mo libres", ramPercent) { showRamDetails() }
        metricCard(systemPanel, "STOCKAGE", "storage", "$storagePercent %", (stat.availableBytes / (1024L * 1024L)).toString() + " Mo libres", storagePercent) { showStorageDetails() }
        metricCard(systemPanel, "MÉMOIRE", "memory", if (memoryPolicy.isEnabled()) "ON" else "OFF",
            "souvenirs", null) { showMemory() }
        content.addView(systemPanel)

        // Réorganisation explicite : l'état système précède désormais le statut du moteur IA.
        if (content.childCount >= 4) {
            val statusStart = content.childCount - 4
            val engineHeadingView = content.getChildAt(statusStart)
            val engineCardView = content.getChildAt(statusStart + 1)
            val systemHeadingView = content.getChildAt(statusStart + 2)
            val systemPanelView = content.getChildAt(statusStart + 3)
            content.removeViews(statusStart, 4)
            content.addView(systemHeadingView)
            content.addView(systemPanelView)
            content.addView(engineHeadingView)
            content.addView(engineCardView)
        }

        root.addView(pageScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Menu supprimé du dock : les rubriques sont regroupées dans la liste Paramètres.
        // Les actions rapides reprennent exactement le langage visuel du panneau ÉTAT DU SYSTÈME.
        val actionsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, 0)
            background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        }
        actionsPanel.addView(text("ACTIONS RAPIDES", 9.2f, cyan, true).apply {
            setPadding(dp(3), 0, 0, dp(3))
        })
        val actionStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actionCard(actionStrip, "RECHERCHE", "Web / fichiers", "knowledge") { showSearchChoices() }
        actionCard(actionStrip, "TÂCHE", "Liste / nouvelle", "tasks") { showQuickTaskMenu() }
        actionCard(actionStrip, "ARRÊT VOCAL", "Couper la voix", "stop") { stopOrionSpeech() }
        actionCard(actionStrip, "DIAGNOSTIC", "Moteur IA", "info") { showEngineDiagnostic() }
        actionsPanel.addView(actionStrip, LinearLayout.LayoutParams(-1, dp(58)))
        root.addView(actionsPanel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        layeredRoot.addView(root, FrameLayout.LayoutParams(-1, -1))
        setContentView(layeredRoot)
        refreshStatus()
    }

    private fun hudPanel(fill: Int, accent: Int): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = fill
                style = android.graphics.Paint.Style.FILL
            }
            private val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = dp(3).toFloat()
                color = accent
                alpha = 72
            }
            private val linePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = dp(1.35f.toInt()).toFloat()
            }
            private val frameTick = Runnable { invalidateSelf() }
            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                if (b.width() <= 0 || b.height() <= 0) return
                // Phase fondée sur le temps absolu : aucun compteur ne revient à zéro.
                // La rotation reste continue, sans pause perceptible à la jonction d'un tour.
                val angle = (System.nanoTime() / 1_000_000_000.0 * 2.05).toFloat()
                val dx = kotlin.math.cos(angle) * b.width() * .58f
                val dy = kotlin.math.sin(angle) * b.height() * .58f
                val auroraColors = intArrayOf(
                    accent, Color.rgb(57, 221, 255), Color.rgb(111, 126, 255),
                    Color.rgb(194, 157, 255), Color.rgb(255, 116, 208),
                    Color.rgb(78, 244, 184), Color.rgb(205, 255, 128), accent
                )
                val shader = android.graphics.LinearGradient(
                    b.exactCenterX() - dx, b.exactCenterY() - dy,
                    b.exactCenterX() + dx, b.exactCenterY() + dy,
                    auroraColors, null, android.graphics.Shader.TileMode.CLAMP
                )
                linePaint.shader = shader
                glowPaint.shader = shader
                val radius = dp(13).toFloat().coerceAtMost(b.height() / 2f)
                canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(),
                    b.bottom.toFloat(), radius, radius, fillPaint)
                canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(),
                    b.bottom.toFloat(), radius, radius, glowPaint)
                canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(),
                    b.bottom.toFloat(), radius, radius, linePaint)
                scheduleSelf(frameTick, 45L)
            }
            override fun setAlpha(alpha: Int) { fillPaint.alpha = alpha; linePaint.alpha = alpha; invalidateSelf() }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { fillPaint.colorFilter = filter; linePaint.colorFilter = filter; invalidateSelf() }
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    private fun spaceBackgroundDrawable(): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            private val frame = Runnable { invalidateSelf() }
            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                if (b.width() <= 0 || b.height() <= 0) return
                paint.style = android.graphics.Paint.Style.FILL
                paint.shader = android.graphics.RadialGradient(
                    b.width() * .48f, b.height() * .38f, maxOf(b.width(), b.height()) * .88f,
                    when (selectedInterface) {
                        "NEO_DARK" -> intArrayOf(Color.rgb(20, 38, 34), Color.rgb(7, 13, 16), Color.rgb(2, 5, 8))
                        "SATELLITE" -> intArrayOf(Color.rgb(58, 43, 23), Color.rgb(18, 22, 32), Color.rgb(5, 8, 16))
                        "LIGHT_STARK" -> intArrayOf(Color.rgb(232, 241, 252), Color.rgb(205, 220, 239), Color.rgb(170, 192, 220))
                        else -> intArrayOf(Color.rgb(9, 27, 61), Color.rgb(4, 12, 32), Color.rgb(1, 4, 15))
                    },
                    null, android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(b, paint)
                paint.shader = null
                val t = System.nanoTime() / 1_000_000_000.0
                for (i in 0 until 118) {
                    val x = b.left + ((i * 83 + 29) % 997) / 997f * b.width()
                    val y = b.top + ((i * 149 + 61) % 991) / 991f * b.height()
                    val pulse = (kotlin.math.sin(t * (.32 + (i % 6) * .09) + i * 1.7) + 1.0) * .5
                    val alpha = (38 + pulse * 190).toInt().coerceIn(0, 228)
                    paint.color = (alpha shl 24) or (if (i % 9 == 0) 0xA9DFFF else 0xDDEEFF)
                    val radius = .45f + (i % 4) * .25f + pulse.toFloat() * .35f
                    canvas.drawCircle(x, y, radius, paint)
                    if (i % 17 == 0) {
                        paint.color = ((alpha / 4) shl 24) or 0x66BFFF
                        canvas.drawCircle(x, y, radius * 3f, paint)
                    }
                }
                // Petites constellations visibles sur tout le fond, avec des départs décalés.
                val stars = arrayOf(
                    floatArrayOf(.06f,.22f, .11f,.17f, .17f,.20f, .22f,.12f, .28f,.16f),
                    floatArrayOf(.68f,.09f, .73f,.15f, .80f,.11f, .86f,.18f, .93f,.13f),
                    floatArrayOf(.04f,.70f, .10f,.64f, .16f,.69f, .22f,.62f, .29f,.67f),
                    floatArrayOf(.62f,.77f, .69f,.71f, .76f,.78f, .83f,.70f, .91f,.76f),
                    floatArrayOf(.34f,.42f, .40f,.37f, .47f,.43f, .53f,.36f, .59f,.41f)
                )
                val colors = intArrayOf(0xFF65DFFF.toInt(), 0xFFB9A2FF.toInt(),
                    0xFF75F0CF.toInt(), 0xFFFFA5DF.toInt(), 0xFF91BFFF.toInt())
                for (g in stars.indices) {
                    val phase = ((t * .024 + g * .187) % 1.0).toFloat()
                    val fadeIn = ((phase - .04f) / .14f).coerceIn(0f, 1f)
                    val fadeOut = ((.82f - phase) / .19f).coerceIn(0f, 1f)
                    val visibility = fadeIn * fadeOut
                    if (visibility <= .02f) continue
                    paint.style = android.graphics.Paint.Style.STROKE
                    paint.strokeWidth = 1.05f
                    paint.strokeCap = android.graphics.Paint.Cap.ROUND
                    paint.color = colors[g]
                    paint.alpha = (visibility * 150f).toInt()
                    val count = stars[g].size / 2
                    for (n in 0 until count - 1) {
                        canvas.drawLine(
                            b.left + stars[g][n * 2] * b.width(),
                            b.top + stars[g][n * 2 + 1] * b.height(),
                            b.left + stars[g][(n + 1) * 2] * b.width(),
                            b.top + stars[g][(n + 1) * 2 + 1] * b.height(), paint
                        )
                    }
                    paint.style = android.graphics.Paint.Style.FILL
                    for (n in 0 until count) {
                        val x = b.left + stars[g][n * 2] * b.width()
                        val y = b.top + stars[g][n * 2 + 1] * b.height()
                        val flicker = .7f + .3f * kotlin.math.sin(t * 1.1 + g + n * 1.3).toFloat()
                        paint.alpha = (visibility * flicker * 245f).toInt().coerceIn(0, 255)
                        canvas.drawCircle(x, y, 1.8f, paint)
                        paint.alpha = (visibility * flicker * 65f).toInt()
                        canvas.drawCircle(x, y, 5f, paint)
                    }
                }
                paint.alpha = 255
                paint.style = android.graphics.Paint.Style.FILL
                scheduleSelf(frame, 110L)
            }
            override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
            override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
        }

    private fun hudControlText(glyph: String, label: String): CharSequence {
        if (label.isBlank()) return glyph
        return android.text.SpannableString("$glyph\n$label").apply {
            setSpan(android.text.style.RelativeSizeSpan(1.65f), 0, glyph.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun hudControlButton(glyph: String, label: String, description: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = hudControlText(glyph, label)
            textSize = 7.2f
            setTextColor(Color.rgb(211, 233, 255))
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            setPadding(dp(2), dp(1), dp(2), dp(1))
            background = hudPanel(cardColor, cyan)
            contentDescription = description
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private val workspaceStore by lazy { OrionWorkspaceStore(this) }

    private fun showModuleCenter() {
        val items = arrayOf("Missions", "Projets", "Laboratoire technique", "Recherche documentaire", "Stratégie", "Mémoire", "Profil utilisateur", "Modèles IA", "Plugins", "Exporter les espaces", "Sécurité", "Diagnostic", "Voix", "Personnalisation")
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("CENTRES ORION").setItems(items) { _, i ->
            when (i) {
                0 -> showWorkspace("MISSIONS", "MISSIONS")
                1 -> showWorkspace("PROJETS", "PROJETS")
                2 -> showWorkspace("TECH LAB", "TECH LAB")
                3 -> showKnowledgeSettings()
                4 -> showWorkspace("STRATEGIE", "STRATEGIE")
                5 -> showMemory()
                6 -> showUserProfile()
                7 -> showLocalModelSettings()
                8 -> showPluginCenter()
                9 -> exportWorkspace()
                10 -> showSecurityCenter()
                11 -> showEngineDiagnostic()
                12 -> showAiSettings()
                13 -> showInterfaceSettings()
            }
        }.setNegativeButton("FERMER", null).show()
    }

    private fun showWorkspace(title: String, category: String) {
        val entries = workspaceStore.list(category)
        val summary = if (entries.isEmpty()) "Aucune fiche." else entries.joinToString("\n\n") { it.title + "\n" + it.body.take(180) }
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle(title).setMessage(summary)
            .setPositiveButton("AJOUTER") { _, _ -> createWorkspaceEntry(title, category) }
            .setNegativeButton("FERMER", null).show()
    }

    private fun createWorkspaceEntry(title: String, category: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val name = styleInputField(EditText(this).apply { hint = "Titre" })
        val body = styleInputField(EditText(this).apply { hint = "Notes et contenu"; minLines = 4 })
        box.addView(name); box.addView(body)
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("NOUVELLE FICHE • " + title).setView(box)
            .setPositiveButton("ENREGISTRER") { _, _ -> Toast.makeText(this, if (workspaceStore.add(category, name.text.toString(), body.text.toString())) "Fiche enregistrée." else "Titre et contenu requis.", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("ANNULER", null).show()
    }

    private fun showPluginCenter() {
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("PLUGIN MANAGER")
            .setMessage("Les connecteurs externes ne sont pas encore intégrés. Modules natifs : moteur IA, GGUF local, documents, tâches, mémoire et actions Android autorisées.")
            .setPositiveButton("MOTEUR IA") { _, _ -> showAiSettings() }.setNegativeButton("FERMER", null).show()
    }

    private fun exportWorkspace() {
        val send = Intent(Intent.ACTION_SEND).apply { type = "application/json"; putExtra(Intent.EXTRA_TEXT, workspaceStore.exportJson()) }
        startActivity(Intent.createChooser(send, "Exporter ORION"))
    }

    private fun showSecurityCenter() {
        val mic = if (prefs.getBoolean("orion_continuous_mic_enabled", false)) "Micro continu actif au premier plan" else "Micro continu désactivé"
        val memory = if (memoryPolicy.isEnabled()) "Mémoire activée" else "Mémoire désactivée"
        val report = mic + "\n" + memory + "\nClés API protégées par Android Keystore. Mémoire chiffrée AES-GCM. Réseau HTTPS. Réveil permanent en arrière-plan non disponible dans cette version."
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("SECURITY CENTER").setMessage(report)
            .setPositiveButton("DIAGNOSTIC") { _, _ -> showEngineDiagnostic() }.setNegativeButton("FERMER", null).show()
    }

    private fun showSelfCritique() {
        val report = OrionGovernanceCore.runSelfCritique(this)
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("ORION • AUTOCRITIQUE")
            .setMessage(report)
            .setPositiveButton("RELANCER L’AUDIT") { _, _ -> showSelfCritique() }
            .setNeutralButton("HISTORIQUE") { _, _ ->
                AlertDialog.Builder(this, R.style.OrionDialogTheme)
                    .setTitle("JOURNAL D’ÉVOLUTION")
                    .setMessage(OrionGovernanceCore.history(this).ifBlank { "Aucun audit enregistré." })
                    .setPositiveButton("FERMER", null).show()
            }
            .setNegativeButton("FERMER", null).show()
    }

    private fun showSettingsMenu() {
        var settingsDialog: AlertDialog? = null
        val entries = listOf(
            Triple("home", "Accueil", "Revenir au tableau de bord"),
            Triple("knowledge", "Savoirs et connaissances", "Sources, documents et bibliothèque"),
            Triple("interface", "Personnaliser l'interface", "Régler les couleurs, halos et constellations"),
            Triple("voice", "Voix IA", "Choisir et régler la voix d'ORION"),
            Triple("identity", "Identité et protection", "Profil personnel, portrait et accès protégé"),
            Triple("local", "IA locale et modèles GGUF", "Importer et gérer un modèle local"),
            Triple("engine", "Moteur IA et connexion", "Réglages du moteur et du service IA"),
            Triple("wifi", "Wi-Fi et réseau", "État et réglages de connexion"),
            Triple("tasks", "Tâches et rappels", "Consulter et organiser les tâches"),
            Triple("messages", "Notifications", "Activer ou désactiver les alertes ORION"),
            Triple("modules", "Centres ORION", "Missions, projets, recherche, sécurité et export"),
            Triple("info", "À propos d'ORION", "Version et informations de l'application"),
            Triple("evolution", "Autocritique et évolution", "Auditer les blocages, risques et pistes d’amélioration"),
        )
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        entries.forEachIndexed { index, entry ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(6), dp(8), dp(6))
                background = hudPanel(cardColor, cyan)
                isClickable = true
                isFocusable = true
            }
            row.addView(OrionIconView(this, entry.first, when (index % 4) {
                0 -> Color.rgb(85, 220, 255)
                1 -> Color.rgb(185, 181, 255)
                2 -> Color.rgb(91, 235, 183)
                else -> Color.rgb(120, 160, 255)
            }), LinearLayout.LayoutParams(dp(27), dp(27)).apply { rightMargin = dp(10) })
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(text(entry.second, 11.0f, Color.WHITE, true))
            labels.addView(text(entry.third, 8.3f, Color.rgb(190, 221, 246)))
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(row, LinearLayout.LayoutParams(-1, dp(54)).apply {
                bottomMargin = dp(3)
            })
            row.setOnClickListener {
                settingsDialog?.dismiss()
                when (index) {
                    0 -> setContentViewAndReturnHome()
                    1 -> showKnowledgeSettings()
                    2 -> showInterfaceSettings()
                    3 -> showVoiceSettings()
                    4 -> showIdentitySecurity()
                    5 -> showLocalModelSettings()
                    6 -> showAiSettings()
                    7 -> startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    8 -> showTasks()
                    9 -> toggleOrionNotifications()
                    10 -> showModuleCenter()
                    11 -> showAbout()
                    12 -> showSelfCritique()
                }
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(2))
            background = spaceBackgroundDrawable()
            addView(text("ORION • CENTRE DE CONTRÔLE", 9f, cyan, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(8))
            })
            addView(scroll, LinearLayout.LayoutParams(-1, -2))
        }
        settingsDialog = AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("PARAMÈTRES ORION")
            .setView(dialogContent)
            .setNegativeButton("FERMER", null)
            .create()
        settingsDialog?.show()
        settingsDialog?.window?.setBackgroundDrawable(hudPanel(cardColor, cyan))
    }

    private fun setContentViewAndReturnHome() {
        buildHome()
    }

    private fun showQuickTaskMenu() {
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("ACTIONS DES TÂCHES")
            .setItems(arrayOf("Afficher les tâches", "Créer une nouvelle tâche")) { _, which ->
                if (which == 0) showTasks() else showCreateTask()
            }
            .setNegativeButton("FERMER", null)
            .show()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ORION_NOTIFICATION_CHANNEL,
                "Notifications ORION",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alertes locales liées au moteur et aux tâches ORION."
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun postOrionNotification(title: String, message: String) {
        if (!prefs.getBoolean("orion_notifications_enabled", true) || !hasNotificationPermission()) return
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            this, ORION_NOTIFICATION_ID, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, ORION_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(ORION_NOTIFICATION_ID, notification)
    }

    private fun toggleOrionNotifications() {
        // Android 13+ exige un accord runtime avant le premier envoi.
        if (!hasNotificationPermission()) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS
            )
            return
        }
        val enabled = !prefs.getBoolean("orion_notifications_enabled", true)
        prefs.edit().putBoolean("orion_notifications_enabled", enabled).apply()
        updateNotificationControl()
        if (enabled) {
            postOrionNotification("Notifications ORION activées", "Les alertes locales sont maintenant autorisées.")
        } else {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ORION_NOTIFICATION_ID)
        }
        Toast.makeText(this, if (enabled) "Notifications ORION activées." else "Notifications ORION désactivées.", Toast.LENGTH_SHORT).show()
    }

    private fun updateNotificationControl() {
        notificationControl?.text = if (prefs.getBoolean("orion_notifications_enabled", true))
            hudControlText("🔔", "NOTIFICATIONS") else hudControlText("🔕", "NOTIFICATIONS")
        notificationControl?.setTextColor(if (prefs.getBoolean("orion_notifications_enabled", true)) Color.rgb(130, 230, 178) else Color.rgb(179, 190, 205))
    }

    private fun updateConnectionStatus() {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork
        val capabilities = network?.let { manager.getNetworkCapabilities(it) }
        val connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transportIcon = when {
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "connections"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "connections"
            else -> "wifi"
        }
        val iconState = "$transportIcon:$connected"
        if (networkIconState != iconState) {
            networkIconView?.let { icon ->
                val parent = icon.parent as? LinearLayout
                val index = parent?.indexOfChild(icon) ?: -1
                if (parent != null && index >= 0) {
                    parent.removeViewAt(index)
                    val replacement = OrionIconView(this, transportIcon,
                        if (connected) Color.rgb(91, 220, 255) else Color.rgb(255, 166, 135))
                    networkIconView = replacement
                    parent.addView(replacement, index, LinearLayout.LayoutParams(dp(19), dp(19)).apply { rightMargin = dp(4) })
                }
            }
            networkIconState = iconState
        }
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val generationVerified = prefs.getBoolean("orion_local_generation_verified", false)
        val engineOk = (if (localMode) isAiEngineConfiguredOrLoaded() && generationVerified else isAiEngineConfiguredOrLoaded() && connected)
        systemStatusView?.text = if (engineOk) "● IA OK" else "● IA À VÉRIFIER"
        systemStatusView?.setTextColor(if (engineOk) Color.rgb(91, 242, 159) else Color.rgb(255, 166, 135))
        networkStatusView?.text = if (connected) "CONNECTÉ" else "DÉCONNECTÉ"
        networkStatusView?.setTextColor(if (connected) Color.rgb(110, 238, 255) else Color.rgb(255, 166, 135))
    }

    private fun iconButton(icon: String, description: String, action: () -> Unit): View =
        FrameLayout(this).apply {
            background = panel()
            contentDescription = description
            isClickable = true
            isFocusable = true
            addView(OrionIconView(this@MainActivity, icon, cyan),
                FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER))
            setOnClickListener { action() }
        }

    private fun actionCard(parent: LinearLayout, title: String, subtitle: String, icon: String, action: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = panel(cardColor, Color.argb(190, Color.red(cyan), Color.green(cyan), Color.blue(cyan)), 13f)
            isClickable = true
            isFocusable = true
            contentDescription = "$title — $subtitle"
            setOnClickListener { action() }
        }
        card.addView(OrionIconView(this@MainActivity, icon, cyan),
            LinearLayout.LayoutParams(dp(23), dp(23)).apply { bottomMargin = dp(2) })
        card.addView(text(title, 7.2f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
        card.addView(text(subtitle, 6.2f, Color.rgb(190, 222, 246)).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
        parent.addView(card, LinearLayout.LayoutParams(0, dp(58), 1f).apply {
            setMargins(dp(2), 0, dp(2), 0)
        })
    }

    private fun showSearchChoices() {
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("RECHERCHE ORION")
            .setItems(arrayOf("Rechercher sur le Web", "Rechercher dans les fichiers locaux", "Importer un fichier de connaissance")) { _, which ->
                when (which) {
                    0 -> {
                        val query = styleInputField(EditText(this).apply { hint = "Que veux-tu rechercher ?" })
                        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("RECHERCHE WEB").setView(query)
                            .setPositiveButton("RECHERCHER") { _, _ ->
                                val q = query.text.toString().trim()
                                if (q.isNotBlank()) {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
                                    Toast.makeText(this, "Dans Chrome : ouvre une page, puis Partager → ORION pour l'enregistrer hors ligne.", Toast.LENGTH_LONG).show()
                                }
                            }.setNegativeButton("ANNULER", null).show()
                    }
                    1 -> showKnowledgeSettings()
                    2 -> {
                        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
                        startActivityForResult(pick, REQUEST_KNOWLEDGE_IMPORT)
                    }
                }
            }.setNegativeButton("FERMER", null).show()
    }

    private fun showCreateTask() {
        val title = styleInputField(EditText(this).apply { hint = "Description de la tâche" })
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("CRÉER UNE TÂCHE").setView(title)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val value = title.text.toString().trim()
                if (value.isNotBlank()) {
                    val tasks = prefs.getStringSet("orion_tasks", emptySet()).orEmpty().toMutableSet()
                    tasks.add("${System.currentTimeMillis()}|$value")
                    prefs.edit().putStringSet("orion_tasks", tasks).apply()
                    Toast.makeText(this, "Tâche enregistrée.", Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton("ANNULER", null).show()
    }

    private fun showTasks() {
        OrionAgendaTasks.open(this)
    }

    private fun showAbout() {
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("À PROPOS D'ORION")
            .setMessage("ORION ULTIMATE\nAssistant personnel IA\n\nInterface Jarvis • Moteur IA connecté ou local GGUF • Mémoire locale • Recherche documentaire.")
            .setPositiveButton("OK", null).show()
    }

    private fun metricCard(parent: LinearLayout, title: String, icon: String, value: String, detail: String, percent: Int?, action: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(5), dp(3), dp(5))
            background = panel(cardColor, Color.argb(165, Color.red(cyan), Color.green(cyan), Color.blue(cyan)), 13f)
            isClickable = true
            isFocusable = true
            contentDescription = "$title — $value. Appuyer pour les détails."
            setOnClickListener { action() }
        }
        val halo = FrameLayout(this)
        halo.addView(MetricHaloView(this, percent), FrameLayout.LayoutParams(dp(39), dp(39)))
        halo.addView(OrionIconView(this@MainActivity, icon, cyan),
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        card.addView(halo, LinearLayout.LayoutParams(dp(39), dp(39)).apply { bottomMargin = dp(3) })
        card.addView(text(title, 7.5f, cyan, true).apply { gravity = Gravity.CENTER })
        card.addView(text(value, 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(1))
        })
        card.addView(text(detail, 6.5f, Color.rgb(207, 232, 255)).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
        parent.addView(card, LinearLayout.LayoutParams(0, dp(91), 1f).apply {
            setMargins(dp(3), dp(2), dp(3), dp(2))
        })
    }

    private inner class MetricHaloView(context: Context, private val percent: Int?) : View(context) {
        private val haloPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(cx, cy) - dp(3).toFloat()
            haloPaint.style = android.graphics.Paint.Style.FILL
            haloPaint.shader = android.graphics.RadialGradient(cx, cy, radius * 1.35f,
                intArrayOf(Color.argb(95, Color.red(cyan), Color.green(cyan), Color.blue(cyan)),
                    Color.argb(24, Color.red(cyan), Color.green(cyan), Color.blue(cyan)), Color.TRANSPARENT),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, radius * 1.35f, haloPaint)
            haloPaint.shader = null
            haloPaint.style = android.graphics.Paint.Style.STROKE
            haloPaint.strokeWidth = dp(2).toFloat()
            haloPaint.color = Color.argb(90, Color.red(cyan), Color.green(cyan), Color.blue(cyan))
            canvas.drawCircle(cx, cy, radius, haloPaint)
            haloPaint.strokeWidth = dp(3).toFloat()
            haloPaint.strokeCap = android.graphics.Paint.Cap.ROUND
            haloPaint.color = cyan
            val sweep = (percent?.coerceIn(0, 100) ?: 100) * 3.6f
            canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, -90f, sweep, false, haloPaint)
        }
    }

    private fun showRamDetails() {
        val info = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val total = info.totalMem / (1024L * 1024L)
        val available = info.availMem / (1024L * 1024L)
        val used = (total - available).coerceAtLeast(0L)
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("▣  MÉMOIRE RAM")
            .setMessage("Utilisée : $used Mo\nDisponible : $available Mo\nTotal : $total Mo\n\nValeurs de la mémoire système Android.")
            .setPositiveButton("OK", null).show()
    }

    private fun showStorageDetails() {
        val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val total = stat.totalBytes / (1024L * 1024L)
        val free = stat.availableBytes / (1024L * 1024L)
        val used = (total - free).coerceAtLeast(0L)
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("▤  STOCKAGE INTERNE")
            .setMessage("Utilisé : $used Mo\nLibre : $free Mo\nTotal : $total Mo")
            .setPositiveButton("GÉRER") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
                    .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }.setNegativeButton("FERMER", null).show()
    }

    private fun showCpuDetails() {
        val cores = Runtime.getRuntime().availableProcessors()
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "inconnue"
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("◈  PROCESSEUR")
            .setMessage("Cœurs logiques accessibles : $cores\nArchitecture : $abi\nAndroid : ${Build.VERSION.RELEASE}\n\nAndroid ne fournit pas une mesure CPU globale fiable à toutes les applications. ORION affiche les informations matérielles sans inventer un pourcentage.")
            .setPositiveButton("OK", null).show()
    }
    private fun quickButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val icon = when (label) {
            "ACCUEIL" -> "home"
            "MESSAGES" -> "messages"
            "MÉMOIRE", "CONTEXTE" -> "memory"
            "SAVOIRS" -> "knowledge"
            "THÈMES" -> "interface"
            "RÉGLAGES", "PARAM." -> "settings"
            "APPEL" -> "phone"
            "TÂCHES" -> "tasks"
            "INFO" -> "info"
            "QUITTER" -> "exit"
            else -> "engine"
        }
        val button = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(1), dp(3), dp(1), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.argb(145, Color.red(cardColor), Color.green(cardColor), Color.blue(cardColor)))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.argb(125, Color.red(cyan), Color.green(cyan), Color.blue(cyan)))
            }
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { action() }
        }
        button.addView(OrionIconView(this, icon, cyan), LinearLayout.LayoutParams(dp(15), dp(15)))
        button.addView(text(label, 6.5f, Color.rgb(222, 243, 255), true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        parent.addView(button, LinearLayout.LayoutParams(-1, dp(25)).apply {
            setMargins(dp(1), dp(1), dp(1), dp(1))
        })
    }

    private fun showConversationDialog(voice: Boolean) {
        voiceConversationMode = voice
        val dialog = Dialog(this)
        conversationDialog = dialog
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xE9081728.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), cyan)
            }
        }
        val titleRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = text(if (voice) "ORION • CONVERSATION VOCALE" else "ORION • MESSAGES", 15f, cyan, true)
        titleRow.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        stopSpeechButton = Button(this).apply {
            text = "■ STOP"; isAllCaps = false; setTextColor(Color.WHITE); background = panel(Color.rgb(115, 35, 45), Color.rgb(255, 115, 125))
            contentDescription = "Arrêter ou relancer la lecture vocale d'ORION"
            setOnClickListener { toggleSpeechPlayback() }
        }
        titleRow.addView(stopSpeechButton, LinearLayout.LayoutParams(dp(86), dp(42)).apply { rightMargin = dp(5) })
        val close = Button(this).apply {
            text = "✕"; isAllCaps = false; setTextColor(Color.WHITE); background = panel()
            setOnClickListener { dialog.dismiss() }
        }
        titleRow.addView(close, LinearLayout.LayoutParams(dp(44), dp(42)))
        shell.addView(titleRow)
        shell.addView(text(
            if (voice) "Le réacteur est votre accès direct à la voix. Les échanges restent visibles ici."
            else "Tous vos échanges avec ORION, dans un espace dédié.",
            10f, Color.rgb(170, 205, 230)
        ).apply { setPadding(0, dp(4), 0, dp(8)) })
        val transcriptScroll = ScrollView(this).apply { isFillViewport = false; clipToPadding = false }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(8))
        }
        scroll = transcriptScroll
        transcriptScroll.addView(messages)
        shell.addView(transcriptScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = styleInputField(EditText(this).apply {
            hint = if (voice) "Votre message à ORION…" else "Écrire un message…"
            textSize = 14f; maxLines = 3; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND; background = panel(); setPadding(dp(12), dp(8), dp(12), dp(8))
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val mic = Button(this).apply {
            text = "🎙"; isAllCaps = false; setTextColor(cyan); background = panel()
            contentDescription = "Démarrer la reconnaissance vocale"
            setOnClickListener { startVoiceInput() }
        }
        composer.addView(mic, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(5), 0, 0, 0) })
        val send = Button(this).apply {
            text = "➤"; isAllCaps = false; setTextColor(Color.WHITE); background = panel(Color.rgb(0, 95, 155))
            setOnClickListener { sendMessage() }
        }
        composer.addView(send, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(5), 0, 0, 0) })
        shell.addView(composer)
        dialog.setContentView(shell)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.48f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setBackgroundBlurRadius(dp(24))
            // Hauteur adaptable : Android réduit la fenêtre quand le clavier apparaît.
            // Le transcript (poids 1) se rétracte, tandis que le compositeur reste visible au-dessus du clavier.
            setLayout(
                (resources.displayMetrics.widthPixels - dp(20)).coerceAtLeast(dp(280)),
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
        }
        dialog.setOnDismissListener {
            if (conversationDialog === dialog) conversationDialog = null
            voiceConversationMode = false
        }
        dialog.show()
        updateSpeechPlaybackButton()
        dialog.window?.apply {
            // Hauteur adaptable : Android réduit la fenêtre quand le clavier apparaît.
            // Le transcript (poids 1) se rétracte, tandis que le compositeur reste visible au-dessus du clavier.
            setLayout(
                (resources.displayMetrics.widthPixels - dp(20)).coerceAtLeast(dp(280)),
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        val saved = historySnapshot()
        if (saved.isEmpty()) addBubble("ORION", "Centre de commande prêt. Configure le moteur IA dans les réglages pour activer le raisonnement.")
        else saved.forEach { addBubble(if (it.role == "user") "VOUS" else "ORION", it.content) }
        if (requestInProgress) showThinkingIndicator()
        if (voice) {
            input.requestFocus()
            if (!continuousMicEnabled) startVoiceInput()
        }
    }

    /** Trois points animés, alignés à gauche sous le dernier message utilisateur. */
    private fun showThinkingIndicator() {
        if (!::messages.isInitialized || thinkingIndicator?.parent === messages) return

        // Indicateur explicite et bien visible pendant toute l'inférence.
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = panel(cardColor, cyan, 18f)
            contentDescription = "ORION réfléchit"
            elevation = dp(3).toFloat()
        }
        val label = text("ORION RÉFLÉCHIT", 10f, cyan, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            letterSpacing = .08f
        }
        row.addView(label, LinearLayout.LayoutParams(-2, dp(22)).apply {
            setMargins(0, 0, dp(9), 0)
        })

        repeat(3) { index ->
            val dot = text("●", 10f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(dp(5).toFloat(), 0f, 0f, cyan)
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(16), dp(24)).apply {
                setMargins(dp(1), 0, dp(1), 0)
            })
            val bounce = android.animation.ObjectAnimator.ofFloat(
                dot, View.TRANSLATION_Y, 0f, -dp(6).toFloat(), 0f
            ).apply {
                duration = 620L
                startDelay = index * 150L
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.RESTART
            }
            val pulse = android.animation.ObjectAnimator.ofFloat(
                dot, View.ALPHA, .25f, 1f, .25f
            ).apply {
                duration = 620L
                startDelay = index * 150L
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.RESTART
            }
            thinkingAnimators += bounce
            thinkingAnimators += pulse
        }

        thinkingIndicator = row
        messages.addView(row, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.START
            setMargins(dp(3), dp(4), dp(2), dp(9))
        })
        row.bringToFront()
        thinkingAnimators.forEach { it.start() }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun hideThinkingIndicator() {
        thinkingAnimators.forEach { it.cancel() }
        thinkingAnimators.clear()
        val indicator = thinkingIndicator ?: return
        (indicator.parent as? android.view.ViewGroup)?.removeView(indicator)
        indicator.animate().cancel()
        thinkingIndicator = null
    }

    private fun copyTextToClipboard(label: String, value: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        Toast.makeText(this, "Texte copié.", Toast.LENGTH_SHORT).show()
    }
    private fun copyActionButton(): TextView = TextView(this).apply { text="▣ COPIER"; textSize=9f; setTextColor(cyan); gravity=Gravity.CENTER; setPadding(dp(9),dp(6),dp(9),dp(6)); background=hudPanel(cardColor,cyan) }

    private fun addBubble(who: String, body: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = panel(if (who == "VOUS") Color.rgb(7, 48, 83) else cardColor,
                if (who == "VOUS") Color.rgb(29, 131, 201) else Color.rgb(24, 100, 160), 18f)
        }
        card.addView(text(who, 10f, cyan, true))
        card.addView(text(body, 14f).apply { setPadding(0, dp(5), 0, 0); setTextIsSelectable(true) })
        card.addView(copyActionButton().apply { setOnClickListener { copyTextToClipboard("Message ORION", body) } }, LinearLayout.LayoutParams(-2,-2).apply { gravity=Gravity.END; topMargin=dp(5) })
        val bubbleWidth = (resources.displayMetrics.widthPixels * .84f).toInt()
        messages.addView(card, LinearLayout.LayoutParams(bubbleWidth, -2).apply {
            gravity = if (who == "VOUS") Gravity.END else Gravity.START
            setMargins(dp(2), dp(4), dp(2), dp(4))
        })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun processNextQueuedCommand() {
        if (isWritingResponse || requestInProgress || queuedCommands.isEmpty()) return
        val next = queuedCommands.removeFirst()
        input.setText(next)
        queuedBubbleAlreadyShown = true
        sendMessage()
    }

    private fun addBubbleProgressively(who: String, body: String, speakWhileWriting: Boolean = true) {
        isWritingResponse = true
        lastSpeechText = body
        val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(13),dp(10),dp(13),dp(10)); background=panel(cardColor,cyan,18f) }
        card.addView(text(who,10f,cyan,true))
        val output=text("",14f).apply { setPadding(0,dp(5),0,0); setTextIsSelectable(true) }; card.addView(output)
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.END }
        actions.addView(copyActionButton().apply { setOnClickListener { copyTextToClipboard("Réponse ORION",body) } })
        val stop=TextView(this).apply { text="Ⅱ ARRÊTER"; textSize=9f; setTextColor(Color.rgb(255,170,170)); gravity=Gravity.CENTER; setPadding(dp(9),dp(6),dp(9),dp(6)); background=hudPanel(cardColor,Color.rgb(210,85,100)) }
        actions.addView(stop,LinearLayout.LayoutParams(-2,-2).apply { leftMargin=dp(6) }); card.addView(actions,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(5) })
        messages.addView(card,LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(4),0,dp(4)) })
        val content=body.take(12000); var index=0; var spokenUntil=0; var stopped=false; var firstSpeech=true; var frame=0
        val readAloud = speakWhileWriting && prefs.getBoolean("voice_read_aloud",true)
        speechPausedByUser = false
        speechManualReplay = false
        if (readAloud) {
            speechPlaybackActive = true
            updateSpeechPlaybackButton()
            if (speechReady) applyVoicePreferences()
        }
        val ticker=object:Runnable { override fun run() {
            if(stopped || !card.isAttachedToWindow) return
            index=(index+24).coerceAtMost(content.length); frame++; output.text=content.substring(0,index)
            if(readAloud && !speechPausedByUser && !speechManualReplay) {
                val visible=content.substring(spokenUntil,index)
                val boundary=maxOf(visible.lastIndexOf('.'),visible.lastIndexOf('!'),visible.lastIndexOf('?'),visible.lastIndexOf('\n'),visible.lastIndexOf(';'))
                if(boundary>=0) { val segment=visible.substring(0,boundary+1).trim(); spokenUntil+=boundary+1
                    if(segment.isNotBlank()) { val engine=speech; if(speechReady && engine!=null) { engine.speak(segment,if(firstSpeech) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,null,"orion-live-${++speechUtteranceSequence}"); firstSpeech=false } else pendingSpeechQueue.addLast(segment) }
                }
            }
            // Le défilement est regroupé : ne pas forcer un layout complet à chaque fragment.
            if(frame % 3 == 0 || index >= content.length) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            if(index<content.length) output.postDelayed(this,45L)
            else {
                if(readAloud && !speechPausedByUser && !speechManualReplay) { val tail=content.substring(spokenUntil).trim(); if(tail.isNotBlank()) { val engine=speech; if(speechReady && engine!=null) engine.speak(tail,if(firstSpeech) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,null,"orion-live-tail-${++speechUtteranceSequence}") else pendingSpeechQueue.addLast(tail) } }
                speechManualReplay = false
                isWritingResponse = false
                output.post { processNextQueuedCommand() }
            }
        } }
        stop.setOnClickListener { AlertDialog.Builder(this,R.style.OrionDialogTheme).setTitle("ARRÊTER LA RÉDACTION ?").setMessage("ORION cessera d'afficher la suite et interrompra la lecture vocale. Tu pourras envoyer une autre commande.").setNegativeButton("CONTINUER",null).setPositiveButton("ARRÊTER") { _,_ -> stopped=true; output.removeCallbacks(ticker); stopOrionSpeech(); isWritingResponse=false; stop.text="✓ ARRÊTÉ"; stop.isEnabled=false; processNextQueuedCommand() }.show() }
        output.post(ticker)
    }

    private fun sendMessage() {
        if (!::input.isInitialized || !::messages.isInitialized) return
        val message = input.text.toString().trim()
        if (message.isEmpty()) {
            Toast.makeText(this, "Écris un message avant de l’envoyer.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isWritingResponse) {
            queuedCommands.addLast(message)
            input.setText("")
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
            addBubble("VOUS • COMMANDE EN ATTENTE", message)
            status.text = "●  COMMANDE MISE EN FILE — EXÉCUTION APRÈS LA RÉDACTION"
            return
        }
        if (requestInProgress) {
            Toast.makeText(this, "ORION traite déjà une demande. Patiente un instant.", Toast.LENGTH_SHORT).show()
            return
        }
        requestInProgress = true
        input.setText("")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
        if (conversationDialog == null) showConversationDialog(false)
        hideThinkingIndicator()
        if (queuedBubbleAlreadyShown) queuedBubbleAlreadyShown = false else addBubble("VOUS", message)
        showThinkingIndicator()
        appendHistory(OrionAiClient.Turn("user", message))
        saveHistory()
        status.text = "●  ORION ANALYSE VOTRE DEMANDE…"

        worker.execute {
            try {
                val memoryAnswer = processMemoryCommand(message)
                if (memoryAnswer != null) {
                    appendHistory(OrionAiClient.Turn("assistant", memoryAnswer))
                    saveHistory()
                    dispatchUi {
                        hideThinkingIndicator()
                        addBubbleProgressively("ORION", memoryAnswer)
                        status.text = "●  MÉMOIRE LOCALE"
                    }
                    return@execute
                }
                val localModeRequested = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
                // Le mode choisi est strict : ONLINE ne bascule jamais silencieusement vers GGUF.
                // Une clé absente doit produire un diagnostic API clair, pas appeler le moteur local.
                if (localModeRequested) {
                    // Les salutations simples sont traitées immédiatement : un petit GGUF lent
                    // ne doit jamais bloquer une conversation ordinaire sur un simple bonjour.
                    if (isSimpleGreeting(message)) {
                        val greeting = "Bonjour ! ORION est à ton écoute. Que souhaites-tu faire aujourd'hui ?"
                        appendHistory(OrionAiClient.Turn("assistant", greeting))
                        saveHistory()
                        dispatchUi {
                            hideThinkingIndicator()
                            addBubbleProgressively("ORION", greeting)
                            status.text = "●  ORION • CONVERSATION LOCALE"
                            status.setTextColor(Color.rgb(112, 220, 190))
                        }
                        return@execute
                    }
                    // Les commandes système explicites ne doivent pas attendre le chargement du LLM.
                    val localAction = localSettingsAction(message)
                    if (localAction != null) {
                        val actionAnswer = OrionActionExecutor(this).executeIfRequested(localAction, message)
                        if (actionAnswer != null) {
                            appendHistory(OrionAiClient.Turn("assistant", actionAnswer))
                            saveHistory()
                            dispatchUi {
                                hideThinkingIndicator()
                                addBubbleProgressively("ORION", actionAnswer)
                                status.text = "●  COMMANDE ANDROID EXÉCUTÉE"
                            }
                            return@execute
                        }
                    }
                    val modelFile = ggufStore.activeFile()
                    if (modelFile == null) {
                        if (!prefs.getBoolean("orion_autonomous_engine_enabled", true)) {
                            throw IllegalStateException("Aucun modèle local n'est installé. Ouvre PARAMÈTRES > MOTEUR IA LOCAL et choisis « Télécharger le modèle recommandé » (environ 491 Mo).")
                        }
                        val memories = if (memoryPolicy.isEnabled() && isOwnerAuthenticated()) personalMemory.search(message, 6) else emptyList()
                        val passages = knowledgeBase.retrieve(message, 5)
                        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                        val activeNetwork = connectivity.activeNetwork
                        val capabilities = activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
                        val internetAvailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        val fallback = OrionAnswerEngine().answer(message, memories, passages, internetAvailable)
                        val fallbackText = fallback.text + "\n\nLe modèle neuronal local n'est pas installé : ORION utilise son moteur de recherche et de mémoire en secours."
                        appendHistory(OrionAiClient.Turn("assistant", fallbackText))
                        saveHistory()
                        dispatchUi {
                            hideThinkingIndicator()
                            addBubbleProgressively("ORION • MODE SECOURS", fallbackText)
                            status.text = "●  ORION CORE • SECOURS SANS MODÈLE"
                            status.setTextColor(Color.rgb(112, 220, 190))
                        }
                        return@execute
                    }
                    val engine = OrionNeuralEngine.shared
                    val memories = if (memoryPolicy.isEnabled() && isOwnerAuthenticated()) personalMemory.search(message, 6) else emptyList()
                    val passages = knowledgeBase.retrieve(message, 5)
                    val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val activeNetwork = connectivity.activeNetwork
                    val capabilities = activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
                    val internetAvailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

                    // Les demandes sur l'état et les capacités d'ORION sont déterministes :
                    // elles ne doivent jamais dépendre d'une génération lente du petit GGUF.
                    if (isOrionSelfDiagnosticRequest(message)) {
                        val report = buildOrionSelfDiagnostic()
                        appendHistory(OrionAiClient.Turn("assistant", report))
                        saveHistory()
                        dispatchUi {
                            hideThinkingIndicator()
                            addBubbleProgressively("ORION • AUTODIAGNOSTIC", report)
                            status.text = "●  AUTODIAGNOSTIC LOCAL TERMINÉ"
                            status.setTextColor(Color.rgb(112, 220, 190))
                        }
                        return@execute
                    }

                    // Recherche locale prioritaire : une réponse présente dans les documents
                    // ou la mémoire est rendue directement, sans bloquer sur llama.cpp.
                    val coreAnswer = OrionAnswerEngine().answer(message, memories, passages, internetAvailable)
                    if (coreAnswer.usedLocal > 0) {
                        appendHistory(OrionAiClient.Turn("assistant", coreAnswer.text))
                        saveHistory()
                        dispatchUi {
                            hideThinkingIndicator()
                            addBubbleProgressively("ORION • CONNAISSANCES LOCALES", coreAnswer.text)
                            status.text = "●  ORION CORE • RÉPONSE LOCALE"
                            status.setTextColor(Color.rgb(112, 220, 190))
                        }
                        return@execute
                    }
                    // Seules les sources publiques non personnelles servent de contexte au GGUF.
                    val researchContext = if (coreAnswer.usedWeb > 0) coreAnswer.text.take(700) else ""
                    dispatchUi { status.text = "●  CHARGEMENT DU MODÈLE ORION…" }
                    ensureLocalModelLoaded(modelFile, engine)
                    dispatchUi { status.text = "●  GÉNÉRATION DE LA RÉPONSE…" }
                    val queryPlan = OrionReasoningCore.plan(message)
                    val localContext = buildString {
                        append(conversationStyleContext(message))
                        append(" | Type de demande : ").append(OrionReasoningCore.intentLabel(queryPlan.intent))
                        if (queryPlan.focus.isNotBlank()) append(" | Sujet : ").append(queryPlan.focus.take(80))
                        append(" | Profil : ").append(if (isOwnerAuthenticated()) userProfile.contextForAssistant().take(180) else "profil verrouillé")
                        append(" | État : ").append(OrionSelfModel.snapshot(this@MainActivity).take(80))
                        append(" | Gouvernance : ").append(OrionGovernanceCore.snapshot(this@MainActivity).take(80))
                    }
                    val localPrompt = buildLocalPrompt(localContext, researchContext)
                    val generatedAnswer = engine.generate(modelFile, localPrompt, 96)
                    val actionMessage = OrionActionExecutor(this)
                        .executeIfRequested(localSettingsAction(message), message)
                    val answer = if (actionMessage != null) "$generatedAnswer\n\n$actionMessage" else generatedAnswer
                    appendHistory(OrionAiClient.Turn("assistant", answer))
                    saveHistory()
                    prefs.edit().putBoolean("orion_local_generation_verified", true).apply()
                    dispatchUi {
                        hideThinkingIndicator()
                        addBubbleProgressively("ORION • IA LOCALE", answer)
                        status.text = "●  MOTEUR GGUF LOCAL ACTIF"
                    }
                    return@execute
                }
                val provider = prefs.getString("ai_provider", "GEMINI").orEmpty()
                val endpoint = prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).orEmpty()
                val model = prefs.getString("ai_model", DEFAULT_AI_MODEL).orEmpty()
                val key = SecretStore.get(this)
                if (model.isBlank() || (!provider.equals("GEMINI", true) && endpoint.isBlank())) {
                    throw IllegalStateException("Configure le fournisseur et le modèle IA dans ⚙.")
                }
                if (key.isBlank()) {
                    throw IllegalStateException("Ajoute la clé API du fournisseur sélectionné dans ⚙ pour activer le moteur connecté.")
                }
                // Confidentialité par défaut : le profil et les souvenirs locaux ne sont
                // jamais envoyés à un fournisseur externe. Seul l'historique de cette
                // conversation est transmis pour répondre à la demande en cours.
                val requestTurns = mutableListOf<OrionAiClient.Turn>()
                requestTurns += historySnapshot().takeLast(16)
                // Le mode ONLINE reste strictement en ligne : une erreur API
                // est affichée telle quelle et ne déclenche jamais silencieusement le GGUF.
                val result = OrionAiClient.respond(endpoint, model, key, requestTurns, provider,
                    "ORION — règles de fonctionnement :\n" + OrionSelfModel.snapshot(this) +
                    "\n\n" + OrionGovernanceCore.snapshot(this) +
                    "\n\n" + conversationStyleContext(message))
                val actionMessage = OrionActionExecutor(this).executeIfRequested(result.action, message)
                val answer = if (actionMessage != null) "${result.answer}\n\n$actionMessage" else result.answer
                appendHistory(OrionAiClient.Turn("assistant", answer))
                saveHistory()
                dispatchUi {
                    hideThinkingIndicator()
                    addBubbleProgressively("ORION", answer)
                    status.text = "●  IA CONNECTÉE"
                }
            } catch (e: Exception) {
                val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
                if (localMode) prefs.edit().putBoolean("orion_local_generation_verified", false).apply()
                recordEngineDiagnostic("Génération de réponse", e)
                val error = e.message ?: e.javaClass.simpleName.ifBlank { "Erreur inconnue" }
                val displayedAnswer = if (localMode) {
                    val fallback = runCatching {
                        val memories = if (memoryPolicy.isEnabled() && isOwnerAuthenticated()) personalMemory.search(message, 6) else emptyList()
                        val passages = knowledgeBase.retrieve(message, 5)
                        OrionAnswerEngine().answer(message, memories, passages, false)
                    }.getOrNull()
                    if (fallback != null && fallback.usedLocal > 0) {
                        fallback.text + "\n\nLe modèle neuronal local n'a pas terminé cette génération. ORION CORE a fourni les informations locales disponibles. Diagnostic : " + error.take(260)
                    } else {
                        "Le moteur neuronal local n'a pas terminé la génération et n'a produit aucun token. " +
                            "Le mode local reste actif ; aucune clé API n'a été utilisée. " +
                            "Diagnostic : " + error.take(420) +
                            "\n\nTu peux encore utiliser les réponses de la base de connaissances locale."
                    }
                } else {
                    "Traitement interrompu : $error"
                }
                appendHistory(OrionAiClient.Turn("assistant", displayedAnswer))
                saveHistory()
                dispatchUi {
                    hideThinkingIndicator()
                    addBubbleProgressively(if (localMode) "ORION • MODE SECOURS LOCAL" else "ORION • DIAGNOSTIC", displayedAnswer)
                    status.text = if (localMode) "●  ORION CORE • SECOURS LOCAL" else "●  ÉCHEC DU MOTEUR — VOIR LE DIAGNOSTIC"
                    status.setTextColor(if (localMode) Color.rgb(112, 220, 190) else Color.rgb(255, 120, 100))
                    engineStatusView?.text = if (localMode) "Génération GGUF interrompue ; réponses locales de secours disponibles." else "Dernière tentative échouée. Ouvre DIAGNOSTIC pour consulter le rapport."
                    engineStatusView?.setTextColor(if (localMode) Color.rgb(130, 210, 255) else Color.rgb(255, 145, 120))
                    updateConnectionStatus()
                }
            } finally {
                dispatchUi { requestInProgress = false }
            }
        }
    }

    /**
     * Actions hors-ligne volontairement limitées aux réglages Android non sensibles.
     * Une formulation impérative explicite est exigée avant d'ouvrir un écran système.
     */
    private fun isSimpleGreeting(raw: String): Boolean {
        val normalized = java.text.Normalizer.normalize(raw.trim().lowercase(Locale.FRENCH), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.matches(Regex("(?:(?:bonjour|bonsoir|salut|coucou|hello|hey)(?: orion)?|orion (?:bonjour|bonsoir|salut|coucou|hello|hey))"))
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
    private fun isOrionSelfDiagnosticRequest(raw: String): Boolean {
        val normalized = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase(Locale.FRENCH)
        val asksCapabilities = normalized.contains("capacite") || normalized.contains("fonction disponible")
        val asksStatus = normalized.contains("diagnostic") || normalized.contains("moteur ia") ||
            normalized.contains("moteur local") || normalized.contains("etat de ton systeme")
        val refersToOrion = normalized.contains("orion") || normalized.contains("ton systeme") ||
            normalized.contains("tes capacites") || normalized.contains("ton moteur") ||
            normalized.contains("prepare toi a travailler")
        return (asksCapabilities && refersToOrion) || (asksStatus && refersToOrion) ||
            normalized.contains("diagnostic general de ton systeme")
    }

    /** Rapport local sans inférence : l'autodiagnostic reste disponible même si le GGUF bloque. */
    private fun buildOrionSelfDiagnostic(): String {
        val model = ggufStore.activeFile()
        val engine = OrionNeuralEngine.shared
        val loaded = model != null && engine.isLoaded(model.absolutePath)
        val nativeAvailable = engine.isAvailable()
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val ramAvailableMb = memoryInfo.availMem / (1024L * 1024L)
        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork
        val caps = network?.let { connectivity.getNetworkCapabilities(it) }
        val internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val diagnostic = engine.diagnosticSummary()
        val generationState = when {
            diagnostic.contains("état=ERREUR GÉNÉRATION") -> "NON OPÉRATIONNELLE : la dernière génération a échoué."
            diagnostic.contains("résultat=succès") -> "TESTÉE : une génération locale a déjà abouti."
            loaded -> "NON CONFIRMÉE : le modèle est chargé, mais une génération réussie reste à valider."
            else -> "NON TESTÉE : le modèle n'est pas actuellement chargé."
        }
        return buildString {
            append("Bonjour. Voici mon autodiagnostic réel.\n\n")
            append("• Mode : LOCAL ; aucune API n'est utilisée.\n")
            append("• Bibliothèque llama.cpp : ").append(if (nativeAvailable) "disponible" else "indisponible").append(".\n")
            append("• Modèle GGUF : ").append(model?.name ?: "aucun modèle actif").append(".\n")
            append("• Chargement : ").append(if (loaded) "modèle chargé en mémoire" else "modèle non chargé").append(".\n")
            append("• Génération neuronale : ").append(generationState).append("\n")
            append("• Base documentaire locale : ").append(knowledgeBase.countSources()).append(" source(s) indexable(s).\n")
            append("• Internet : ").append(if (internet) "disponible, mais non requis en mode local" else "non validé").append(".\n")
            append("• RAM disponible : environ ").append(ramAvailableMb).append(" Mo.\n\n")
            append("Capacités hors ligne : recherche dans les documents intégrés/importés, consultation de la mémoire locale si activée, commandes locales prises en charge et génération par GGUF lorsque l'inférence fonctionne. ")
            append("Limites : la base de connaissances n'est pas exhaustive ; les PDF image nécessitent encore un OCR ; le réveil vocal permanent en arrière-plan n'est pas garanti.\n\n")
            append("Diagnostic détaillé : ").append(diagnostic.take(900))
        }
    }

    private fun buildLocalPrompt(selfContext: String, supplementalContext: String = ""): String {
        val turns = historySnapshot()
        val question = turns.lastOrNull { it.role == "user" }?.content.orEmpty()
        val memories = if (memoryPolicy.isEnabled() && isOwnerAuthenticated()) personalMemory.search(question, 4) else emptyList()
        val localReferences = knowledgeBase.retrieve(question, 3).joinToString("\n\n") {
            "[Source locale : " + it.source + "]\n" + it.text
        }
        val references = listOf(localReferences, supplementalContext.trim())
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        return LocalChatTemplate.build(turns, memories, references, selfContext)
    }

    private fun showLocalModelSettings() {
        val model = ggufStore.activeFile()
        val localToggle = CheckBox(this).apply {
            text = "Utiliser le moteur local (sans API)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        }
        val nativeState = if (OrionNeuralEngine.shared.isAvailable()) "disponible" else "INDISPONIBLE"
        val engine = OrionNeuralEngine.shared
        val loaded = model != null && engine.isLoaded(model.absolutePath)
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val ramMb = memoryInfo.availMem / (1024 * 1024)
        val modelInfo = if (model == null) "Aucun modèle importé." else
            "Modèle : ${model.name}\nTaille : ${model.length() / (1024 * 1024)} Mo\nFichier : ${model.absolutePath}"
        val engineState = when {
            !OrionNeuralEngine.shared.isAvailable() -> "BIBLIOTHÈQUE NATIVE INDISPONIBLE"
            model == null -> "MODÈLE GGUF ABSENT"
            loaded && prefs.getBoolean("orion_local_generation_verified", false) -> "GÉNÉRATION LOCALE TESTÉE AVEC SUCCÈS"
            loaded -> "MODÈLE CHARGÉ — TEST DE GÉNÉRATION NON EFFECTUÉ"
            else -> "MODÈLE IMPORTÉ — PAS ENCORE CHARGÉ"
        }
        val downloadButton = Button(this).apply {
            text = "TÉLÉCHARGER LE MODÈLE RECOMMANDÉ (≈491 Mo)"
        }
        val engineTestButton = Button(this).apply {
            text = "TESTER LA GÉNÉRATION LOCALE"
            isEnabled = model != null && OrionNeuralEngine.shared.isAvailable()
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 8)
            addView(text("$modelInfo\nBibliothèque native : $nativeState\nÉtat réel : $engineState\nRAM disponible : ${ramMb} Mo", 13f, Color.LTGRAY).apply { setTextIsSelectable(true) })
            addView(localToggle)
            addView(downloadButton)
            addView(engineTestButton)
            addView(text("Modèle Qwen 0.5B Instruct GGUF Q4_K_M. Le test lance une vraie génération locale courte, sans API et sans envoyer de données. Le téléchargement reste facultatif et nécessite environ 491 Mo.", 12f, Color.LTGRAY))
        }
        val dialog = AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("MOTEUR IA LOCAL — GGUF")
            .setView(box)
            .setPositiveButton("ENREGISTRER", null)
            .setNeutralButton("IMPORTER UN GGUF", null)
            .setNegativeButton("FERMER", null)
            .create()
        engineTestButton.setOnClickListener {
            val activeModel = ggufStore.activeFile()
            if (activeModel == null) {
                Toast.makeText(this, "Installe ou importe d'abord un modèle GGUF.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            engineTestButton.isEnabled = false
            status.text = "● TEST RÉEL DU MOTEUR IA LOCAL…"
            worker.execute {
                try {
                    ensureLocalModelLoaded(activeModel)
                    val answer = OrionNeuralEngine.shared.selfTest(activeModel)
                    prefs.edit().putBoolean("orion_local_generation_verified", true).apply()
                    dispatchUi {
                        engineTestButton.isEnabled = true
                        status.text = "● MOTEUR IA LOCAL VALIDÉ"
                        engineStatusView?.text = "Test réel réussi. Réponse du modèle : ${answer.take(80)}"
                        engineStatusView?.setTextColor(Color.rgb(130, 220, 170))
                        Toast.makeText(this, "Test local réussi : ${answer.take(60)}", Toast.LENGTH_LONG).show()
                        updateConnectionStatus()
                    }
                } catch (error: Exception) {
                    prefs.edit().putBoolean("orion_local_generation_verified", false).apply()
                    recordEngineDiagnostic("TEST GÉNÉRATION LOCALE", error)
                    dispatchUi {
                        engineTestButton.isEnabled = true
                        status.text = "● ÉCHEC DU TEST DU MOTEUR LOCAL"
                        engineStatusView?.text = "Test local échoué : ${error.message ?: error.javaClass.simpleName}"
                        engineStatusView?.setTextColor(Color.rgb(255, 145, 120))
                        Toast.makeText(this, error.message ?: "Test du moteur impossible.", Toast.LENGTH_LONG).show()
                        updateConnectionStatus()
                    }
                }
            }
        }
        downloadButton.setOnClickListener {
            AlertDialog.Builder(this, R.style.OrionDialogTheme)
                .setTitle("Télécharger le modèle local ?")
                .setMessage("Le modèle Qwen 0.5B Instruct fait environ 491 Mo. Il sera téléchargé depuis le dépôt officiel Qwen sur Hugging Face, vérifié comme fichier GGUF, puis conservé dans le stockage privé d'ORION. Le téléchargement utilise Internet et ne transmet aucune donnée personnelle.")
                .setPositiveButton("TÉLÉCHARGER") { _, _ ->
                    downloadButton.isEnabled = false
                    status.text = "● TÉLÉCHARGEMENT DU MODÈLE…"
                    worker.execute {
                        try {
                            val downloaded = ggufStore.downloadRecommended { received, total ->
                                val percent = if (total > 0L) (received * 100L / total).toInt() else 0
                                dispatchUi { status.text = "● TÉLÉCHARGEMENT DU MODÈLE : $percent %" }
                            }
                            ensureLocalModelLoaded(downloaded)
                            prefs.edit().putString("ai_mode", "LOCAL").apply()
                            dispatchUi {
                                downloadButton.isEnabled = true
                                refreshStatus()
                                Toast.makeText(this, "Modèle local installé et chargé. ORION peut répondre hors connexion.", Toast.LENGTH_LONG).show()
                                dialog.dismiss()
                            }
                        } catch (e: Exception) {
                            dispatchUi {
                                downloadButton.isEnabled = true
                                status.text = "● ÉCHEC DU TÉLÉCHARGEMENT DU MODÈLE"
                                Toast.makeText(this, e.message ?: "Téléchargement impossible.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                .setNegativeButton("ANNULER", null)
                .show()
        }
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

    private fun showKnowledgeSettings() {
        val count = knowledgeBase.countSources()
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("CONNAISSANCES LOCALES")
            .setMessage("$count document(s) disponible(s). Bibliothèque locale : PDF textuels, TXT, MD et JSONL. Les PDF originaux sont conservés et leurs pages indexées pour la recherche hors ligne.")
            .setPositiveButton("IMPORTER UN DOCUMENT") { _, _ ->
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(pick, REQUEST_KNOWLEDGE_IMPORT)
            }
            .setNeutralButton("RECONSTRUIRE INDEX") { _, _ ->
                worker.execute {
                    runCatching { knowledgeBase.rebuild() }
                    dispatchUi { Toast.makeText(this, "Index local actualisé.", Toast.LENGTH_SHORT).show() }
                }
            }
            .setNegativeButton("FERMER", null)
            .show()
    }

    private fun importKnowledge(uri: Uri) {
        status.text = "● IMPORTATION DES CONNAISSANCES…"
        worker.execute {
            try {
                val file = knowledgeBase.import(uri)
                dispatchUi {
                    status.text = "● CONNAISSANCES LOCALES PRÊTES"
                    Toast.makeText(this, if (file.extension.equals("pdf", true)) "PDF enregistré et texte indexé par page : " + file.name else "Document ajouté : " + file.name, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                dispatchUi {
                    status.text = "● IMPORT DOCUMENT ÉCHOUÉ"
                    Toast.makeText(this, e.message ?: "Import du document impossible.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun importGguf(uri: Uri) {
        status.text = "●  IMPORTATION DU MODÈLE GGUF…"
        worker.execute {
            try {
                // Évite de conserver en mémoire l'ancien modèle pendant le remplacement du fichier actif.
                OrionNeuralEngine.shared.unload()
                val file = ggufStore.import(uri)
                dispatchUi {
                    AlertDialog.Builder(this, R.style.OrionDialogTheme)
                        .setTitle("Modèle importé")
                        .setMessage("${file.name}\n${file.length() / (1024 * 1024)} Mo\n\nVeux-tu activer le moteur local ?")
                        .setPositiveButton("ACTIVER") { _, _ ->
                            prefs.edit().putString("ai_mode", "LOCAL").apply()
                            loadLocalModel(file.absolutePath)
                        }
                        .setNegativeButton("PLUS TARD", null)
                        .show()
                    status.text = "●  MODÈLE GGUF IMPORTÉ"
                    postOrionNotification("Modèle GGUF importé", "${file.name} est prêt à être activé.")
                }
            } catch (e: Exception) {
                dispatchUi {
                    status.text = "●  IMPORT GGUF ÉCHOUÉ"
                    Toast.makeText(this, e.message ?: "Erreur d'importation.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun ensureLocalModelLoaded(
        modelFile: java.io.File,
        engine: OrionNeuralEngine = OrionNeuralEngine.shared
    ) {
        if (engine.isLoaded(modelFile.absolutePath)) return
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val required = modelFile.length() + 450L * 1024 * 1024
        check(memoryInfo.availMem > required) {
            "Mémoire vive disponible insuffisante pour ce modèle. Ferme les applications inutilisées ou choisis un GGUF plus petit."
        }
        check(engine.load(modelFile, 384)) {
            "Le moteur neuronal ORION n'a pas pu charger ce modèle GGUF. Vérifie sa compatibilité et la mémoire disponible."
        }
    }

    private fun loadLocalModel(path: String) {
        status.text = "●  CHARGEMENT DU MODÈLE LOCAL…"
        worker.execute {
            try {
                val modelFile = java.io.File(path)
                ensureLocalModelLoaded(modelFile)
                dispatchUi {
                    status.text = "●  MOTEUR GGUF LOCAL ACTIF"
                    postOrionNotification("Moteur local ORION prêt", "Le modèle GGUF est chargé et peut répondre hors ligne.")
                    Toast.makeText(this, "Moteur local prêt.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                dispatchUi {
                    status.text = "●  MOTEUR LOCAL INDISPONIBLE"
                    engineStatusView?.text = "Échec du chargement local. Ouvre DIAGNOSTIC pour voir le détail."
                    engineStatusView?.setTextColor(Color.rgb(255, 145, 120))
                    updateConnectionStatus()
                    Toast.makeText(this, e.message ?: "Erreur de chargement.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showInterfaceSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(4))
        }
        box.addView(text("PROFIL D'INTERFACE", 10f, cyan, true))
        val modePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("HUD TACTIQUE / JARVIS", "NEO DARK", "CONSOLE SATELLITE", "LIGHT STARK", "AURORA", "CRIMSON"))
            setSelection(when (selectedInterface) {
                "NEO_DARK" -> 1; "SATELLITE" -> 2; "LIGHT_STARK" -> 3; "AURORA" -> 4; "CRIMSON" -> 5; else -> 0
            })
        }
        box.addView(modePicker)
        box.addView(text("MESSAGE D'ACCUEIL", 9f, Color.WHITE, true).apply { setPadding(0, dp(8), 0, 0) })
        val greetingPicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Classique", "Réveil", "Professionnel", "Humoristique", "Stratégique",
                    "Futuriste", "Urgence", "Détendu", "Félicitations", "Prise de congé"))
            setSelection(prefs.getInt("orion_greeting_index", 0).coerceIn(0, 9))
        }
        box.addView(greetingPicker)
        val accentPicker = Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Bleu holographique", "Cyan", "Violet", "Vert doux")
            )
            setSelection(when (prefs.getString("orion_accent", "BLUE")) {
                "CYAN" -> 1; "VIOLET" -> 2; "GREEN" -> 3; else -> 0
            })
        }
        box.addView(text("COULEUR PRINCIPALE", 9f, Color.WHITE, true))
        box.addView(accentPicker)
        box.addView(text("PERSONNALISATION DE LA PLANÈTE BLEUE", 10f, cyan, true).apply {
            setPadding(0, dp(12), 0, dp(2))
        })
        val planetPicker = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Océan bleu", "Cyan lumineux", "Violet cosmique", "Émeraude")
            )
            setSelection(when (prefs.getString("orion_planet_style", "OCEAN")) {
                "CYAN" -> 1; "VIOLET" -> 2; "EMERALD" -> 3; else -> 0
            })
        }
        box.addView(text("APPARENCE DE LA PLANÈTE", 9f, Color.WHITE, true))
        box.addView(planetPicker)
        fun slider(label: String, key: String, minValue: Int, maxValue: Int, default: Int): SeekBar {
            box.addView(text(label, 9f, Color.WHITE, true).apply { setPadding(0, dp(8), 0, 0) })
            val seek = SeekBar(this).apply {
                max = maxValue - minValue
                progress = (prefs.getInt(key, default) - minValue).coerceIn(0, max)
            }
            box.addView(seek)
            return seek
        }
        val planetScale = slider("TAILLE DE LA PLANÈTE", "orion_planet_scale_percent", 80, 120, 100)
        val atmosphere = slider("INTENSITÉ DE L'ATMOSPHÈRE", "orion_planet_atmosphere_percent", 20, 100, 72)
        val glow = slider("INTENSITÉ DES HALOS", "orion_halo_percent", 20, 100, 72)
        val speed = slider("VITESSE DES ORBITES", "orion_orbit_percent", 20, 120, 65)
        val constellations = CheckBox(this).apply {
            text = "Afficher les constellations célestes"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("orion_constellations_enabled", true)
        }
        box.addView(constellations)
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("PERSONNALISATION JARVIS")
            .setMessage("Personnalise le tableau de bord Jarvis et la planète centrale : palette de la planète, taille, atmosphère, halos et vitesse des orbites.")
            .setView(box)
            .setPositiveButton("APPLIQUER") { _, _ ->
                val interfaceMode = when (modePicker.selectedItemPosition) {
                    1 -> "NEO_DARK"; 2 -> "SATELLITE"; 3 -> "LIGHT_STARK"; 4 -> "AURORA"; 5 -> "CRIMSON"; else -> "JARVIS"
                }
                val accent = when (accentPicker.selectedItemPosition) {
                    1 -> "CYAN"; 2 -> "VIOLET"; 3 -> "GREEN"; else -> "BLUE"
                }
                val planetStyle = when (planetPicker.selectedItemPosition) {
                    1 -> "CYAN"; 2 -> "VIOLET"; 3 -> "EMERALD"; else -> "OCEAN"
                }
                prefs.edit()
                    .putString("orion_interface_mode", interfaceMode)
                    .putInt("orion_greeting_index", greetingPicker.selectedItemPosition)
                    .putString("orion_accent", accent)
                    .putString("orion_planet_style", planetStyle)
                    .putInt("orion_planet_scale_percent", planetScale.progress + 80)
                    .putFloat("orion_planet_scale", (planetScale.progress + 80) / 100f)
                    .putInt("orion_planet_atmosphere_percent", atmosphere.progress + 20)
                    .putFloat("orion_planet_atmosphere", (atmosphere.progress + 20) / 100f)
                    .putInt("orion_halo_percent", glow.progress + 20)
                    .putFloat("orion_halo_intensity", (glow.progress + 20) / 100f)
                    .putInt("orion_orbit_percent", speed.progress + 20)
                    .putFloat("orion_orbit_speed", (speed.progress + 20) / 100f)
                    .putBoolean("orion_constellations_enabled", constellations.isChecked)
                    .apply()
                recreate()
            }
            .setNegativeButton("ANNULER", null)
            .show()
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 0, 20, 0) }
        box.addView(text("FOURNISSEUR DU MOTEUR IA", 11f, cyan, true))
        val provider = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Google Gemini", "API compatible OpenAI"))
            setSelection(if (prefs.getString("ai_provider", "GEMINI") == "OPENAI") 1 else 0)
        }
        box.addView(provider)
        box.addView(text("Gemini utilise directement son API officielle HTTPS. Pour Gemini, le champ adresse n'est pas utilisé. L'API compatible OpenAI conserve son adresse personnalisée.", 10f, Color.LTGRAY))
        val autonomousToggle = CheckBox(this).apply {
            text = "Moteur de secours ORION (sans modèle neuronal)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("orion_autonomous_engine_enabled", true)
        }
        box.addView(autonomousToggle)
        box.addView(text("ORION utilise d'abord le modèle neuronal sélectionné. Si aucun modèle local n'est installé, ce moteur de secours consulte la mémoire et les documents locaux, puis des sources publiques. Les questions personnelles restent sur l'appareil. Il extrait et classe les sources, sans remplacer un modèle génératif.", 10f, Color.LTGRAY))
        val voiceToggle = CheckBox(this).apply {
            text = "Lire les réponses à voix haute"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("voice_read_aloud", true)
        }
        box.addView(voiceToggle)
        val continuousMicToggle = CheckBox(this).apply {
            text = "Garder le microphone actif pendant qu'ORION est ouvert (activation manuelle)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("orion_continuous_mic_enabled", false)
        }
        box.addView(continuousMicToggle)
        box.addView(text("Le micro continu est désactivé par défaut et fonctionne uniquement lorsque l'application est au premier plan. Tu peux dire « stop », « tais-toi » ou « silence » pour interrompre la voix.", 10f, Color.LTGRAY))
        box.addView(Button(this).apply {
            text = "PERSONNALISER LA VOIX D’ORION"
            setOnClickListener { showVoiceSettings() }
        })
        val memoryToggle = CheckBox(this).apply {
            text = "Activer la mémoire personnelle (souvenirs uniquement sur demande explicite)"
            setTextColor(Color.WHITE)
            isChecked = memoryPolicy.isEnabled()
        }
        box.addView(memoryToggle)
        fun field(hintText: String, value: String, secret: Boolean = false): EditText {
            return styleInputField(EditText(this).apply {
                hint = hintText
                setText(value)
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.WHITE)
                if (secret) inputType = 129
                box.addView(this)
            })
        }
        val endpoint = field("Adresse HTTPS API compatible OpenAI",
            prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).orEmpty())
        val model = field("Modèle (Gemini : gemini-3.8-flash)",
            prefs.getString("ai_model", DEFAULT_AI_MODEL).orEmpty())
        val key = field("Clé API du fournisseur sélectionné",
            SecretStore.get(this), true)
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("CONNECTER LE CERVEAU IA")
            .setMessage("Gemini est sélectionné par défaut avec le modèle stable gemini-3.8-flash. La clé est protégée sur cet appareil avec Android Keystore. La disponibilité gratuite dépend des quotas et conditions du compte Google.")
            .setView(box)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                try {
                    SecretStore.put(this, key.text.toString().trim())
                } catch (_: Exception) {
                    Toast.makeText(this, "La clé API n'a pas pu être protégée. La configuration précédente est conservée.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val selectedProvider = if (provider.selectedItemPosition == 0) "GEMINI" else "OPENAI"
                val selectedModel = model.text.toString().trim().ifBlank {
                    if (selectedProvider == "GEMINI") "gemini-3.8-flash" else ""
                }
                prefs.edit()
                    .putString("ai_provider", selectedProvider)
                    .putString("ai_endpoint", endpoint.text.toString().trim())
                    .putString("ai_model", selectedModel)
                    .putString("ai_mode", "ONLINE")
                    .remove("ai_key")
                    .putBoolean("orion_autonomous_engine_enabled", autonomousToggle.isChecked)
                    .putBoolean("voice_read_aloud", voiceToggle.isChecked)
                    .putBoolean("orion_continuous_mic_enabled", continuousMicToggle.isChecked)
                    .apply()
                memoryPolicy.setEnabled(memoryToggle.isChecked)
                setContinuousMicEnabled(continuousMicToggle.isChecked)
                refreshStatus()
                Toast.makeText(this, "Configuration enregistrée. Envoie un message court pour tester la connexion.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("ANNULER", null)
            .show()
    }

    private fun processMemoryCommand(raw: String): String? {
        val normalized = normalizeMemoryCommand(raw)
        val asksPersonalData = normalized.contains("que sais tu de moi") || normalized.contains("qu est ce que tu sais de moi") || normalized in setOf("ma memoire", "mes souvenirs", "qu est ce que tu te rappelles")
        if (asksPersonalData && !isOwnerAuthenticated()) return "Pour protéger tes informations personnelles, ouvre PARAMÈTRES > IDENTITÉ ET PROTECTION et confirme ton identité avec le verrouillage Android."

        val rememberPattern = Regex(
            "^(souviens[- ]toi que|souviens toi que|retiens( bien)? que|mémorise que|memorise que|enregistre( dans ma mémoire)? que|garde en mémoire que|n['’]oublie pas que)\\s*",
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

        if (normalized in setOf("que sais tu de moi", "qu est ce que tu sais de moi", "que sais tu sur moi", "qu est ce que tu sais sur moi")) {
            val profileEntries = userProfile.all()
            val memories = personalMemory.latest(8)
            if (profileEntries.isEmpty() && memories.isEmpty()) {
                return "Je n'ai encore aucune information personnelle enregistrée dans mon profil ni dans ma mémoire locale. Tu peux ajouter volontairement des informations dans PROFIL ou me demander explicitement de retenir un souvenir."
            }
            val profileText = profileEntries.take(12).joinToString("\n") { "• ${it.label} : ${it.value}" }
            val memoryText = memories.joinToString("\n") { "• $it" }
            return buildString {
                append("Voici ce que je connais à partir des données enregistrées localement :")
                if (profileText.isNotBlank()) append("\n\nPROFIL\n").append(profileText)
                if (memoryText.isNotBlank()) append("\n\nSOUVENIRS\n").append(memoryText)
            }
        }

        if (normalized.startsWith("qu est ce que tu sais de ") || normalized.startsWith("que sais tu de ")) {
            val query = raw.replace(
                Regex("(?i)^(qu.?est-ce que tu sais de|que sais-tu de|que sais tu de)\\s*"),
                ""
            ).trim()
            if (query.isBlank()) return "Précise le sujet que tu veux retrouver dans ta mémoire."
            if (!isOwnerAuthenticated()) return "Déverrouille ton profil dans PARAMÈTRES > IDENTITÉ ET PROTECTION avant de consulter tes souvenirs."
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


    private fun showUserProfile() { requireOwnerAuthentication { showUserProfileUnlocked() } }
    private fun showUserProfileUnlocked() {
        val entries = userProfile.all()
        val summary = if (entries.isEmpty()) "Aucune information enregistrée. Ajoute uniquement les informations que tu souhaites partager avec ORION. Elles seront chiffrées localement." else
            entries.joinToString("\n\n") { "${it.category} — ${it.label}\n${it.value}" }
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("PROFIL UTILISATEUR • ${entries.size} information(s)")
            .setMessage(summary)
            .setPositiveButton("AJOUTER") { _, _ -> editUserProfile() }
            .setNeutralButton("SUPPRIMER") { _, _ -> deleteUserProfileEntry() }
            .setNegativeButton("FERMER", null).show()
    }

    private fun isOwnerAuthenticated(): Boolean = System.currentTimeMillis() < ownerAuthenticatedUntil
    private fun requireOwnerAuthentication(action: () -> Unit) {
        if(isOwnerAuthenticated()) { action(); return }
        val kg=getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if(!kg.isDeviceSecure) {
            AlertDialog.Builder(this,R.style.OrionDialogTheme).setTitle("PROTECTION REQUISE")
                .setMessage("Configure d'abord un verrouillage Android (code, schéma ou mot de passe), puis enregistre ton empreinte dans les paramètres du téléphone.")
                .setPositiveButton("PARAMÈTRES") { _,_ -> startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                .setNegativeButton("ANNULER",null).show(); return
        }
        pendingOwnerAction=action
        val authenticators=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val availability=BiometricManager.from(this).canAuthenticate(authenticators)
        if(availability!=BiometricManager.BIOMETRIC_SUCCESS) {
            val intent=kg.createConfirmDeviceCredentialIntent("Vérification du propriétaire","Confirme ton identité pour accéder aux informations personnelles d'ORION.")
            if(intent!=null) { startActivityForResult(intent,REQUEST_OWNER_AUTH); return }
            pendingOwnerAction=null
            Toast.makeText(this,"Aucune empreinte biométrique compatible ni verrouillage utilisable. Configure la sécurité Android.",Toast.LENGTH_LONG).show()
            return
        }
        val promptInfo=BiometricPrompt.PromptInfo.Builder()
            .setTitle("Vérification du propriétaire")
            .setSubtitle("Utilise ton empreinte digitale ou la méthode de déverrouillage Android.")
            .setAllowedAuthenticators(authenticators)
            .build()
        val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                ownerAuthenticatedUntil=System.currentTimeMillis()+300000L
                loadHistory()
                val next=pendingOwnerAction; pendingOwnerAction=null
                next?.invoke()
            }
            override fun onAuthenticationError(errorCode:Int, errString:CharSequence) {
                super.onAuthenticationError(errorCode,errString)
                pendingOwnerAction=null
                Toast.makeText(this@MainActivity,"Authentification non effectuée : $errString",Toast.LENGTH_LONG).show()
            }
            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                Toast.makeText(this@MainActivity,"Empreinte non reconnue. Réessaie ou utilise le code Android.",Toast.LENGTH_SHORT).show()
            }
        })
        prompt.authenticate(promptInfo)
    }
    private fun showIdentitySecurity() {
        requireOwnerAuthentication {
            val photo=java.io.File(filesDir,"orion_owner_portrait.jpg")
            val state=if(photo.exists()) "Portrait de référence enregistré localement." else "Aucun portrait enregistré."
            AlertDialog.Builder(this,R.style.OrionDialogTheme).setTitle("IDENTITÉ ET PROTECTION")
                .setMessage("Accès propriétaire vérifié par le verrouillage Android.\n\n"+state+"\n\nLe portrait est une référence visuelle locale, pas une reconnaissance faciale automatique. La reconnaissance du locuteur exige encore un modèle vocal biométrique dédié.")
                .setPositiveButton("PROFIL PERSONNEL") { _,_ -> showUserProfileUnlocked() }
                .setNeutralButton("ENREGISTRER MON PORTRAIT") { _,_ -> captureOwnerPortrait() }
                .setNegativeButton("FERMER",null).show()
        }
    }
    private fun captureOwnerPortrait() {
        val camera=Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        if(camera.resolveActivity(packageManager)==null) { Toast.makeText(this,"Aucune caméra disponible.",Toast.LENGTH_LONG).show(); return }
        startActivityForResult(camera,REQUEST_OWNER_PORTRAIT)
    }
    private fun saveOwnerPortrait(bitmap: android.graphics.Bitmap) {
        runCatching { openFileOutput("orion_owner_portrait.jpg",Context.MODE_PRIVATE).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,92,it) } }
            .onSuccess { Toast.makeText(this,"Portrait de référence enregistré localement.",Toast.LENGTH_LONG).show(); showIdentitySecurity() }
            .onFailure { Toast.makeText(this,"Enregistrement du portrait impossible.",Toast.LENGTH_LONG).show() }
    }

    private fun editUserProfile() {
        val categories = arrayOf("Identité et présentation", "Préférences", "Connaissances et compétences", "Besoins et objectifs", "Parcours scolaire et professionnel", "Emploi du temps", "Calendrier et événements", "Autres informations")
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val category = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categories) }
        val title = styleInputField(EditText(this).apply { hint = "Intitulé (ex. Langue préférée)" })
        val value = styleInputField(EditText(this).apply { hint = "Information à enregistrer"; minLines = 3; maxLines = 6 })
        box.addView(text("CATÉGORIE", 11f, cyan, true)); box.addView(category); box.addView(title); box.addView(value)
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("PROFIL • AJOUTER UNE INFORMATION").setView(box)
            .setMessage("Enregistrement après validation uniquement. Évite les mots de passe, codes et coordonnées bancaires.")
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val label = title.text.toString().trim(); val content = value.text.toString().trim()
                if (label.isBlank() || content.isBlank()) Toast.makeText(this, "Renseigne un intitulé et une information.", Toast.LENGTH_LONG).show()
                else if (userProfile.save(categories[category.selectedItemPosition], label, content)) {
                    Toast.makeText(this, "Profil enregistré et chiffré sur cet appareil.", Toast.LENGTH_LONG).show(); showUserProfile()
                } else Toast.makeText(this, "Enregistrement impossible. Vérifie le contenu.", Toast.LENGTH_LONG).show()
            }.setNegativeButton("ANNULER", null).show()
    }

    private fun deleteUserProfileEntry() {
        val entries = userProfile.all()
        if (entries.isEmpty()) { Toast.makeText(this, "Le profil est vide.", Toast.LENGTH_SHORT).show(); return }
        val labels = entries.map { "${it.category} — ${it.label}" }.toTypedArray()
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("SUPPRIMER UNE INFORMATION")
            .setItems(labels) { _, index ->
                AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("Confirmer la suppression ?")
                    .setMessage(labels[index]).setNegativeButton("ANNULER", null)
                    .setPositiveButton("SUPPRIMER") { _, _ -> userProfile.delete(entries[index].category, entries[index].label); showUserProfile() }.show()
            }.setNegativeButton("FERMER", null).show()
    }

    private fun showMemory() {
        val entries = personalMemory.latest(30)
        val body = if (entries.isEmpty()) {
            "Aucun souvenir enregistré. La mémoire est désactivée par défaut et n'enregistre que les informations que tu demandes explicitement de retenir."
        } else entries.joinToString("\n\n") { "• $it" }
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("MÉMOIRE PERSONNELLE — ${personalMemory.count()}")
            .setMessage(body)
            .setPositiveButton("FERMER", null)
            .setNeutralButton("TOUT EFFACER") { _, _ ->
                AlertDialog.Builder(this, R.style.OrionDialogTheme)
                    .setTitle("Effacer tous les souvenirs ?")
                    .setMessage("Cette suppression est définitive pour la mémoire personnelle locale. L'historique des conversations n'est pas concerné.")
                    .setNegativeButton("ANNULER", null)
                    .setPositiveButton("EFFACER") { _, _ ->
                        val removed = personalMemory.clearAll()
                        Toast.makeText(this, "$removed souvenir(s) supprimé(s).", Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
            .show()
    }

    private fun refreshStatus() {
        updateNotificationControl()
        val provider = prefs.getString("ai_provider", "GEMINI").orEmpty()
        val configured = (provider.equals("GEMINI", true) ||
            !prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).isNullOrBlank()) &&
            !prefs.getString("ai_model", DEFAULT_AI_MODEL).isNullOrBlank() && SecretStore.get(this).isNotBlank()
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val model = ggufStore.activeFile()
        val nativeReady = OrionNeuralEngine.shared.isAvailable()
        val loaded = model != null && nativeReady && OrionNeuralEngine.shared.isLoaded(model.absolutePath)
        val ready = (localMode && loaded) || (!localMode && configured)
        status.text = when {
            localMode && !nativeReady -> "●  BIBLIOTHÈQUE GGUF INDISPONIBLE"
            localMode && model == null -> "●  MODÈLE GGUF REQUIS"
            localMode && loaded && prefs.getBoolean("orion_local_generation_verified", false) -> "●  MOTEUR GGUF ACTIF — GÉNÉRATION TESTÉE"
            localMode && loaded -> "●  MODÈLE CHARGÉ — TEST DE GÉNÉRATION NON EFFECTUÉ"
            localMode -> "●  MODÈLE GGUF IMPORTÉ — EN ATTENTE DE CHARGEMENT"
            configured -> "●  MOTEUR IA CONFIGURÉ — PRÊT À COMMUNIQUER"
            else -> "●  CŒUR ORION — CONFIGURATION REQUISE"
        }
        status.setTextColor(if (ready) Color.rgb(80, 240, 170) else Color.rgb(255, 195, 90))
        engineStatusView?.text = when {
            localMode && !nativeReady -> "Bibliothèque native GGUF indisponible."
            localMode && model == null -> "Aucun modèle local importé."
            localMode && loaded && prefs.getBoolean("orion_local_generation_verified", false) -> "Modèle local chargé et génération récemment validée : ${model?.name}."
            localMode && loaded -> "Modèle chargé en mémoire : ${model?.name}. La génération n'a pas encore été validée dans cette session."
            localMode -> "Modèle importé, mais pas encore chargé. Vérifie la mémoire disponible."
            !configured -> "Fournisseur, modèle ou clé API à configurer."
            else -> "Fournisseur configuré. Connexion Internet : " + if (isInternetValidated()) "disponible." else "indisponible."
        }
        updateConnectionStatus()
    }

    private fun isAiEngineConfiguredOrLoaded(): Boolean {
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        if (localMode) {
            val model = ggufStore.activeFile() ?: return false
            return OrionNeuralEngine.shared.isAvailable() && OrionNeuralEngine.shared.isLoaded(model.absolutePath)
        }
        val provider = prefs.getString("ai_provider", "GEMINI").orEmpty()
        val endpointReady = provider.equals("GEMINI", true) || !prefs.getString("ai_endpoint", DEFAULT_AI_ENDPOINT).isNullOrBlank()
        return endpointReady && !prefs.getString("ai_model", DEFAULT_AI_MODEL).isNullOrBlank() && SecretStore.get(this).isNotBlank()
    }

    private fun isInternetValidated(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork
        val caps = network?.let { manager.getNetworkCapabilities(it) }
        return caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun recordEngineDiagnostic(stage: String, error: Throwable) {
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val localMode = prefs.getString("ai_mode", "LOCAL") == "LOCAL"
        val modelName = if (localMode) ggufStore.activeFile()?.name ?: "Aucun GGUF actif"
            else prefs.getString("ai_model", DEFAULT_AI_MODEL)
        val providerLine = if (localMode) "Fournisseur API : NON UTILISÉ (mode local)"
            else "Fournisseur API : ${prefs.getString("ai_provider", "GEMINI")}"
        val details = "Date : ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(java.util.Date())}\n" +
            "Étape : $stage\nMode : ${if (localMode) "LOCAL" else "ONLINE"}\n" +
            "$providerLine\nMoteur réellement sélectionné : ${if (localMode) "ORION NEURAL ENGINE → GGUF LOCAL" else "API ${prefs.getString("ai_provider", "GEMINI")}"}\n" +
            "Modèle : $modelName\n" +
            "État moteur : ${OrionNeuralEngine.shared.diagnosticSummary()}\n" +
            "Internet validé : ${isInternetValidated()}\n" +
            "RAM disponible : ${memory.availMem / (1024 * 1024)} Mo / ${memory.totalMem / (1024 * 1024)} Mo\n" +
            "Seuil mémoire basse : ${memory.threshold / (1024 * 1024)} Mo ; lowMemory=${memory.lowMemory}\n" +
            "PSS processus ORION : ${android.os.Debug.getPss()} Ko\n" +
            "Diagnostic inférence : ${OrionNeuralEngine.shared.diagnosticSummary()}\n\n" +
            error.stackTraceToString().take(9000)
        prefs.edit().putString("orion_last_engine_diagnostic", details).apply()
    }

    private fun showEngineDiagnostic() {
        val stored = prefs.getString("orion_last_engine_diagnostic", null)
        val mode = prefs.getString("ai_mode", "LOCAL")
        val network = if (isInternetValidated()) "Internet validé" else "Internet non validé"
        val configured = isAiEngineConfiguredOrLoaded()
        val localMode = mode == "LOCAL"
        val currentModel = if (localMode) ggufStore.activeFile()?.name ?: "Aucun GGUF actif"
            else prefs.getString("ai_model", DEFAULT_AI_MODEL)
        val provider = if (localMode) "API : non utilisée" else "Fournisseur API : ${prefs.getString("ai_provider", "GEMINI")}"
        val current = "ÉTAT ACTUEL\nMoteur : ${if (configured) "configuration présente / modèle chargé" else "non prêt ou non chargé"}\nMode : $mode\nRéseau : $network\n$provider\nModèle : $currentModel\nMoteur local : ${OrionNeuralEngine.shared.diagnosticSummary()}\n\n"
        val report = current + (stored ?: "Aucun échec de chargement ou de requête enregistré.")
        val reportView = text(report.take(12000), 11f, Color.WHITE).apply { setTextIsSelectable(true); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val reportScroll = ScrollView(this).apply { addView(reportView) }
        AlertDialog.Builder(this, R.style.OrionDialogTheme).setTitle("DIAGNOSTIC DU MOTEUR IA")
            .setView(reportScroll)
            .setPositiveButton("COPIER") { _, _ -> copyTextToClipboard("Diagnostic ORION", report) }
            .setNegativeButton("FERMER", null).show()
    }
    private fun loadHistory() {
        synchronized(historyLock) {
            history.clear()
            if (!isOwnerAuthenticated()) return
            history.addAll(ConversationStore.load(this))
        }
    }

    private fun saveHistory() {
        // Une session non authentifiée reste générique et ne peut ni lire ni écraser l'historique privé.
        if (!isOwnerAuthenticated()) return
        if (!ConversationStore.save(this, historySnapshot())) {
            dispatchUi {
                Toast.makeText(this, "Impossible de sécuriser l'historique sur cet appareil.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(android.Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO_PERMISSION
            )
            return
        }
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

    private fun applyVoicePreferences() {
        val engine = speech ?: return
        engine.setPitch(prefs.getFloat("orion_voice_pitch", 1.0f).coerceIn(0.5f, 1.5f))
        engine.setSpeechRate(prefs.getFloat("orion_voice_rate", 1.0f).coerceIn(0.5f, 1.5f))
        val wanted = prefs.getString("orion_voice_name", null)
        if (!wanted.isNullOrBlank()) {
            engine.voices?.firstOrNull { it.name == wanted }?.let { engine.voice = it }
        }
    }

    /**
     * Découpe une réponse longue en segments complets compatibles avec les moteurs TTS Android.
     * Privilégie les fins de phrase et les espaces afin de ne pas couper les mots.
     */
    private fun splitForSpeech(message: String, maxLength: Int = 3000): List<String> {
        val remaining = message.trim()
        if (remaining.isEmpty()) return emptyList()
        val parts = mutableListOf<String>()
        var rest = remaining
        while (rest.length > maxLength) {
            val limit = maxLength.coerceAtMost(rest.length)
            val sentenceBoundary = listOf('.', '!', '?', ';', ':', '\n')
                .map { rest.lastIndexOf(it, limit - 1) }
                .filter { it >= maxLength / 2 }
                .maxOrNull()
            val boundary = sentenceBoundary?.plus(1)
                ?: rest.lastIndexOf(' ', limit - 1).takeIf { it >= maxLength / 2 }
                ?: limit
            val part = rest.substring(0, boundary).trim()
            if (part.isNotEmpty()) parts += part
            rest = rest.substring(boundary).trimStart()
        }
        if (rest.isNotEmpty()) parts += rest
        return parts
    }

    private fun speakOrion(message: String) {
        lastSpeechText = message
        speechPausedByUser = false
        speechPlaybackActive = true
        updateSpeechPlaybackButton()
        val segments = splitForSpeech(message)
        if (segments.isEmpty()) return
        val engine = speech
        if (!speechReady || engine == null) {
            // L'initialisation peut prendre du temps : conserver toute la réponse, pas seulement le début.
            pendingSpeechQueue.clear()
            segments.forEach { pendingSpeechQueue.addLast(it) }
            return
        }
        applyVoicePreferences()
        var first = true
        for (segment in segments) {
            val result = engine.speak(
                segment,
                if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                "orion-answer-${++speechUtteranceSequence}"
            )
            if (result == TextToSpeech.ERROR) {
                Toast.makeText(this, "La lecture vocale a rencontré une erreur. Vérifie le moteur vocal installé dans Android.", Toast.LENGTH_LONG).show()
                break
            }
            first = false
        }
    }

    private fun speakIfEnabled(message: String) {
        if (!prefs.getBoolean("voice_read_aloud", true)) return
        speakOrion(message)
    }

    /** Arrête la voix sans perdre le dernier texte : le même bouton peut relancer sa lecture. */
    private fun stopOrionSpeech() {
        pendingSpeechQueue.clear()
        runCatching { speech?.stop() }
        speechPlaybackActive = false
        speechPausedByUser = true
        speechManualReplay = false
        updateSpeechPlaybackButton()
    }

    private fun toggleSpeechPlayback() {
        if (speechPlaybackActive || speech?.isSpeaking == true) {
            stopOrionSpeech()
            Toast.makeText(this, "Lecture arrêtée. Appuie sur ▶ LIRE pour la relancer.", Toast.LENGTH_SHORT).show()
        } else if (lastSpeechText.isNotBlank()) {
            speechManualReplay = true
            speakOrion(lastSpeechText)
        } else {
            Toast.makeText(this, "Aucun message ORION à lire pour le moment.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateSpeechPlaybackButton() {
        val active = speechPlaybackActive || speech?.isSpeaking == true ||
            (isWritingResponse && prefs.getBoolean("voice_read_aloud", true) && !speechPausedByUser && !speechManualReplay)
        stopSpeechButton?.apply {
            text = if (active) "■ STOP" else "▶ LIRE"
            background = if (active)
                panel(Color.rgb(115, 35, 45), Color.rgb(255, 115, 125))
            else panel(Color.rgb(8, 72, 93), cyan)
            contentDescription = if (active)
                "Arrêter la lecture vocale" else "Relancer la lecture du dernier message ORION"
        }
    }

    private fun setContinuousMicEnabled(enabled: Boolean) {
        continuousMicEnabled = enabled
        if (!enabled) {
            continuousMicHandler.removeCallbacksAndMessages(null)
            continuousListeningActive = false
            runCatching { continuousSpeechRecognizer?.cancel() }
            runCatching { continuousSpeechRecognizer?.destroy() }
            continuousSpeechRecognizer = null
            continuousStopCommandHandled = false
            Toast.makeText(this, "Micro continu désactivé.", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO_PERMISSION)
            return
        }
        if (activityResumed) startContinuousMicListening()
        Toast.makeText(this, "Micro continu activé tant qu'ORION reste au premier plan.", Toast.LENGTH_LONG).show()
    }

    private fun startContinuousMicListening() {
        if (!continuousMicEnabled || !activityResumed || isFinishing || isDestroyed || continuousListeningActive) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO_PERMISSION)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            continuousMicEnabled = false
            prefs.edit().putBoolean("orion_continuous_mic_enabled", false).apply()
            Toast.makeText(this, "Aucun service de reconnaissance vocale n'est disponible.", Toast.LENGTH_LONG).show()
            return
        }
        val recognizer = continuousSpeechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            continuousSpeechRecognizer = it
            it.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { }
                override fun onBeginningOfSpeech() { }
                override fun onRmsChanged(rmsdB: Float) { }
                override fun onBufferReceived(buffer: ByteArray?) { }
                override fun onEndOfSpeech() { }
                override fun onError(error: Int) {
                    continuousListeningActive = false
                    scheduleContinuousMicRestart()
                }
                override fun onResults(results: Bundle?) {
                    continuousListeningActive = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank() && !continuousStopCommandHandled) handleContinuousVoiceCommand(spoken)
                    continuousStopCommandHandled = false
                    scheduleContinuousMicRestart()
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank() && isVoiceStopCommand(partial)) {
                        continuousStopCommandHandled = true
                        stopOrionSpeech()
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) { }
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            continuousListeningActive = true
            recognizer.startListening(intent)
        } catch (_: Exception) {
            continuousListeningActive = false
            scheduleContinuousMicRestart()
        }
    }

    private fun scheduleContinuousMicRestart() {
        continuousMicHandler.removeCallbacksAndMessages(null)
        if (!continuousMicEnabled) return
        continuousMicHandler.postDelayed({
            if (continuousMicEnabled && activityResumed) startContinuousMicListening()
        }, 650L)
    }

    private fun isVoiceStopCommand(value: String): Boolean {
        val normalized = normalizeMemoryCommand(value)
        return normalized in setOf("stop", "arrete", "tais toi", "silence", "interromps", "coupe la voix", "arrete de parler") ||
            normalized.startsWith("orion stop") || normalized.startsWith("orion tais toi")
    }

    private fun handleContinuousVoiceCommand(value: String) {
        if (isVoiceStopCommand(value)) {
            stopOrionSpeech()
            return
        }
        val wakeEnabled = prefs.getBoolean("orion_wake_phrase_enabled", true)
        val decision = wakePhraseGate.evaluate(value, wakeEnabled, android.os.SystemClock.elapsedRealtime())
        if (decision.suspended) {
            dispatchUi { Toast.makeText(this, "ORION est en veille. Dis une phrase d’activation pour reprendre.", Toast.LENGTH_LONG).show() }
            return
        }
        if (!decision.accepted) {
            if (decision.activated) {
                dispatchUi { Toast.makeText(this, "ORION réveillé. Donne ta commande dans les 12 secondes.", Toast.LENGTH_LONG).show() }
            }
            return
        }
        val command = decision.command.trim()
        if (command.isBlank()) return
        dispatchUi {
            if (conversationDialog == null) showConversationDialog(false)
            if (::input.isInitialized) {
                input.setText(command)
                input.setSelection(input.text.length)
                sendMessage()
            }
        }
    }

    private fun showVoiceSettings() {
        val engine = speech
        if (!speechReady || engine == null) {
            Toast.makeText(this, "Le moteur vocal Android est encore en cours d’initialisation.", Toast.LENGTH_LONG).show()
            return
        }
        val frenchVoices = engine.voices
            ?.filter { it.locale.language == "fr" }
            ?.sortedBy { it.name }
            .orEmpty()
        val voiceLabels = listOf("Voix française par défaut") + frenchVoices.map {
            "${it.name} — ${it.locale.displayName}"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(4))
        }
        val wakePhraseToggle = CheckBox(this).apply {
            text = "Exiger « ORION, réveille-toi » avant chaque commande vocale"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("orion_wake_phrase_enabled", true)
        }
        box.addView(wakePhraseToggle)
        box.addView(text("CHOISIR UNE VOIX FRANÇAISE", 13f, Color.WHITE, true))
        val voicePicker = Spinner(this)
        voicePicker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, voiceLabels)
        val currentName = prefs.getString("orion_voice_name", null)
        voicePicker.setSelection((frenchVoices.indexOfFirst { it.name == currentName } + 1).coerceAtLeast(0))
        box.addView(voicePicker)
        fun addTuning(label: String, key: String): SeekBar {
            box.addView(text(label, 12f, Color.WHITE, true))
            val bar = SeekBar(this).apply {
                max = 100
                progress = (((prefs.getFloat(key, 1.0f).coerceIn(0.5f, 1.5f) - 0.5f) * 100f).toInt()).coerceIn(0, 100)
            }
            box.addView(bar)
            return bar
        }
        val pitchBar = addTuning("HAUTEUR DE VOIX", "orion_voice_pitch")
        val rateBar = addTuning("VITESSE DE PAROLE", "orion_voice_rate")
        val preview = Button(this).apply {
            text = "ÉCOUTER UN ESSAI"
            setOnClickListener {
                val index = voicePicker.selectedItemPosition - 1
                val selected = frenchVoices.getOrNull(index)
                if (selected != null) engine.voice = selected
                engine.setPitch(0.5f + pitchBar.progress / 100f)
                engine.setSpeechRate(0.5f + rateBar.progress / 100f)
                engine.speak("Bonjour Emmanuel. Je suis ORION, ton assistant. Ma voix est prête.", TextToSpeech.QUEUE_FLUSH, null, "orion-voice-preview")
            }
        }
        box.addView(preview)
        AlertDialog.Builder(this, R.style.OrionDialogTheme)
            .setTitle("PERSONNALISER LA VOIX ORION")
            .setMessage("Les voix proposées dépendent des voix installées dans Android. Tu peux changer la voix, sa hauteur et sa vitesse, puis écouter un aperçu.")
            .setView(box)
            .setPositiveButton("ENREGISTRER") { _, _ ->
                val index = voicePicker.selectedItemPosition - 1
                val selected = frenchVoices.getOrNull(index)
                val editor = prefs.edit()
                    .putBoolean("orion_wake_phrase_enabled", wakePhraseToggle.isChecked)
                    .putFloat("orion_voice_pitch", 0.5f + pitchBar.progress / 100f)
                    .putFloat("orion_voice_rate", 0.5f + rateBar.progress / 100f)
                if (selected == null) editor.remove("orion_voice_name") else editor.putString("orion_voice_name", selected.name)
                editor.apply()
                applyVoicePreferences()
                speakOrion("Paramètres de ma voix enregistrés. Je suis prêt.")
            }
            .setNegativeButton("FERMER", null)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_RECORD_AUDIO_PERMISSION -> {
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                    if (continuousMicEnabled) startContinuousMicListening() else startVoiceInput()
                } else {
                    continuousMicEnabled = false
                    prefs.edit().putBoolean("orion_continuous_mic_enabled", false).apply()
                    Toast.makeText(this, "Autorisation du microphone refusée. Le mode micro continu reste désactivé.", Toast.LENGTH_LONG).show()
                }
            }
            OrionAgendaTasks.REQUEST_CALENDAR -> {
                OrionAgendaTasks.onPermissionResult(this, grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            }
            REQUEST_POST_NOTIFICATIONS -> {
                val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
                prefs.edit().putBoolean("orion_notifications_enabled", granted).apply()
                updateNotificationControl()
                if (granted) {
                    postOrionNotification("Notifications ORION activées", "Les alertes locales sont maintenant autorisées.")
                } else {
                    Toast.makeText(this, "Autorisation de notification refusée par Android.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the minimum SDK")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_GGUF_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importGguf(it) }
            return
        }
        if (requestCode == REQUEST_KNOWLEDGE_IMPORT && resultCode == RESULT_OK) {
            data?.data?.let { importKnowledge(it) }
            return
        }
        if(requestCode==REQUEST_OWNER_AUTH) { if(resultCode==RESULT_OK) { ownerAuthenticatedUntil=System.currentTimeMillis()+300000L; loadHistory(); val action=pendingOwnerAction; pendingOwnerAction=null; action?.invoke() } else { pendingOwnerAction=null; Toast.makeText(this,"Accès propriétaire refusé. Informations verrouillées.",Toast.LENGTH_LONG).show() }; return }
        if(requestCode==REQUEST_OWNER_PORTRAIT) { if(resultCode==RESULT_OK) { val bitmap=data?.extras?.get("data") as? android.graphics.Bitmap; if(bitmap!=null) saveOwnerPortrait(bitmap) else Toast.makeText(this,"Aucun portrait exploitable reçu.",Toast.LENGTH_LONG).show() }; return }
        if (requestCode == REQUEST_VOICE_INPUT && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                input.setText(spoken)
                input.setSelection(input.text.length)
                sendMessage()
            } else {
                Toast.makeText(this, "Aucune phrase reconnue. Tu peux réessayer.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        if (continuousMicEnabled) startContinuousMicListening()
    }

    override fun onPause() {
        activityResumed = false
        continuousMicHandler.removeCallbacksAndMessages(null)
        continuousListeningActive = false
        runCatching { continuousSpeechRecognizer?.cancel() }
        super.onPause()
    }

    override fun onDestroy() {
        hudHandler.removeCallbacks(hudClockTick)
        continuousMicEnabled = false
        continuousMicHandler.removeCallbacksAndMessages(null)
        runCatching { continuousSpeechRecognizer?.destroy() }
        continuousSpeechRecognizer = null
        worker.shutdownNow()
        speechReady = false
        pendingSpeechQueue.clear()
        speech?.stop()
        speech?.shutdown()
        // Ne jamais attendre le verrou JNI sur le thread UI pendant onDestroy :
        // une génération native peut encore tourner jusqu'à son délai maximal.
        // Le runtime partagé reste chargé pour la prochaine Activity ; Android
        // récupérera ses ressources lorsque le processus sera réellement arrêté.
        speech = null
        super.onDestroy()
    }

    companion object {
        private const val MAX_VISIBLE_MESSAGES = 36
        private const val DEFAULT_AI_ENDPOINT = "https://api.openai.com/v1/chat/completions"
        private const val DEFAULT_AI_MODEL = "gemini-3.8-flash"
        private const val REQUEST_VOICE_INPUT = 4107
        private const val REQUEST_GGUF_IMPORT = 4108
        private const val REQUEST_KNOWLEDGE_IMPORT = 4109
        private const val REQUEST_RECORD_AUDIO_PERMISSION = 4110
        private const val REQUEST_POST_NOTIFICATIONS = 4111
        private const val REQUEST_OWNER_AUTH = 4112
        private const val REQUEST_OWNER_PORTRAIT = 4113
        private const val ORION_NOTIFICATION_CHANNEL = "orion_alerts"
        private const val ORION_NOTIFICATION_ID = 8101
    }
}