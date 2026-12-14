package com.orion.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import android.graphics.drawable.GradientDrawable
import java.util.Locale
import org.json.JSONArray
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.OrionMissionState
import com.orion.assistant.core.OrionMissionTaskState
import com.orion.assistant.core.OrionAgentPersonaCatalog
import com.orion.assistant.core.OrionActionConfirmationAuthority
import com.orion.assistant.core.OrionAutomationEngine
import com.orion.assistant.core.OrionAutomationExecutor
import com.orion.assistant.core.OrionAutomationAction
import com.orion.assistant.core.OrionCapabilityRequest
import com.orion.assistant.core.OrionCapabilityStatus
import com.orion.assistant.core.OrionSkillFactoryCapabilities
import com.orion.assistant.core.OrionFileDataStore
import com.orion.assistant.core.OrionDataBackupManager
import com.orion.assistant.core.OrionUnifiedSearchEngine
import com.orion.assistant.core.OrionConversationTurn
import com.orion.assistant.core.OrionKnowledgeItem
import com.orion.assistant.core.OrionTurnRole
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionCapabilityRegistry
import com.orion.assistant.core.OrionCapabilityPermission
import com.orion.assistant.core.OrionRuntimeProfileCapability
import com.orion.assistant.core.OrionModelRouterDiagnosticsCapability
import com.orion.assistant.core.OrionKnowledgeCapabilities
import com.orion.assistant.core.OrionMemoryCapabilities
import com.orion.assistant.core.UniversalMemoryCoordinator
import com.orion.assistant.core.OrionOfficeDocumentParser
import com.orion.assistant.core.OrionMasterAgent
import com.orion.assistant.core.OrionBuiltInSpecialists
import com.orion.assistant.core.OrionModelGatewayReviewCycleFactory
import com.orion.assistant.core.OrionWatchtowerEngine
import com.orion.assistant.core.OrionSkillFactory
import com.orion.assistant.core.OrionManagedSkillDefinition
import com.orion.assistant.core.OrionSkillStep
import com.orion.assistant.core.OrionPedagogyEngine
import com.orion.assistant.core.OrionFlashcard
import com.orion.assistant.core.OrionRepositoryKnowledgeInbox
import com.orion.assistant.core.OrionSeshatKnowledgeService
import com.orion.assistant.core.OrionUrgentKnowledgeRequestRouter
import com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var securePrefs: AndroidEncryptedOrionPreferences
    private lateinit var missionJournal: AndroidEncryptedOrionMissionJournal
    private lateinit var watchStore: AndroidEncryptedOrionWatchStore
    private lateinit var watchtowerEngine: OrionWatchtowerEngine
    private lateinit var skillFactory: OrionSkillFactory
    private lateinit var pedagogyEngine: OrionPedagogyEngine
    private lateinit var learningStore: AndroidEncryptedOrionLearningStore
    private lateinit var knowledgeGapStore: AndroidEncryptedOrionKnowledgeGapStore
    private lateinit var capabilityRegistryForSkills: OrionCapabilityRegistry
    private lateinit var actionConfirmationAuthority: OrionActionConfirmationAuthority

    private var theme = "JARVIS"
    private var page = "ACCUEIL"

    private var accent = Color.rgb(0, 190, 255)
    private var background = Color.rgb(5, 12, 25)
    private var panel = Color.rgb(12, 27, 48)

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var voicePersonaRouter: OrionAndroidVoicePersonaRouter? = null

    private lateinit var conversation: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var voiceStatus: TextView

    private val history = mutableListOf<String>()
    private var activeConversationId: String = AndroidEncryptedOrionDataRepository.DEFAULT_CONVERSATION_ID
    private lateinit var orionCore: OrionCore
    private lateinit var orionDataStore: OrionFileDataStore
    private lateinit var structuredMemoryRepository: AndroidEncryptedOrionMemoryRepository
    private lateinit var universalMemoryCoordinator: UniversalMemoryCoordinator
    private lateinit var encryptedDataRepository: AndroidEncryptedOrionDataRepository
    private lateinit var orionSearchEngine: OrionUnifiedSearchEngine
    private lateinit var runtimeProbe: AndroidOrionRuntimeProbe
    private lateinit var termuxRuntimeCoordinator: TermuxRuntimeCoordinator
    private lateinit var nativeGgufModelGateway: NativeGgufModelGateway
    private lateinit var authorityManifestAnchor: AndroidKeystoreAuthorityManifestAnchor
    private lateinit var documentOcr: AndroidDocumentOcr
    private val responseExecutor = Executors.newSingleThreadExecutor()
    private val runtimeExecutor = Executors.newSingleThreadExecutor()
    private var termuxRuntimeStatus = "Vérification en cours…"
    private var runtimeStartAttemptedThisSession = false
    // Voice recognition can only be initiated by tapping the home-screen nucleus.
    private var voiceActivationRequestedFromNucleus = false

    private val documentImportRequestCode = 202
    private val dataBackupExportRequestCode = 203
    private val dataBackupImportRequestCode = 204
    private val watchtowerNotificationRequestCode = 205
    private val maxDocumentImportBytes = OrionOfficeDocumentParser.MAX_COMPRESSED_BYTES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep Android status/navigation bars available for system indicators.
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(true)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)
        securePrefs = AndroidEncryptedOrionPreferences(java.io.File(filesDir, "data/preferences/settings.enc"))
        watchStore = AndroidEncryptedOrionWatchStore(securePrefs)
        watchtowerEngine = OrionWatchtowerEngine(watchStore)
        skillFactory = OrionSkillFactory(AndroidEncryptedOrionSkillStore(securePrefs))
        pedagogyEngine = OrionPedagogyEngine()
        learningStore = AndroidEncryptedOrionLearningStore(securePrefs)
        knowledgeGapStore = AndroidEncryptedOrionKnowledgeGapStore(securePrefs)
        // One-time migration of the appearance setting. Keep the legacy value
        // until the encrypted write can be read back successfully.
        if (securePrefs.getString("interface") == null && prefs.contains("interface")) {
            val legacyTheme = prefs.getString("interface", "JARVIS") ?: "JARVIS"
            securePrefs.putString("interface", legacyTheme)
            check(securePrefs.getString("interface") == legacyTheme) {
                "Encrypted preferences migration verification failed."
            }
            prefs.edit().remove("interface").apply()
        }
        // Migrate the legacy Termux startup flag only after encrypted read-back.
        if (prefs.contains("termux_auto_start")) {
            val legacyAutoStart = prefs.getBoolean("termux_auto_start", false)
            securePrefs.putBoolean("termux_auto_start", legacyAutoStart)
            check(securePrefs.getBoolean("termux_auto_start") == legacyAutoStart) {
                "Encrypted Termux preference migration verification failed."
            }
            prefs.edit().remove("termux_auto_start").apply()
        }
        orionDataStore = OrionFileDataStore(filesDir)
        missionJournal = AndroidEncryptedOrionMissionJournal(
            java.io.File(orionDataStore.dataDirectory, "missions")
        )
        encryptedDataRepository = AndroidEncryptedOrionDataRepository(
            knowledgeJournal = java.io.File(orionDataStore.dataDirectory, "knowledge/knowledge.enc"),
            historyJournal = java.io.File(orionDataStore.dataDirectory, "conversations/history.enc"),
            legacyKnowledgeJournal = java.io.File(orionDataStore.dataDirectory, "knowledge/knowledge.tsv"),
            legacyHistoryJournal = java.io.File(orionDataStore.dataDirectory, "conversations/history.tsv")
        )
        structuredMemoryRepository = AndroidEncryptedOrionMemoryRepository(
            encryptedJournal = java.io.File(orionDataStore.dataDirectory, "memory/facts.enc"),
            legacyPlainJournal = java.io.File(orionDataStore.dataDirectory, "memory/facts.tsv"),
            legacySimpleMemoryJournal = java.io.File(orionDataStore.dataDirectory, "memory/memory.tsv")
        )
        // Universal CORE memory uses the same Keystore-encrypted journal; no
        // second durable store is created. Personal writes stay opt-in by default.
        universalMemoryCoordinator = UniversalMemoryCoordinator(
            repository = structuredMemoryRepository,
            personalMemoryEnabled = { securePrefs.getBoolean("personal_memory_enabled", false) }
        )
        runtimeProbe = AndroidOrionRuntimeProbe(applicationContext)
        termuxRuntimeCoordinator = TermuxRuntimeCoordinator(
            applicationContext,
            bridgeTokenProvider = { securePrefs.getString("termux_bridge_token", null) },
            pinnedRuntimeIdProvider = { securePrefs.getString("termux_runtime_id", null) },
            pinRuntimeId = { runtimeId ->
                securePrefs.putString("termux_runtime_id", runtimeId)
            }
        )
        authorityManifestAnchor = AndroidKeystoreAuthorityManifestAnchor(applicationContext)
        documentOcr = AndroidDocumentOcr(applicationContext)
        orionSearchEngine = OrionUnifiedSearchEngine(
            listOf(WikipediaSearchProvider(), DuckDuckGoInstantAnswerProvider(), BingRssSearchProvider())
        )
        val capabilityPermissionChecker = AndroidOrionCapabilityPermissionChecker(applicationContext)
        val seshatKnowledgeInbox = OrionRepositoryKnowledgeInbox(encryptedDataRepository)
        val seshatKnowledgeService = OrionSeshatKnowledgeService(
            repository = encryptedDataRepository,
            searchProvider = orionSearchEngine,
            deliveryPort = seshatKnowledgeInbox,
            onlineSearchAllowed = {
                capabilityPermissionChecker.isGranted(OrionCapabilityPermission.NETWORK)
            }
        )
        val urgentKnowledgeRequestRouter = OrionUrgentKnowledgeRequestRouter(
            service = seshatKnowledgeService,
            evidenceRecorder = knowledgeGapStore
        )
        val localModelGateway = TermuxQwenModelGateway(
            bridgeTokenProvider = { securePrefs.getString("termux_bridge_token", null) }
        )
        nativeGgufModelGateway = NativeGgufModelGateway(applicationContext)
        val modelRouter = OrionModelGatewayRouter(
            candidates = listOf(
                OrionModelCandidate(
                    id = "android-native-gguf",
                    gateway = nativeGgufModelGateway,
                    requirements = OrionModelRequirements(
                        minimumAvailableRamBytes = NativeGgufModelGateway.MIN_AVAILABLE_RAM_BYTES,
                        minimumCpuCores = 4,
                        requiredAbi = "arm64-v8a",
                        localOnly = true,
                        preferred = true
                    )
                ),
                OrionModelCandidate(
                    id = "termux-qwen-local",
                    gateway = localModelGateway,
                    requirements = OrionModelRequirements(
                        minimumAvailableRamBytes = 768L * 1024L * 1024L,
                        minimumCpuCores = 4,
                        requiredAbi = "arm64-v8a",
                        localOnly = true,
                        preferred = false
                    )
                )
            ),
            runtimeProfileProvider = { runtimeProbe.snapshot() }
        )
        actionConfirmationAuthority = OrionActionConfirmationAuthority()
        val capabilityRegistry = OrionCapabilityRegistry(
            permissionChecker = capabilityPermissionChecker,
            confirmationVerifier = actionConfirmationAuthority
        )
        capabilityRegistryForSkills = capabilityRegistry
        // Expose measured Android resources through the CORE permission/capability gate.
        OrionRuntimeProfileCapability.register(capabilityRegistry) { runtimeProbe.snapshot() }
        OrionModelRouterDiagnosticsCapability.register(capabilityRegistry) { modelRouter.healthSnapshot() }
        OrionKnowledgeCapabilities.register(capabilityRegistry, encryptedDataRepository)
        OrionMemoryCapabilities.register(
            capabilityRegistry, structuredMemoryRepository, structuredMemoryRepository,
            universalCoordinator = universalMemoryCoordinator,
            personalMemoryEnabled = { securePrefs.getBoolean("personal_memory_enabled", false) }
        )
        val automationEngine = OrionAutomationEngine()
        val automationExecutor = OrionAutomationExecutor { plan ->
            when (plan.action) {
                OrionAutomationAction.OPEN_ORION_SECTION -> {
                    runOnUiThread {
                        when (plan.target) {
                            "home" -> showHome()
                            "memory" -> showMemory()
                            "learning" -> showLearning()
                            "watchtower" -> showWatchtower()
                            "settings" -> showSettings()
                        }
                    }
                    com.orion.assistant.core.OrionAutomationResult(
                        true, "Section ORION ouverte.", mapOf("section" to plan.target)
                    )
                }
                OrionAutomationAction.CREATE_LOCAL_NOTE -> {
                    val saved = encryptedDataRepository.save(
                        OrionKnowledgeItem(
                            title = plan.title,
                            content = plan.content,
                            source = "orion://notes/${java.util.UUID.randomUUID()}"
                        )
                    )
                    if (!saved) throw IllegalStateException("La note n'a pas pu être enregistrée.")
                    com.orion.assistant.core.OrionAutomationResult(
                        true, "Note enregistrée dans DATA chiffré.", mapOf("title" to plan.title)
                    )
                }
                OrionAutomationAction.REFRESH_WATCHLIST -> {
                    val count = watchtowerEngine.listWatches().size
                    if (count == 0) throw IllegalStateException("Aucune source n'est enregistrée.")
                    OrionWatchtowerWorkScheduler.enqueueImmediate(this)
                    com.orion.assistant.core.OrionAutomationResult(
                        true, "Vérification ponctuelle demandée.", mapOf("sources" to count.toString())
                    )
                }
                OrionAutomationAction.RUN_DIAGNOSTICS -> {
                    val profile = runtimeProbe.snapshot()
                        ?: throw IllegalStateException("Le profil matériel n'est pas disponible.")
                    com.orion.assistant.core.OrionAutomationResult(
                        true,
                        "Diagnostic local terminé.",
                        mapOf(
                            "ram_available_bytes" to profile.availableRamBytes.toString(),
                            "storage_available_bytes" to profile.availableStorageBytes.toString(),
                            "cpu_cores" to profile.cpuCores.toString(),
                            "network_available" to profile.networkAvailable.toString(),
                            "battery_percent" to (profile.batteryPercent?.toString() ?: "unknown")
                        )
                    )
                }
            }
        }

        val builtInSpecialists = OrionBuiltInSpecialists.create(
            modelGateway = modelRouter,
            memoryRepository = structuredMemoryRepository,
            searchProvider = orionSearchEngine,
            capabilityRegistry = capabilityRegistry,
            knowledgeRepository = encryptedDataRepository,
            knowledgeDeliveryPort = seshatKnowledgeInbox,
            knowledgeAcquisitionService = seshatKnowledgeService,
            urgentKnowledgeRequestRouter = urgentKnowledgeRequestRouter,
            skillFactory = skillFactory,
            onlineSearchAllowed = {
                capabilityPermissionChecker.isGranted(OrionCapabilityPermission.NETWORK)
            },
            reviewCycleFactory = { knowledge ->
                OrionModelGatewayReviewCycleFactory.create(
                    modelGateway = modelRouter,
                    knowledge = knowledge,
                    maxAttempts = 2
                )
            }
        )
        val masterAgent = OrionMasterAgent(
            specialists = builtInSpecialists,
            urgentKnowledgeRequestRouter = urgentKnowledgeRequestRouter,
            knowledgeInboxReader = seshatKnowledgeInbox,
            learningProgressRepository = learningStore
        )
        orionCore = OrionCore(
            modelGateway = modelRouter,
            capabilityRegistry = capabilityRegistry,
            memoryRepository = structuredMemoryRepository,
            knowledgeRepository = encryptedDataRepository,
            searchProvider = orionSearchEngine,
            masterAgent = masterAgent,
            skillFactory = skillFactory,
            watchtowerEngine = watchtowerEngine,
            automationEngine = automationEngine,
            automationExecutor = automationExecutor,
            knowledgeGapRecorder = knowledgeGapStore,
            learningProgressRepository = learningStore,
            missionJournal = missionJournal,
            onlineSearchAllowed = {
                capabilityPermissionChecker.isGranted(OrionCapabilityPermission.NETWORK)
            }
        )

        theme = securePrefs.getString("interface", "JARVIS") ?: "JARVIS"

        // Chaque session Android restaure son propre historique chiffré.
        activeConversationId = prefs.getString("active_conversation_id", AndroidEncryptedOrionDataRepository.DEFAULT_CONVERSATION_ID)
            ?.takeIf { Regex("[A-Za-z0-9_-]{1,64}").matches(it) }
            ?: AndroidEncryptedOrionDataRepository.DEFAULT_CONVERSATION_ID
        history.addAll(encryptedDataRepository.loadConversationHistory(activeConversationId, 200))
        if (history.isEmpty()) {
            // Migration unique des anciennes préférences vers le DATA durable.
            val orderedHistory = prefs.getString("history_ordered", null)
            if (!orderedHistory.isNullOrBlank()) {
                runCatching {
                    val saved = JSONArray(orderedHistory)
                    for (index in 0 until saved.length()) {
                        history.add(saved.getString(index))
                    }
                }.onFailure {
                    history.clear()
                }
            } else {
                // Migration de l'ancien StringSet : son ordre historique n'était pas garanti.
                history.addAll(prefs.getStringSet("history", emptySet())?.toList() ?: emptyList())
            }
            while (history.size > 200) history.removeAt(0)
        }

        // Ne supprimer les anciennes préférences qu'après une migration durable.
        // En cas d'échec d'écriture du DATA, elles restent disponibles pour réessayer.
        val hasLegacyHistory = prefs.contains("history") || prefs.contains("history_ordered")
        val migrationPersisted = when {
            history.isNotEmpty() -> encryptedDataRepository.saveConversationHistory(activeConversationId, history, 200)
            hasLegacyHistory -> false
            else -> true
        }
        if (migrationPersisted) {
            prefs.edit().remove("history").remove("history_ordered").apply()
        }

        applyTheme()

        tts = TextToSpeech(this, this)

        if (intent.getStringExtra("orion_open_section") == "watchtower") {
            showWatchtower()
        } else {
            showHome()
        }
        if (
            securePrefs.getBoolean("watchtower_auto_enabled", false) &&
            watchtowerEngine.listWatches().isNotEmpty()
        ) {
            OrionWatchtowerWorkScheduler.ensureScheduled(this)
        }
        OrionKnowledgeAuditScheduler.ensureScheduled(this)
        refreshTermuxRuntime()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra("orion_open_section") == "watchtower") {
            showWatchtower()
        }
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
        securePrefs.putString("interface", theme)
        applyTheme()
        showHome()
    }

    // ------------------------------------------------
    // BASE UI
    // ------------------------------------------------

    private fun createBase(title: String, scrollContent: Boolean = true) {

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

        if (scrollContent) {
            val pageScroll = ScrollView(this).apply {
                isFillViewport = true
                clipToPadding = false
                setVerticalScrollBarEnabled(false)
                addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
            }
            root.addView(pageScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        }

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
        val communityLayout = false
        val view = TextView(this).apply {
            text = if (communityLayout) label.uppercase(Locale.FRANCE) else label
            textSize = if (communityLayout) 12f else 21f
            letterSpacing = if (communityLayout) 0.12f else 0f
            typeface = Typeface.create(
                if (communityLayout) "sans-serif-medium" else "sans-serif",
                if (communityLayout) Typeface.BOLD else Typeface.BOLD
            )
            setTextColor(if (communityLayout) Color.rgb(132, 205, 224) else textColor())
            setPadding(0, if (communityLayout) dp(22f) else dp(15f), 0, dp(10f))
        }
        content.addView(view)
    }

    private fun addCard(
        title: String,
        description: String,
        action: () -> Unit
    ) {
        val communityLayout = page == "MODULES" || page == "PARAMÈTRES"
        val card = LinearLayout(this).apply {
            orientation = if (communityLayout) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (communityLayout) Gravity.CENTER_VERTICAL else Gravity.START
            setPadding(
                if (communityLayout) dp(14f) else dp(18f),
                if (communityLayout) dp(14f) else dp(15f),
                if (communityLayout) dp(12f) else dp(18f),
                if (communityLayout) dp(14f) else dp(15f)
            )
            background = if (communityLayout) {
                GradientDrawable().apply {
                    setColor(Color.rgb(12, 22, 36))
                    cornerRadius = dp(18f).toFloat()
                    setStroke(dp(1f), Color.rgb(35, 66, 86))
                }
            } else rounded(panel, 22)
            elevation = if (communityLayout) dp(2f).toFloat() else dp(5f).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

        if (communityLayout) {
            val marker = TextView(this).apply {
                text = "◈"
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(accent)
                background = GradientDrawable().apply {
                    setColor(Color.rgb(17, 48, 66))
                    cornerRadius = dp(12f).toFloat()
                    setStroke(dp(1f), Color.rgb(35, 91, 112))
                }
            }
            card.addView(marker, LinearLayout.LayoutParams(dp(42f), dp(42f)).apply {
                setMargins(0, 0, dp(13f), 0)
            })
        }

        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val heading = TextView(this).apply {
            text = title
            textSize = if (communityLayout) 15f else 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (communityLayout) Color.WHITE else accent)
        }
        val detail = TextView(this).apply {
            text = description
            textSize = if (communityLayout) 12.5f else 13f
            setTextColor(if (communityLayout) Color.rgb(174, 190, 204) else textColor())
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(0, dp(5f), 0, 0)
        }
        textColumn.addView(heading)
        textColumn.addView(detail)
        card.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))

        if (communityLayout) {
            val arrow = TextView(this).apply {
                text = "›"
                textSize = 27f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(112, 190, 218))
            }
            card.addView(arrow, LinearLayout.LayoutParams(dp(22f), -2))
        }

        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(if (communityLayout) 5f else 7f), 0, dp(if (communityLayout) 5f else 7f))
        content.addView(card, params)
    }

    // ------------------------------------------------
    // HOME
    // ------------------------------------------------

    private var cpuPreviousTotal = 0L
    private var cpuPreviousIdle = 0L
    private val homeStatsHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val homeStatsUpdater = object : Runnable {
        override fun run() {
            if (page != "ACCUEIL" || isFinishing || isDestroyed) return
            updateHomeStats()
            homeStatsHandler.postDelayed(this, 2_000L)
        }
    }

    private fun dp(value: Float): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun readCpuUsage(): Int? = runCatching {
        val fields = java.io.File("/proc/stat").bufferedReader().use { it.readLine().trim().split(Regex("\\s+")) }
        val values = fields.drop(1).take(8).map { it.toLong() }
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()
        val previousTotal = cpuPreviousTotal
        val previousIdle = cpuPreviousIdle
        cpuPreviousTotal = total
        cpuPreviousIdle = idle
        if (previousTotal == 0L) null else {
            val totalDelta = total - previousTotal
            val idleDelta = idle - previousIdle
            if (totalDelta <= 0L) null
            else ((100L * (totalDelta - idleDelta) / totalDelta).toInt()).coerceIn(0, 100)
        }
    }.getOrNull()

    private fun updateHomeStats() {
        val cpu = readCpuUsage()
        val memory = android.app.ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memory)
        val ramUsed = if (memory.totalMem > 0L) {
            (100L * (memory.totalMem - memory.availMem) / memory.totalMem).toInt().coerceIn(0, 100)
        } else null
        val battery = (getSystemService(BATTERY_SERVICE) as android.os.BatteryManager)
            .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .takeIf { it in 0..100 }

        findViewById<TextView>(1001)?.text = "CPU ${cpu?.let { "$it%" } ?: "—"}"
        findViewById<TextView>(1002)?.text = "RAM ${ramUsed?.let { "$it%" } ?: "—"}"
        findViewById<TextView>(1003)?.text = "Battery ${battery?.let { "$it%" } ?: "—"}"

        val active = termuxRuntimeStatus.contains("ready", true) ||
            termuxRuntimeStatus.contains("prêt", true) ||
            termuxRuntimeStatus.contains("actif", true) ||
            termuxRuntimeStatus.contains("connected", true) ||
            termuxRuntimeStatus.contains("connecté", true)
        findViewById<TextView>(1004)?.apply {
            text = if (active) "●  Termux Actif" else "●  Termux · état à vérifier"
            setTextColor(if (active) Color.rgb(100, 245, 190) else Color.rgb(160, 160, 170))
        }
    }

    private inner class OrionOrbView(context: android.content.Context) : View(context) {
        private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val cyan = Color.rgb(112, 231, 244)

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.39f
            line.strokeWidth = dp(1f).toFloat()
            line.color = Color.argb(45, 180, 220, 235)
            canvas.drawCircle(cx, cy, radius * 1.55f, line)

            line.strokeWidth = dp(2f).toFloat()
            line.color = cyan
            canvas.drawArc(cx-radius*1.55f, cy-radius*1.55f, cx+radius*1.55f, cy+radius*1.55f, 205f, 72f, false, line)
            line.color = Color.rgb(190, 150, 240)
            canvas.drawArc(cx-radius*1.55f, cy-radius*1.55f, cx+radius*1.55f, cy+radius*1.55f, 35f, 54f, false, line)

            val glow = android.graphics.RadialGradient(
                cx, cy, radius * 1.18f,
                intArrayOf(Color.argb(85, 70, 205, 235), Color.argb(18, 50, 150, 190), Color.TRANSPARENT),
                floatArrayOf(0f, 0.62f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            fill.shader = glow
            canvas.drawCircle(cx, cy, radius * 1.18f, fill)
            fill.shader = null

            line.strokeWidth = dp(2.2f).toFloat()
            line.color = Color.argb(210, 205, 230, 245)
            val orbit = android.graphics.RectF(cx-radius*0.9f, cy-radius*0.62f, cx+radius*0.9f, cy+radius*0.62f)
            val rotation = (android.os.SystemClock.uptimeMillis() / 90L % 360L).toFloat()
            canvas.save()
            canvas.rotate(-32f + rotation, cx, cy)
            canvas.drawOval(orbit, line)
            canvas.restore()
            canvas.save()
            canvas.rotate(54f - rotation * 0.72f, cx, cy)
            canvas.drawOval(orbit, line)
            canvas.restore()
            canvas.save()
            canvas.rotate(105f + rotation * 0.42f, cx, cy)
            canvas.drawOval(orbit, line)
            canvas.restore()

            fill.shader = android.graphics.RadialGradient(
                cx, cy, radius * 0.72f,
                intArrayOf(Color.rgb(22, 58, 72), Color.rgb(5, 14, 22), Color.BLACK),
                null, android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius * 0.62f, fill)
            fill.shader = null
            line.strokeWidth = dp(2f).toFloat()
            line.color = Color.argb(180, 105, 225, 245)
            canvas.drawCircle(cx, cy, radius * 0.62f, line)
            postInvalidateDelayed(50L)
        }
    }

    private fun showHome() {
        page = "ACCUEIL"
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(24f), dp(18f), dp(24f), dp(16f))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val clockColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val clock = android.widget.TextClock(this).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            textSize = 43f
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setTextColor(Color.WHITE)
        }
        val date = TextView(this).apply {
            text = java.text.SimpleDateFormat("EEEE d MMM", Locale.FRANCE).format(java.util.Date())
                .replaceFirstChar { it.uppercase(Locale.FRANCE) }
            textSize = 15f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(Color.LTGRAY)
        }
        clockColumn.addView(clock)
        clockColumn.addView(date)
        header.addView(clockColumn, LinearLayout.LayoutParams(0, -2, 1f))
        val logo = TextView(this).apply {
            text = "O R I O N"
            textSize = 27f
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setTextColor(Color.WHITE)
        }
        header.addView(logo)
        root.addView(header, LinearLayout.LayoutParams(-1, dp(92f)))

        val visualArea = android.widget.FrameLayout(this).apply {
            contentDescription = "Noyau ORION. Glisser vers la gauche pour les modules, vers la droite pour les conversations."
        }
        val orb = OrionOrbView(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Noyau ORION — appuyer au centre pour activer la reconnaissance vocale"
            setOnClickListener {
                voiceActivationRequestedFromNucleus = true
                startListening()
            }
        }
        visualArea.addView(orb, android.widget.FrameLayout.LayoutParams(-1, -1))

        fun metric(id: Int, label: String, placementGravity: Int, top: Int, bottom: Int = 0): TextView {
            return TextView(this).apply {
                this.id = id
                text = label
                textSize = 13f
                letterSpacing = 0.04f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(210, 225, 232))
                visualArea.addView(this, android.widget.FrameLayout.LayoutParams(
                    -2, dp(30f), placementGravity
                ).apply {
                    topMargin = dp(top.toFloat())
                    bottomMargin = dp(bottom.toFloat())
                })
            }
        }
        metric(1001, "CPU —", Gravity.TOP or Gravity.CENTER_HORIZONTAL, 12)
            .setTextColor(Color.rgb(150, 238, 240))
        metric(1002, "RAM —", Gravity.CENTER, 90)
        metric(1003, "Battery —", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, 10)
        metric(1004, "●  Termux · vérification", Gravity.CENTER_VERTICAL or Gravity.START, 0)

        orb.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            override fun onTouch(v: View, event: android.view.MotionEvent): Boolean {
                when (event.action) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        return true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (kotlin.math.abs(dx) > dp(55f) && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            if (dx < 0) showModules() else showChat()
                        } else if (kotlin.math.abs(dx) < dp(12f) && kotlin.math.abs(dy) < dp(12f)) {
                            // The OrbView fills the visual area; only its actual central
                            // nucleus is a voice hot-zone. Decorative rings/metrics remain inert.
                            val centerX = v.width / 2f
                            val centerY = v.height / 2f
                            val nucleusRadius = minOf(v.width, v.height) * 0.39f * 0.62f
                            val touchRadius = kotlin.math.hypot(event.x - centerX, event.y - centerY)
                            if (touchRadius <= nucleusRadius) v.performClick()
                        }
                        return true
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> return true
                }
                return true
            }
        })
        root.addView(visualArea, LinearLayout.LayoutParams(-1, 0, 1f))

        // Voice input is available only from the central ORION nucleus.

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun actionButton(symbol: String, label: String, action: () -> Unit) {
            val button = TextView(this).apply {
                text = symbol
                contentDescription = label
                textSize = 27f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(135, 235, 245))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(5, 8, 13))
                    setStroke(dp(1f), Color.rgb(40, 48, 60))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            actions.addView(button, LinearLayout.LayoutParams(dp(78f), dp(78f)).apply {
                setMargins(dp(12f), 0, dp(12f), 0)
            })
        }
        actionButton("▣", "Caméra et documents") { openDocumentPicker() }
        actionButton("□", "Modules") { showModules() }
        actionButton("⚙", "Paramètres") { showSettings() }
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(86f)))

        setContentView(root)
        updateHomeStats()
        homeStatsHandler.removeCallbacks(homeStatsUpdater)
        homeStatsHandler.postDelayed(homeStatsUpdater, 2_000L)
    }

    // ------------------------------------------------
    // ANDROID–TERMUX RUNTIME LIFECYCLE
    // ------------------------------------------------

    private fun refreshTermuxRuntime() {
        runtimeExecutor.execute {
            var snapshot = termuxRuntimeCoordinator.inspect()
            if ((!snapshot.bridgeReachable || !snapshot.modelReachable) &&
                securePrefs.getBoolean("termux_auto_start", false) &&
                !runtimeStartAttemptedThisSession
            ) {
                runtimeStartAttemptedThisSession = true
                val startResult = termuxRuntimeCoordinator.requestStart()
                if (startResult.isSuccess) {
                    for (attempt in 0 until 15) {
                        Thread.sleep(1_000)
                        snapshot = termuxRuntimeCoordinator.inspect()
                        if (snapshot.ready) break
                    }
                } else {
                    val reason = startResult.exceptionOrNull()?.message
                        ?: "Autorisation Termux indisponible."
                    snapshot = snapshot.copy(detail = "$reason CORE Android autonome.")
                }
            }
            termuxRuntimeStatus = snapshot.detail
            runOnUiThread {
                if (!isFinishing && !isDestroyed && page == "ACCUEIL") showHome()
            }
        }
    }

    private fun showRuntimeControls() {
        val options = arrayOf(
            "Vérifier la disponibilité",
            "Démarrer Termux maintenant",
            "Activer le démarrage automatique",
            "Désactiver le démarrage automatique",
            "Arrêter proprement les services Termux"
        )
        AlertDialog.Builder(this)
            .setTitle("Démarrage unifié ORION")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> refreshTermuxRuntime()
                    1 -> confirmTermuxStart()
                    2 -> AlertDialog.Builder(this)
                        .setMessage("Autoriser ORION à demander le démarrage du moteur Termux lors de l'ouverture de l'application ? Termux doit être installé et configuré pour accepter RUN_COMMAND.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Autoriser") { _, _ ->
                            securePrefs.putBoolean("termux_auto_start", true)
                            runtimeStartAttemptedThisSession = false
                            refreshTermuxRuntime()
                        }.show()
                    3 -> {
                        securePrefs.putBoolean("termux_auto_start", false)
                        termuxRuntimeStatus = "Démarrage automatique désactivé."
                        showHome()
                    }
                    4 -> confirmTermuxStop()
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun confirmTermuxStop() {
        AlertDialog.Builder(this)
            .setTitle("Arrêter les services locaux ?")
            .setMessage("ORION demandera l'exécution du script d'arrêt configuré. L'application Android et son CORE autonome resteront disponibles.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Arrêter") { _, _ ->
                runtimeExecutor.execute {
                    val result = termuxRuntimeCoordinator.requestStop()
                    termuxRuntimeStatus = if (result.isSuccess) {
                        "Demande d'arrêt envoyée à Termux ; vérification de l'état en cours."
                    } else {
                        (result.exceptionOrNull()?.message ?: "Arrêt non disponible.") +
                            " Le CORE Android reste actif."
                    }
                    Thread.sleep(1_500)
                    val snapshot = termuxRuntimeCoordinator.inspect()
                    if (!snapshot.bridgeReachable && result.isSuccess) {
                        termuxRuntimeStatus = "Services Termux arrêtés ou bridge indisponible. CORE Android autonome."
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            showHome()
                            Toast.makeText(this, termuxRuntimeStatus, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun confirmTermuxStart() {
        AlertDialog.Builder(this)
            .setTitle("Démarrer le moteur local ?")
            .setMessage("ORION va demander à Termux d'exécuter son script de démarrage configuré. Aucun terminal ne sera ouvert et aucun microphone ne sera activé.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Démarrer") { _, _ ->
                runtimeExecutor.execute {
                    val result = termuxRuntimeCoordinator.requestStart()
                    var snapshot = termuxRuntimeCoordinator.inspect()
                    if (result.isSuccess) {
                        for (attempt in 0 until 15) {
                            if (snapshot.ready) break
                            Thread.sleep(1_000)
                            snapshot = termuxRuntimeCoordinator.inspect()
                        }
                    } else {
                        snapshot = snapshot.copy(
                            detail = (result.exceptionOrNull()?.message
                                ?: "Demande de démarrage refusée.") + " CORE Android autonome."
                        )
                    }
                    termuxRuntimeStatus = snapshot.detail
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            showHome()
                            Toast.makeText(this, termuxRuntimeStatus, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    // ------------------------------------------------
    // CHAT
    // ------------------------------------------------

    private fun showChat() {

        page = "MESSAGERIE"
        createBase("MESSAGERIE", scrollContent = false)

        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(4f), 0, dp(10f))
            isSmoothScrollingEnabled = true
        }

        conversation = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(8f))
        }

        scroll.addView(conversation)

        // Keep the newest message visible when Android resizes the chat viewport
        // to make room for the IME keyboard.
        var previousViewportHeight = 0
        scroll.addOnLayoutChangeListener { view, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val currentHeight = bottom - top
            val oldHeight = oldBottom - oldTop
            if (previousViewportHeight == 0) previousViewportHeight = oldHeight
            if (currentHeight > 0 && currentHeight < previousViewportHeight) {
                view.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
            if (currentHeight > 0) previousViewportHeight = currentHeight
        }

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
            setPadding(dp(10f), dp(8f), dp(6f), dp(8f))
            background = rounded(Color.rgb(12, 24, 39), dp(24f).toInt())
            elevation = dp(3f).toFloat()
        }

        input = EditText(this).apply {
            hint = "Écrire à ORION..."
            setTextColor(textColor())
            setHintTextColor(Color.GRAY)
            textSize = 15f
            setSingleLine(false)
            minLines = 1
            maxLines = 5
            gravity = Gravity.CENTER_VERTICAL
            setHorizontallyScrolling(false)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            background = rounded(Color.rgb(20, 36, 54), dp(18f).toInt())
        }

        composer.addView(
            input,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        fun sendCurrentMessage() {
            val message = input.text.toString().trim()
            if (message.isNotEmpty()) {
                input.text.clear()
                processMessage(message)
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
        }

        val send = makeButton("➤").apply {
            contentDescription = "Envoyer le message"
            minWidth = dp(48f)
            minHeight = dp(48f)
            setOnClickListener { sendCurrentMessage() }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                sendCurrentMessage()
                true
            } else false
        }

        composer.addView(send)
        content.addView(composer, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8f)
        })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addMessageView(message: String): View {

        val user = message.startsWith("MOI:")
        val displayText = when {
            user -> message.removePrefix("MOI:").trim()
            message.startsWith("ORION:") -> message.removePrefix("ORION:").trim()
            else -> message
        }

        val bubble = TextView(this).apply {
            text = displayText
            textSize = 15f
            setTextColor(if (user) Color.WHITE else textColor())
            setPadding(dp(15f), dp(12f), dp(15f), dp(12f))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            background = GradientDrawable().apply {
                setColor(if (user) accent else panel)
                setCornerRadii(if (user) {
                    floatArrayOf(dp(20f).toFloat(), dp(20f).toFloat(), dp(20f).toFloat(), dp(20f).toFloat(),
                        dp(6f).toFloat(), dp(6f).toFloat(), dp(20f).toFloat(), dp(20f).toFloat())
                } else {
                    floatArrayOf(dp(20f).toFloat(), dp(20f).toFloat(), dp(20f).toFloat(), dp(20f).toFloat(),
                        dp(20f).toFloat(), dp(20f).toFloat(), dp(6f).toFloat(), dp(6f).toFloat())
                })
            }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (user) Gravity.END else Gravity.START
            setPadding(dp(3f), 0, dp(3f), 0)
        }

        row.addView(
            bubble,
            LinearLayout.LayoutParams(-2, -2).apply {
                setMargins(dp(5f), dp(5f), dp(5f), dp(5f))
            }
        )

        row.alpha = 0f
        row.translationY = dp(10f).toFloat()
        conversation.addView(row)
        row.animate().alpha(1f).translationY(0f).setDuration(220L).start()

        scroll.post {
            scroll.fullScroll(View.FOCUS_DOWN)
        }
        return row
    }

    private fun addTypingIndicator(): View {
        val bubble = TextView(this).apply {
            text = "●  ●  ●"
            textSize = 13f
            letterSpacing = 0.08f
            setTextColor(Color.rgb(112, 220, 238))
            setPadding(dp(17f), dp(13f), dp(17f), dp(13f))
            background = rounded(Color.rgb(12, 27, 45), dp(20f).toInt())
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(dp(3f), 0, dp(3f), 0)
            alpha = 0f
            translationY = dp(8f).toFloat()
        }
        row.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
            setMargins(dp(5f), dp(5f), dp(5f), dp(5f))
        })
        conversation.addView(row)
        row.animate().alpha(1f).translationY(0f).setDuration(180L).start()
        android.animation.ObjectAnimator.ofFloat(bubble, View.ALPHA, 0.35f, 1f).apply {
            duration = 620L
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return row
    }

    private fun processMessage(message: String, speakResponse: Boolean = false) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return

        history.add("MOI: $trimmed")
        addMessageView("MOI: $trimmed")
        // Persister immédiatement le message utilisateur, même si le modèle
        // devient indisponible ou si l'activité est interrompue pendant le calcul.
        while (history.size > 200) history.removeAt(0)
        encryptedDataRepository.saveConversationHistory(activeConversationId, history, 200)
        val requestConversationId = activeConversationId

        // Capture uniquement les demandes explicites de mémorisation.
        // Les formulations usuelles en français sont acceptées sans déclencher
        // une sauvegarde lorsqu'on parle simplement de la mémoire.
        val explicitMemoryPrefixes = listOf(
            "mémorise que ",
            "mémorise :",
            "souviens-toi que ",
            "souviens-toi de ",
            "rappelle-toi que ",
            "retiens que ",
            "garde en mémoire que ",
            "garde en memoire que ",
            "mets en mémoire que ",
            "mets en memoire que ",
            "enregistre que ",
            "note que "
        )
        val explicitMemoryText = explicitMemoryPrefixes.firstNotNullOfOrNull { prefix ->
            trimmed.takeIf { it.startsWith(prefix, ignoreCase = true) }
                ?.drop(prefix.length)?.trim()?.trimStart(':', '-', ' ')
                ?.takeIf { it.isNotEmpty() }
        }

        if (explicitMemoryText != null) {
            val structuredResult = runCatching {
                structuredMemoryRepository.remember(
                    subject = "Utilisateur",
                    predicate = "information déclarée",
                    value = explicitMemoryText,
                    content = explicitMemoryText,
                    source = "conversation:user-explicit",
                    confidence = 0.95,
                    tags = setOf("utilisateur", "explicite")
                )
            }.getOrNull()
            val saved = structuredResult != null &&
                structuredResult.relation != com.orion.assistant.core.OrionMemoryRelation.DUPLICATE
            finishAssistantTurn(
                if (saved) "C'est enregistré dans la mémoire locale ORION."
                else "Cette information est vide ou déjà présente dans la mémoire locale.",
                conversationId = requestConversationId,
                speakResponse = speakResponse
            )
            return
        }

        if (trimmed.contains("paramètre", true)) {
            finishAssistantTurn("Ouverture des paramètres.", conversationId = requestConversationId, speakResponse = speakResponse)
            showSettings()
            return
        }
        if (trimmed.contains("module", true)) {
            finishAssistantTurn("Ouverture des modules.", conversationId = requestConversationId, speakResponse = speakResponse)
            showModules()
            return
        }
        if (trimmed.contains("mémoire", true)) {
            finishAssistantTurn("Ouverture de la mémoire locale.", conversationId = requestConversationId, speakResponse = speakResponse)
            showMemory()
            return
        }

        val pendingView = addTypingIndicator()
        val knownSpeakerNames = OrionAgentPersonaCatalog.all().mapTo(mutableSetOf()) {
            it.displayName.lowercase()
        }
        val previousTurns = history.dropLast(1).mapNotNull { entry ->
            when {
                entry.startsWith("MOI:") ->
                    OrionConversationTurn(OrionTurnRole.USER, entry.removePrefix("MOI:").trim())
                entry.contains(':') && entry.substringBefore(':').trim().lowercase() in knownSpeakerNames ->
                    OrionConversationTurn(OrionTurnRole.ASSISTANT, entry.substringAfter(':').trim())
                else -> null
            }
        }

        responseExecutor.execute {
            val reply = orionCore.respond(trimmed, previousTurns)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val citedAnswer = if (reply.references.isEmpty()) reply.text else {
                    val sources = reply.references.mapNotNull { item ->
                        item.source?.takeIf { it.startsWith("https://") }?.let { "• ${item.title}: $it" }
                    }.distinct().take(3)
                    if (sources.isEmpty()) reply.text
                    else reply.text + "\n\nSources consultées :\n" + sources.joinToString("\n")
                }
                finishAssistantTurn(citedAnswer, pendingView, reply.speakerAgentId, requestConversationId, speakResponse)
            }
        }
    }

    private fun finishAssistantTurn(
        answer: String,
        pendingView: View? = null,
        speakerAgentId: String = "orion",
        conversationId: String = activeConversationId,
        speakResponse: Boolean = false
    ) {
        (pendingView?.parent as? android.view.ViewGroup)?.removeView(pendingView)
        val speakerName = OrionAgentPersonaCatalog.find(speakerAgentId)?.displayName ?: "ORION"
        val response = "$speakerName: $answer"
        val targetHistory = if (conversationId == activeConversationId) history else
            encryptedDataRepository.loadConversationHistory(conversationId, 200).toMutableList()
        targetHistory.add(response)
        while (targetHistory.size > 200) targetHistory.removeAt(0)
        encryptedDataRepository.saveConversationHistory(conversationId, targetHistory, 200)
        if (conversationId == activeConversationId) {
            history.clear()
            history.addAll(targetHistory)
            addMessageView(response)
        }
        // La lecture vocale appartient à la requête qui l'a demandée.
        // Une réponse tardive ne doit pas consommer le signal d'une autre requête.
        if (speakResponse && conversationId == activeConversationId) {
            speak(answer, speakerAgentId)
        }

        // Le tour est déjà persisté dans la session qui a émis la requête.
        runCatching {
            if (knowledgeGapStore.pendingRequests(limit = 1).isNotEmpty()) {
                OrionKnowledgeAuditScheduler.enqueueImmediate(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::knowledgeGapStore.isInitialized) {
            runCatching {
                if (knowledgeGapStore.pendingRequests(limit = 1).isNotEmpty()) {
                    OrionKnowledgeAuditScheduler.enqueueImmediate(this)
                }
            }
        }
        if (page == "PARAMÈTRES" && ::nativeGgufModelGateway.isInitialized) showSettings()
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

        addCard("ACTIVATION VOCALE", "La reconnaissance vocale se déclenche uniquement en appuyant sur le noyau ORION de l'écran d'accueil.") { showModuleInfo("Activation vocale", "Revenez à l'accueil et appuyez sur le noyau central ORION pour parler.") }

        val stop = makeButton("■ ARRÊTER LA VOIX")

        stop.setOnClickListener {
            speechRecognizer?.cancel()
            tts?.stop()
            voiceStatus.text = "ÉTAT : ARRÊTÉ"
        }

        content.addView(stop)

        addCard(
            "INFORMATIONS",
            "Reconnaissance française et synthèse vocale Android. Les réponses des spécialistes utilisent leur profil vocal; les voix réellement distinctes dépendent des voix françaises installées sur l'appareil.",
        ) {
            speak("Le système vocal est prêt.")
        }
    }

    private fun startListening() {

        if (!voiceActivationRequestedFromNucleus || page != "ACCUEIL") return

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceActivationRequestedFromNucleus = false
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

        voiceActivationRequestedFromNucleus = false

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
                // Les demandes vocales générales empruntent le même pipeline CORE
                // que les messages écrits : contexte, mémoire, recherche et modèle.
                showChat()
                processMessage(command, speakResponse = true)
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

    private fun speak(message: String, speakerAgentId: String = "orion") {

        if (tts?.isSpeaking == true) {
            tts?.stop()
        }
        voicePersonaRouter?.apply(speakerAgentId)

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
            voicePersonaRouter = tts?.let(::OrionAndroidVoicePersonaRouter)
            voicePersonaRouter?.apply("orion")
        }
    }

    // ------------------------------------------------
    // MODULES
    // ------------------------------------------------

    private fun showModules() {

        page = "MODULES"
        createBase("MODULES", scrollContent = true)

        addTitle("ARCHITECTURE ORION")

        addCard(
            "🧠 INTELLIGENCE ARTIFICIELLE",
            "Routeur de modèles local Qwen connecté au runtime Termux ; disponibilité liée à l’état du moteur.",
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
            "📐 SOPHIA / APPRENTISSAGE",
            "Fiches de révision issues des connaissances enregistrées, évaluations indicatives et progression chiffrée.",
        ) {
            showLearning()
        }

        addCard(
            "🌐 RECHERCHE",
            "SESHAT interroge les fournisseurs connectés : Wikipédia FR, DuckDuckGo Instant Answers et Bing RSS.",
        ) {
            showSearch()
        }

        addCard(
            "🧠 SESHAT / AUDIT HEBDOMADAIRE",
            "Audit automatique environ tous les 7 jours lorsque le réseau est disponible. Aucune demande sans besoin réel répété sur plusieurs missions.",
        ) {
            showKnowledgeGaps()
        }

        addCard(
            "🔭 WATCHTOWER",
            "Veille périodique WorkManager, récupération HTTPS bornée et notifications Android sur autorisation.",
        ) {
            showWatchtower()
        }

        addCard(
            "🛠 COMPÉTENCES DYNAMIQUES",
            "Compétences déclaratives versionnées, activation approuvée et exécution limitée aux capacités CORE autorisées.",
        ) {
            showSkills()
        }

        addCard(
            "🧭 MASTER AGENT",
            "Décomposer une demande, mobiliser la mémoire et la recherche, puis coordonner la synthèse.",
        ) {
            showOrchestration()
        }

        addCard(
            "📁 IMPORTER UN DOCUMENT",
            "Importer texte, DOCX, XLSX, PPTX, PDF et images (OCR local) dans la base chiffrée.",
        ) {
            openDocumentPicker()
        }

        addCard(
            "🛠 AUTOMATISATION",
            "Actions Android typées, diagnostic local, notes chiffrées et confirmations à usage unique.",
        ) {
            showAutomation()
        }
    }

    private fun showSearch() {
        page = "RECHERCHE"
        createBase("RECHERCHE", scrollContent = true)
        addTitle("SESHAT — RECHERCHE WEB")
        addCard(
            "FOURNISSEURS CONNECTÉS",
            "Recherche fédérée avec délai borné, déduplication et validation des sources HTTP(S). Les fournisseurs indisponibles sont ignorés."
        ) {}

        val queryInput = EditText(this).apply {
            hint = "Que souhaites-tu rechercher ?"
            setTextColor(textColor())
            setHintTextColor(Color.GRAY)
            setSingleLine(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        content.addView(queryInput)
        val status = TextView(this).apply {
            text = "Saisis une requête pour lancer la recherche."
            setTextColor(textColor())
            setPadding(0, dp(10f), 0, dp(10f))
        }
        content.addView(status)
        val resultsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(resultsPanel)

        fun performSearch() {
            val query = queryInput.text.toString().trim()
            if (query.isBlank()) {
                status.text = "Saisis d'abord un sujet."
                return
            }
            status.text = "Recherche en cours…"
            resultsPanel.removeAllViews()
            responseExecutor.execute {
                val result = runCatching { orionSearchEngine.search(query, 5) }
                runOnUiThread {
                    if (isFinishing || isDestroyed || page != "RECHERCHE") return@runOnUiThread
                    resultsPanel.removeAllViews()
                    result.onSuccess { items ->
                        if (items.isEmpty()) {
                            status.text = "Aucun résultat vérifié. Vérifie la connexion ou reformule la requête."
                        } else {
                            status.text = "${items.size} résultat(s) vérifié(s)."
                            items.forEach { item ->
                                val card = TextView(this).apply {
                                    text = "${item.title}\n\n${item.content.take(360)}\n\nSource : ${item.source ?: "non précisée"}"
                                    textSize = 14f
                                    setTextColor(textColor())
                                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                                    background = rounded(panel, dp(14f).toInt())
                                    isClickable = true
                                    isFocusable = true
                                    setOnClickListener {
                                        AlertDialog.Builder(this@MainActivity)
                                            .setTitle(item.title)
                                            .setMessage("${item.content}\n\nSource : ${item.source ?: "non précisée"}")
                                            .setPositiveButton("Fermer", null)
                                            .show()
                                    }
                                }
                                resultsPanel.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                                    bottomMargin = dp(10f)
                                })
                            }
                        }
                    }.onFailure { error ->
                        status.text = "Recherche impossible : ${error.message ?: "erreur fournisseur"}"
                    }
                }
            }
        }

        content.addView(makeButton("RECHERCHER").apply {
            setOnClickListener { performSearch() }
        })
        queryInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                performSearch()
                true
            } else false
        }
    }

    private fun showKnowledgeGaps() {
        page = "SESHAT"
        createBase("SESHAT / CONNAISSANCES")
        addTitle("AUDIT HEBDOMADAIRE DES BESOINS")

        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1_000L
        val recentEvidence = knowledgeGapStore.evidenceSince(cutoff)
        val allRequests = knowledgeGapStore.listRequests()
            .sortedByDescending { it.createdAtMillis }
        val requests = allRequests.take(30)
        val pending = allRequests.filter {
            it.status == com.orion.assistant.core.OrionKnowledgeGapRequestStatus.PENDING
        }

        addCard(
            "CONTRÔLE",
            "Indices réels sur 7 jours : ${recentEvidence.size}\nDemandes en attente : ${pending.size}\nDemandes enregistrées : ${requests.size}\n\nSeuil normal : au moins deux missions distinctes pour le même agent et le même besoin. Les lacunes bloquantes peuvent déclencher une demande urgente."
        ) {}

        content.addView(makeButton("EXÉCUTER L'AUDIT MAINTENANT").apply {
            setOnClickListener {
                OrionKnowledgeAuditScheduler.enqueueImmediate(this@MainActivity)
                Toast.makeText(
                    this@MainActivity,
                    "Audit SESHAT planifié. Sans preuve suffisante, aucune demande ne sera créée.",
                    Toast.LENGTH_LONG
                ).show()
            }
        })

        if (pending.isEmpty()) {
            addCard("AUCUNE DEMANDE EN ATTENTE", "SESHAT ne crée pas de demandes artificielles. Les besoins sont enregistrés uniquement à partir de lacunes signalées par les agents.") {}
        } else {
            addTitle("DEMANDES EN ATTENTE")
            pending.forEach { request ->
                addCard(
                    "${request.agentId.uppercase()} — ${request.query}",
                    "Domaine : ${request.domain}\nPriorité : ${request.priority}\nMissions concernées : ${request.missionIds.size}\nBesoin : ${request.need}"
                ) {}
            }
        }

        val fulfilled = requests.filter {
            it.status == com.orion.assistant.core.OrionKnowledgeGapRequestStatus.FULFILLED
        }.take(5)
        if (fulfilled.isNotEmpty()) {
            addTitle("DERNIÈRES DEMANDES TRAITÉES")
            fulfilled.forEach { request ->
                addCard(
                    "${request.agentId.uppercase()} — ${request.query}",
                    "Traité par SESHAT · ${request.missionIds.size} missions à l'origine de la demande."
                ) {}
            }
        }
    }

    private fun showLearning() {
        page = "APPRENTISSAGE"
        createBase("SOPHIA / APPRENTISSAGE")
        addTitle("RÉVISION ET PROGRESSION")

        val cards = learningStore.loadDeck()
        val assessments = learningStore.loadAssessments()
        val progress = pedagogyEngine.progress(cards, assessments)
        addCard(
            "PROGRESSION",
            "Fiches : ${progress.totalCards}\nTentées : ${progress.attemptedCards}\nMaîtrisées : ${progress.masteredCards}\n\nÉvaluation indicative par correspondance de notions ; elle ne remplace pas une correction experte."
        ) {}

        val topicInput = EditText(this).apply {
            hint = "Sujet (ex. loi d'Ohm, mécanique, chimie)"
            setSingleLine(true)
        }
        content.addView(topicInput)
        content.addView(makeButton("GÉNÉRER DES FICHES DEPUIS DATA").apply {
            setOnClickListener {
                val topic = topicInput.text.toString().trim()
                if (topic.isBlank()) {
                    Toast.makeText(this@MainActivity, "Indique un sujet.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val result = runCatching {
                    val sources = encryptedDataRepository.search(topic, 40)
                    pedagogyEngine.createFlashcards(sources)
                }
                result.onSuccess { generated ->
                    if (generated.isEmpty()) {
                        Toast.makeText(
                            this@MainActivity,
                            "Aucune connaissance locale correspondante. Enregistre d'abord des sources ou des notes dans DATA.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        learningStore.upsertDeck(generated)
                        Toast.makeText(this@MainActivity, "${generated.size} fiches créées à partir de DATA.", Toast.LENGTH_SHORT).show()
                        showLearning()
                    }
                }.onFailure {
                    Toast.makeText(this@MainActivity, it.message ?: "Création des fiches impossible.", Toast.LENGTH_LONG).show()
                }
            }
        })

        if (cards.isEmpty()) {
            addCard("AUCUN PAQUET DE RÉVISION", "Les fiches sont créées uniquement à partir de connaissances déjà enregistrées et sourcées.") {}
        } else {
            addTitle("FICHES — ${cards.size}")
            cards.forEach { card ->
                val assessment = assessments[card.id]
                val status = assessment?.let { "Dernier résultat : ${it.scorePercent} %" } ?: "Pas encore évaluée"
                addCard(
                    card.question,
                    "$status\nSource : ${card.source ?: "Connaissance locale"}"
                ) {
                    showLearningAnswerDialog(card)
                }
            }
            content.addView(makeButton("EFFACER LE PAQUET DE RÉVISION").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Effacer ce paquet ?")
                        .setMessage("Les fiches et leurs évaluations seront supprimées du stockage chiffré.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer") { _, _ ->
                            learningStore.saveDeck(emptyList())
                            showLearning()
                        }
                        .show()
                }
            })
        }
    }

    private fun showLearningAnswerDialog(card: OrionFlashcard) {
        val answerInput = EditText(this).apply {
            hint = "Écris ta réponse ici"
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP
        }
        AlertDialog.Builder(this)
            .setTitle(card.question)
            .setView(answerInput)
            .setNegativeButton("Fermer", null)
            .setPositiveButton("ÉVALUER") { _, _ ->
                val result = runCatching {
                    pedagogyEngine.assessAnswer(card, answerInput.text.toString())
                }
                result.onSuccess { assessment ->
                    learningStore.saveAssessment(card.id, assessment)
                    val matched = assessment.matchedConcepts.joinToString(", ").ifBlank { "aucun" }
                    val missing = assessment.missingConcepts.joinToString(", ").ifBlank { "aucun" }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Évaluation indicative : ${assessment.scorePercent} %")
                        .setMessage(
                            "${assessment.feedback}\n\nNotions repérées : $matched\nNotions à revoir : $missing\n\nRéponse de référence :\n${card.answer}"
                        )
                        .setPositiveButton("Continuer") { _, _ -> showLearning() }
                        .show()
                }.onFailure {
                    Toast.makeText(this@MainActivity, it.message ?: "Évaluation impossible.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun showAutomation() {
        page = "AUTOMATISATION"
        createBase("AUTOMATISATION")
        addTitle("ACTIONS CONTRÔLÉES PAR LE CORE")
        addCard(
            "GARDE-FOUS",
            "ORION ne lance aucun shell ni commande arbitraire. Les actions sensibles affichent leur contenu exact et exigent une confirmation ponctuelle liée à cette action."
        ) {}

        content.addView(makeButton("LANCER UN DIAGNOSTIC LOCAL").apply {
            setOnClickListener {
                executeAutomationCapability("automation.run_diagnostics", emptyMap())
            }
        })
        content.addView(makeButton("RAFRAÎCHIR LA VEILLE MAINTENANT").apply {
            setOnClickListener {
                executeAutomationCapability("automation.refresh_watchlist", emptyMap())
            }
        })
        content.addView(makeButton("CRÉER UNE NOTE PRIVÉE").apply {
            setOnClickListener { showAutomationNoteDialog() }
        })
        content.addView(makeButton("OUVRIR UNE SECTION ORION").apply {
            setOnClickListener {
                val labels = arrayOf("Accueil", "Mémoire", "Apprentissage", "Watchtower", "Paramètres")
                val targets = arrayOf("home", "memory", "learning", "watchtower", "settings")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Choisir la section")
                    .setItems(labels) { _, index ->
                        val target = targets[index]
                        confirmAutomationCapability(
                            capabilityId = "automation.open_section",
                            arguments = mapOf("target" to target),
                            summary = "Ouvrir la section « ${labels[index]} »."
                        )
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
            }
        })
    }

    private fun showAutomationNoteDialog() {
        val titleInput = EditText(this).apply {
            hint = "Titre de la note"
            setSingleLine(true)
        }
        val bodyInput = EditText(this).apply {
            hint = "Contenu de la note"
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
            addView(titleInput)
            addView(bodyInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Nouvelle note privée")
            .setView(form)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val arguments = mapOf(
                    "title" to titleInput.text.toString().trim(),
                    "content" to bodyInput.text.toString().trim()
                )
                confirmAutomationCapability(
                    capabilityId = "automation.create_note",
                    arguments = arguments,
                    summary = "Enregistrer la note « ${arguments["title"]} » dans DATA chiffré."
                )
            }
            .show()
    }

    private fun confirmAutomationCapability(
        capabilityId: String,
        arguments: Map<String, String>,
        summary: String
    ) {
        val details = arguments["content"]?.take(500)?.let { "\n\nContenu :\n$it" }.orEmpty()
        AlertDialog.Builder(this)
            .setTitle("Confirmation requise")
            .setMessage(summary + details + "\n\nCette autorisation sera valable une seule fois pour cette action exacte.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Confirmer") { _, _ ->
                val token = actionConfirmationAuthority.issueAfterUserApproval(capabilityId, arguments)
                executeAutomationCapability(capabilityId, arguments, token)
            }
            .show()
    }

    private fun executeAutomationCapability(
        capabilityId: String,
        arguments: Map<String, String>,
        confirmationToken: String? = null
    ) {
        val result = orionCore.executeCapability(
            OrionCapabilityRequest(
                capabilityId = capabilityId,
                arguments = arguments,
                confirmationToken = confirmationToken
            )
        )
        val details = result.data.entries.take(5).joinToString("\n") { "${it.key} : ${it.value}" }
        val message = if (details.isBlank()) result.message else result.message + "\n" + details
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showWatchtower() {
        page = "WATCHTOWER"
        createBase("WATCHTOWER")
        addTitle("VEILLE DES SOURCES")

        val autoEnabled = securePrefs.getBoolean("watchtower_auto_enabled", false)
        val monitoringActive = autoEnabled
        val alertsEnabled = areWatchtowerNotificationsEnabled()
        addCard(
            "ÉTAT DU MOTEUR",
            "Sources chiffrées et contrôles HTTPS planifiés par Android. " +
                "Le suivi continue même si les notifications sont désactivées. " +
                (if (alertsEnabled) "Alertes locales autorisées." else "Alertes locales désactivées : les changements ne déclencheront pas de notification.") +
                " L'intervalle minimal demandé est de 15 minutes."
        ) {}
        content.addView(makeButton(
            if (monitoringActive) "DÉSACTIVER LA VEILLE AUTOMATIQUE" else "ACTIVER / RÉACTIVER LA VEILLE AUTOMATIQUE"
        ).apply {
            setOnClickListener {
                if (monitoringActive) {
                    securePrefs.putBoolean("watchtower_auto_enabled", false)
                    OrionWatchtowerWorkScheduler.cancel(this@MainActivity)
                    Toast.makeText(this@MainActivity, "Vérifications automatiques désactivées.", Toast.LENGTH_SHORT).show()
                    showWatchtower()
                } else {
                    enableWatchtowerMonitoring()
                }
            }
        })

        content.addView(makeButton("AJOUTER UNE SOURCE HTTPS").apply {
            setOnClickListener {
                val topicInput = EditText(this@MainActivity).apply {
                    hint = "Sujet à surveiller"
                    setSingleLine(true)
                }
                val urlInput = EditText(this@MainActivity).apply {
                    hint = "https://site.example/page"
                    setSingleLine(true)
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_URI
                }
                val form = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20f), dp(8f), dp(20f), 0)
                    addView(topicInput)
                    addView(urlInput)
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Nouvelle veille")
                    .setView(form)
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Enregistrer") { _, _ ->
                        val result = runCatching {
                            watchtowerEngine.addWatch(
                                url = urlInput.text.toString(),
                                topic = topicInput.text.toString()
                            )
                        }
                        result.onSuccess {
                            if (securePrefs.getBoolean("watchtower_auto_enabled", false)) {
                                OrionWatchtowerWorkScheduler.ensureScheduled(this@MainActivity)
                            }
                            Toast.makeText(this@MainActivity, "Source ajoutée à la veille.", Toast.LENGTH_SHORT).show()
                            showWatchtower()
                        }.onFailure {
                            Toast.makeText(
                                this@MainActivity,
                                it.message ?: "Impossible d'ajouter cette source.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    .show()
            }
        })

        val entries = watchtowerEngine.listWatches()
        addTitle("SOURCES ENREGISTRÉES — ${entries.size}")
        if (entries.isEmpty()) {
            addCard("AUCUNE SOURCE", "Ajoute une URL HTTPS publique ou demande à ORION de surveiller un sujet.") {}
        } else {
            entries.forEach { entry ->
                val checked = entry.lastCheckedAtMillis?.let {
                    java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(java.util.Date(it))
                } ?: "Aucun instantané reçu"
                addCard(
                    entry.topic,
                    "${entry.url}\nFréquence cible : ${entry.intervalMillis / 3_600_000} h\nDernière vérification : $checked"
                ) {
                    AlertDialog.Builder(this)
                        .setTitle("Gérer la veille")
                        .setMessage("Supprimer cette source de la liste de veille ?")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ ->
                            watchtowerEngine.removeWatch(entry.id)
                            if (watchtowerEngine.listWatches().isEmpty()) {
                                OrionWatchtowerWorkScheduler.cancel(this@MainActivity)
                            }
                            showWatchtower()
                        }
                        .show()
                }
            }
        }
    }

    private fun enableWatchtowerMonitoring() {
        if (watchtowerEngine.listWatches().isEmpty()) {
            Toast.makeText(this, "Ajoute d'abord une source à surveiller.", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                watchtowerNotificationRequestCode
            )
            return
        }
        // Monitoring is an explicit user choice and does not depend on the
        // optional notification permission. The worker keeps snapshots current;
        // the notification layer independently checks the OS grant.
        activateWatchtowerMonitoring()
    }

    private fun areWatchtowerNotificationsEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = manager.getNotificationChannel("orion_watchtower_changes")
            if (channel != null && channel.importance == android.app.NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    private fun activateWatchtowerMonitoring() {
        securePrefs.putBoolean("watchtower_auto_enabled", true)
        OrionWatchtowerWorkScheduler.ensureScheduled(this)
        val message = if (areWatchtowerNotificationsEnabled()) {
            "Veille automatique activée avec alertes. Android peut différer les contrôles pour préserver la batterie."
        } else {
            "Veille automatique activée. Les contrôles continueront sans notifications ; autorise-les dans les paramètres Android pour recevoir les alertes."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        showWatchtower()
    }

    private fun showSkills() {
        page = "COMPÉTENCES"
        createBase("COMPÉTENCES")
        addTitle("REGISTRE DES COMPÉTENCES")

        addCard(
            "FABRIQUE CONTRÔLÉE",
            "Les compétences assemblent des capacités CORE déjà installées. Aucun code généré n'est compilé ou exécuté dans le processus Android."
        ) {}

        content.addView(makeButton("PROPOSER UNE COMPÉTENCE").apply {
            setOnClickListener { showCreateSkillDialog() }
        })

        val skills = skillFactory.list().sortedWith(compareBy<OrionManagedSkillDefinition> { it.id }.thenBy { it.version })
        if (skills.isEmpty()) {
            addCard(
                "AUCUNE PROPOSITION",
                "Compose une compétence à partir des diagnostics locaux disponibles. Toute activation demandera une approbation explicite."
            ) {}
            return
        }

        skills.forEach { skill ->
            addCard(
                "${skill.title} — v${skill.version} (${skill.state.name})",
                skill.description + "\nÉtapes : ${skill.steps.size}"
            ) {}

            when (skill.state) {
                com.orion.assistant.core.OrionSkillState.DRAFT -> {
                    content.addView(makeButton("APPROUVER ET ACTIVER").apply {
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Activer cette compétence ?")
                                .setMessage("La compétence pourra exécuter uniquement les capacités non destructives déjà installées, chacune soumise aux permissions CORE.")
                                .setNegativeButton("Annuler", null)
                                .setPositiveButton("Activer") { _, _ ->
                                    val arguments = mapOf(
                                        "id" to skill.id,
                                        "version" to skill.version.toString()
                                    )
                                    val token = actionConfirmationAuthority.issueAfterUserApproval(
                                        OrionSkillFactoryCapabilities.ACTIVATE_ID,
                                        arguments
                                    )
                                    val result = orionCore.executeCapability(
                                        OrionCapabilityRequest(
                                            OrionSkillFactoryCapabilities.ACTIVATE_ID,
                                            arguments,
                                            confirmationToken = token
                                        )
                                    )
                                    if (result.status == OrionCapabilityStatus.SUCCESS) showSkills()
                                    else Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                                }
                                .show()
                        }
                    })
                }
                com.orion.assistant.core.OrionSkillState.ACTIVE -> {
                    content.addView(makeButton("EXÉCUTER").apply {
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Exécuter cette compétence ?")
                                .setMessage(
                                    "Les ${skill.steps.size} étapes seront exécutées via le registre CORE. " +
                                        "Chaque capacité vérifiera à nouveau ses permissions. " +
                                        "Cette approbation autorise une seule exécution."
                                )
                                .setNegativeButton("Annuler", null)
                                .setPositiveButton("Exécuter") { _, _ ->
                                    val arguments = mapOf("id" to skill.id)
                                    val token = actionConfirmationAuthority.issueAfterUserApproval(
                                        OrionSkillFactoryCapabilities.RUN_ID,
                                        arguments
                                    )
                                    responseExecutor.execute {
                                        val result = runCatching {
                                            orionCore.executeCapability(
                                                OrionCapabilityRequest(
                                                    OrionSkillFactoryCapabilities.RUN_ID,
                                                    arguments,
                                                    confirmationToken = token
                                                )
                                            )
                                        }
                                        runOnUiThread {
                                            if (!isFinishing && !isDestroyed) {
                                                val message = result.fold(
                                                    onSuccess = { execution ->
                                                        if (execution.status == OrionCapabilityStatus.SUCCESS) {
                                                            val completed = execution.data["completed_steps"] ?: "0"
                                                            val state = if (execution.data["success"] == "true") "terminée" else "interrompue"
                                                            "Compétence ${skill.id} : $state.\n" +
                                                                "Étapes traitées : $completed/${skill.steps.size}\n" +
                                                                (execution.data["step_results"] ?: "")
                                                        } else execution.message
                                                    },
                                                    onFailure = { it.message ?: "Échec de la compétence." }
                                                )
                                                AlertDialog.Builder(this@MainActivity)
                                                    .setTitle("Résultat")
                                                    .setMessage(message)
                                                    .setPositiveButton("OK", null)
                                                    .show()
                                            }
                                        }
                                    }
                                }
                                .show()
                        }
                    })
                    content.addView(makeButton("DÉSACTIVER").apply {
                        setOnClickListener {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Désactiver cette compétence ?")
                                .setNegativeButton("Annuler", null)
                                .setPositiveButton("Désactiver") { _, _ ->
                                    val arguments = mapOf(
                                        "id" to skill.id,
                                        "version" to skill.version.toString()
                                    )
                                    val token = actionConfirmationAuthority.issueAfterUserApproval(
                                        OrionSkillFactoryCapabilities.DISABLE_ID,
                                        arguments
                                    )
                                    val result = orionCore.executeCapability(
                                        OrionCapabilityRequest(
                                            OrionSkillFactoryCapabilities.DISABLE_ID,
                                            arguments,
                                            confirmationToken = token
                                        )
                                    )
                                    if (result.status == OrionCapabilityStatus.SUCCESS) showSkills()
                                    else Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                                }
                                .show()
                        }
                    })
                }
                com.orion.assistant.core.OrionSkillState.DISABLED -> {
                    val hasNewerVersion = skills.any { it.id == skill.id && it.version > skill.version }
                    if (hasNewerVersion) {
                        content.addView(makeButton("RESTAURER CETTE VERSION").apply {
                            setOnClickListener {
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle("Restaurer la version ${skill.version} ?")
                                    .setMessage("Une nouvelle version active sera créée. L'historique existant sera conservé.")
                                    .setNegativeButton("Annuler", null)
                                    .setPositiveButton("Restaurer") { _, _ ->
                                        val arguments = mapOf(
                                            "id" to skill.id,
                                            "target_version" to skill.version.toString()
                                        )
                                        val token = actionConfirmationAuthority.issueAfterUserApproval(
                                            OrionSkillFactoryCapabilities.ROLLBACK_ID,
                                            arguments
                                        )
                                        val result = orionCore.executeCapability(
                                            OrionCapabilityRequest(
                                                OrionSkillFactoryCapabilities.ROLLBACK_ID,
                                                arguments,
                                                confirmationToken = token
                                            )
                                        )
                                        if (result.status == OrionCapabilityStatus.SUCCESS) showSkills()
                                        else Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                                    }
                                    .show()
                            }
                        })
                    }
                }
            }
        }
    }

    private fun showCreateSkillDialog() {
        val candidates = capabilityRegistryForSkills.available()
            .filter { it.id in setOf("runtime.profile", "models.router.health") && !it.destructive }
        if (candidates.isEmpty()) {
            Toast.makeText(this, "Aucune capacité sûre disponible pour composer une compétence.", Toast.LENGTH_LONG).show()
            return
        }
        val selected = BooleanArray(candidates.size)
        AlertDialog.Builder(this)
            .setTitle("Choisir les capacités autorisées")
            .setMultiChoiceItems(candidates.map { "${it.title} (${it.id})" }.toTypedArray(), selected) { _, which, checked ->
                selected[which] = checked
            }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val steps = candidates.indices.filter { selected[it] }
                    .take(12)
                    .map { OrionSkillStep(candidates[it].id) }
                if (steps.isEmpty()) {
                    Toast.makeText(this, "Sélectionne au moins une capacité.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val idInput = EditText(this).apply {
                    hint = "Identifiant (ex. diagnostic-quotidien)"
                    setSingleLine(true)
                }
                val titleInput = EditText(this).apply {
                    hint = "Nom de la compétence"
                    setSingleLine(true)
                }
                val descriptionInput = EditText(this).apply {
                    hint = "Description et objectif"
                    minLines = 2
                    maxLines = 4
                }
                val form = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20f), dp(8f), dp(20f), 0)
                    addView(idInput)
                    addView(titleInput)
                    addView(descriptionInput)
                }
                AlertDialog.Builder(this)
                    .setTitle("Définir la compétence")
                    .setView(form)
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Créer le brouillon") { _, _ ->
                        val id = idInput.text.toString().trim()
                        val latestVersion = skillFactory.list()
                            .filter { it.id == id }
                            .maxOfOrNull { it.version } ?: 0
                        val arguments = linkedMapOf(
                            "id" to id,
                            "version" to (latestVersion + 1).toString(),
                            "title" to titleInput.text.toString(),
                            "description" to descriptionInput.text.toString(),
                            "step_count" to steps.size.toString()
                        )
                        steps.forEachIndexed { index, step ->
                            arguments["step_${index}_capability"] = step.capabilityId
                            step.arguments.forEach { (key, value) ->
                                arguments["step_${index}_arg_$key"] = value
                            }
                        }
                        val result = orionCore.executeCapability(
                            OrionCapabilityRequest(OrionSkillFactoryCapabilities.PROPOSE_ID, arguments)
                        )
                        if (result.status == OrionCapabilityStatus.SUCCESS) {
                            Toast.makeText(this, "Brouillon enregistré. Activation soumise à approbation.", Toast.LENGTH_LONG).show()
                            showSkills()
                        } else {
                            Toast.makeText(this, result.message.ifBlank { "Proposition refusée." }, Toast.LENGTH_LONG).show()
                        }
                    }
                    .show()
            }
            .show()
    }

    private fun showOrchestration() {
        page = "MASTER AGENT"
        createBase("MASTER AGENT")
        addTitle("ORCHESTRATION DES COMPÉTENCES")

        val requestInput = EditText(this).apply {
            hint = "Décris la recherche ou la tâche à coordonner…"
            minLines = 3
            maxLines = 6
            setTextColor(textColor())
            setHintTextColor(Color.LTGRAY)
            setPadding(14, 12, 14, 12)
            background = rounded(panel, 16)
        }
        content.addView(
            requestInput,
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 8, 0, 12) }
        )

        val resultView = TextView(this).apply {
            text = "Le Master Agent peut coordonner les fournisseurs mémoire, recherche Web et modèle actuellement connectés. Les tâches et leurs dépendances seront affichées après exécution."
            textSize = 14f
            setTextColor(textColor())
            setPadding(12, 12, 12, 12)
        }
        content.addView(resultView)

        val execute = makeButton("ANALYSER ET EXÉCUTER")
        execute.setOnClickListener {
            val request = requestInput.text?.toString()?.trim().orEmpty()
            if (request.isBlank()) {
                Toast.makeText(this, "Saisis une demande à coordonner.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            execute.isEnabled = false
            resultView.text = "ORION prépare le plan et exécute les tâches indépendantes…"
            responseExecutor.execute {
                val result = runCatching { orionCore.orchestrateRequest(request) }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    execute.isEnabled = true
                    resultView.text = result.fold(
                        onSuccess = { orchestration ->
                            if (orchestration == null) {
                                "Master Agent indisponible : aucun orchestrateur n'est configuré."
                            } else buildString {
                                append(if (orchestration.success) "EXÉCUTION TERMINÉE" else "EXÉCUTION INCOMPLÈTE")
                                orchestration.errorCode?.let { append("\nCode : ").append(it) }
                                append("\n\nOrdre d'exécution : ")
                                append(orchestration.executionOrder.joinToString(" → ").ifBlank { "aucune tâche réussie" })
                                orchestration.taskResults.values.forEach { task ->
                                    append("\n\n[").append(task.state.name).append("] ")
                                    append(task.taskId).append(" — agent : ").append(task.agentId)
                                    append(" — tentatives : ").append(task.attempts)
                                    task.errorCode?.let { append("\nErreur : ").append(it) }
                                    if (task.content.isNotBlank()) append("\n").append(task.content)
                                    task.artifacts.forEach { artifact ->
                                        append("\n• ").append(artifact.title)
                                        artifact.source?.let { append(" — ").append(it) }
                                    }
                                }
                            }
                        },
                        onFailure = { failure ->
                            "Échec de l'orchestration : ${failure.message ?: "erreur inconnue"}"
                        }
                    )
                }
            }
        }
        content.addView(
            execute,
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 8) }
        )
    }

    private fun openDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "text/plain", "text/markdown", "text/csv",
                    "application/json", "application/xml", "text/xml",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    "application/pdf", "image/jpeg", "image/png", "image/webp"
                )
            )
        }
        startActivityForResult(intent, documentImportRequestCode)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            documentImportRequestCode -> importTextDocument(uri)
            dataBackupExportRequestCode -> promptBackupPassphrase(uri, exporting = true)
            dataBackupImportRequestCode -> promptBackupPassphrase(uri, exporting = false)
        }
    }

    private fun launchDataBackupPicker(exporting: Boolean) {
        val intent = if (exporting) {
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, "ORION_DATA.orionbackup")
            }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream"))
            }
        }
        startActivityForResult(intent, if (exporting) dataBackupExportRequestCode else dataBackupImportRequestCode)
    }

    private fun promptBackupPassphrase(uri: Uri, exporting: Boolean) {
        val field = EditText(this).apply {
            hint = "Phrase secrète (12 caractères minimum)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(if (exporting) "Chiffrer la sauvegarde DATA" else "Déverrouiller la sauvegarde DATA")
            .setMessage("Cette phrase secrète n'est pas enregistrée. Conservez-la : elle sera nécessaire pour restaurer les données.")
            .setView(field)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val passphrase = field.text.toString().toCharArray()
                if (passphrase.size < 12) {
                    Toast.makeText(this, "La phrase secrète doit contenir au moins 12 caractères.", Toast.LENGTH_LONG).show()
                    passphrase.fill(0.toChar())
                    return@setPositiveButton
                }
                responseExecutor.execute {
                    var dataRestored = false
                    val result = runCatching {
                        val manager = OrionDataBackupManager()
                        val temporary = java.io.File(cacheDir, "orion-data-backup-${System.nanoTime()}.tmp")
                        try {
                            if (exporting) {
                                manager.exportEncrypted(orionDataStore.dataDirectory, temporary, passphrase)
                                contentResolver.openOutputStream(uri, "w")?.use { output ->
                                    temporary.inputStream().use { it.copyTo(output) }
                                } ?: throw IllegalStateException("Impossible d'écrire le fichier sélectionné.")
                                "Sauvegarde ORION DATA chiffrée créée."
                            } else {
                                contentResolver.openInputStream(uri)?.use { input ->
                                    temporary.outputStream().use { output ->
                                        val buffer = ByteArray(16 * 1024)
                                        var total = 0L
                                        while (true) {
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            total += count
                                            require(total <= 64L * 1024L * 1024L + 128L) { "Sauvegarde trop volumineuse." }
                                            output.write(buffer, 0, count)
                                        }
                                    }
                                } ?: throw IllegalStateException("Impossible de lire le fichier sélectionné.")
                                val restored = manager.importEncrypted(
                                    temporary, orionDataStore.dataDirectory, passphrase,
                                    OrionDataBackupManager.ConflictPolicy.REJECT_EXISTING
                                )
                                dataRestored = true
                                "Restauration terminée : $restored fichier(s) importé(s)."
                            }
                        } finally { temporary.delete(); passphrase.fill(0.toChar()) }
                    }.getOrElse { "Échec de la sauvegarde/restauration : ${it.message ?: "erreur inconnue"}" }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            if (dataRestored) {
                                encryptedDataRepository.reload()
                                structuredMemoryRepository.reload()
                                history.clear()
                                history.addAll(encryptedDataRepository.loadConversationHistory(activeConversationId, 200))
                                if (page == "MESSAGERIE") showChat()
                            }
                            AlertDialog.Builder(this).setMessage(result).setPositiveButton("OK", null).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun importTextDocument(uri: Uri) {
        val documentName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Document importé"

        Toast.makeText(this, "Import du document en cours…", Toast.LENGTH_SHORT).show()
        responseExecutor.execute {
            val result = runCatching {
                val input = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Impossible d'ouvrir ce document.")
                val bytes = input.use { stream ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > maxDocumentImportBytes) {
                            throw IllegalArgumentException("Document trop volumineux : limite de 10 Mio.")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val mimeType = contentResolver.getType(uri).orEmpty().lowercase()
                val fileExtension = documentName.substringAfterLast('.', "").lowercase()
                val extension = fileExtension.ifBlank {
                    when (mimeType) {
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
                        "application/pdf" -> "pdf"
                        "image/jpeg" -> "jpg"
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> ""
                    }
                }
                val text = when (extension) {
                    "docx", "xlsx", "pptx" ->
                        OrionOfficeDocumentParser.extract(bytes, extension)
                    "pdf" -> documentOcr.extractPdf(bytes)
                    "jpg", "jpeg", "png", "webp" -> documentOcr.extractImageText(bytes)
                    else -> com.orion.assistant.core.OrionTextDocumentPolicy.decode(bytes)
                }
                val saved = encryptedDataRepository.save(
                    OrionKnowledgeItem(
                        title = documentName.take(180),
                        content = text,
                        source = "document-local-import:$extension"
                    )
                )
                if (!saved) throw IllegalStateException("Document déjà présent ou impossible à enregistrer.")
                "Document enregistré dans la base de connaissances ORION."
            }.getOrElse { failure ->
                failure.message ?: "Échec de l'importation du document."
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                if (page == "MÉMOIRE") showMemory()
            }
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
        createBase("INTELLIGENCE", scrollContent = true)

        val profile = runtimeProbe.snapshot()
        val nativeReady = ::nativeGgufModelGateway.isInitialized &&
            nativeGgufModelGateway.hasImportedModel()
        val nativeDescription = if (::nativeGgufModelGateway.isInitialized)
            nativeGgufModelGateway.modelDescription() else "Initialisation en cours"
        val memoryCount = runCatching { structuredMemoryRepository.snapshot().size }.getOrDefault(0)
        val knowledgeCount = runCatching { encryptedDataRepository.listKnowledge().size }.getOrDefault(0)
        val conversationCount = runCatching { encryptedDataRepository.listConversationIds().size }.getOrDefault(0)
        val capabilityCount = runCatching { capabilityRegistryForSkills.available().size }.getOrDefault(0)
        val ram = profile?.let {
            "${it.availableRamBytes / (1024L * 1024L)} Mio disponibles / ${it.totalRamBytes / (1024L * 1024L)} Mio"
        } ?: "Mesure indisponible"
        val storage = profile?.let { "${it.availableStorageBytes / (1024L * 1024L)} Mio disponibles" }
            ?: "Mesure indisponible"

        addTitle("ÉTAT DU MOTEUR IA")
        addCard(
            "ROUTEUR D'INTELLIGENCE",
            "Priorité au moteur GGUF natif : ${if (nativeReady) "modèle importé" else "aucun modèle importé"}. Passerelle Qwen/Termux : $termuxRuntimeStatus"
        ) { showRuntimeControls() }

        addCard(
            "MODÈLE GGUF NATIF",
            "$nativeDescription\nInférence locale dans l'APK : ${if (nativeReady) "prête à être essayée" else "en attente d'un modèle GGUF importé"}."
        ) { startActivity(Intent(this, GgufModelManagerActivity::class.java)) }

        addCard(
            "QWEN — TERMUX",
            "Adresse locale : 127.0.0.1:8080\nBridge : 127.0.0.1:8002\nÉtat : $termuxRuntimeStatus"
        ) { showRuntimeControls() }

        addTitle("CORE ET CAPACITÉS")
        addCard(
            "CORE ORION",
            "Orchestrateur central actif dans l'application. $capabilityCount capacités enregistrées dans le registre contrôlé."
        ) { showOrchestration() }

        addCard(
            "MÉMOIRE PARTAGÉE",
            "$memoryCount faits structurés en mémoire chiffrée, $knowledgeCount éléments de connaissance et $conversationCount conversation(s) locale(s)."
        ) { showMemory() }

        addTitle("RESSOURCES DE L'APPAREIL")
        addCard("MÉMOIRE VIVE", "$ram\nLes seuils de disponibilité déterminent si un modèle local peut être chargé.") {
            showModuleInfo("Mémoire vive", ram)
        }
        addCard("STOCKAGE", storage) { showModuleInfo("Stockage disponible", storage) }
        addCard(
            "PROCESSEUR ET RÉSEAU",
            "Cœurs logiques : ${profile?.cpuCores ?: "—"}\nABI : ${profile?.supportedAbis?.joinToString() ?: "—"}\nRéseau Internet : ${profile?.networkAvailable?.let { if (it) "disponible" else "indisponible" } ?: "—"}\nBatterie : ${profile?.batteryPercent?.let { "$it %" } ?: "—"}"
        ) {
            showModuleInfo(
                "Diagnostic matériel",
                "Cœurs : ${profile?.cpuCores ?: "—"}\nABI : ${profile?.supportedAbis?.joinToString() ?: "—"}\nRéseau : ${profile?.networkAvailable ?: "—"}\nBatterie : ${profile?.batteryPercent ?: "—"}"
            )
        }
        content.addView(makeButton("ACTUALISER LES DIAGNOSTICS").apply {
            setOnClickListener {
                refreshTermuxRuntime()
                showIntelligence()
            }
        })
    }

    // ------------------------------------------------
    // MEMORY
    // ------------------------------------------------

    private fun createConversation() {
        val id = "c_" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
        if (!encryptedDataRepository.saveConversationHistory(id, emptyList())) {
            AlertDialog.Builder(this).setMessage("Impossible de créer une conversation dans le stockage chiffré.")
                .setPositiveButton("OK", null).show()
            return
        }
        switchConversation(id)
    }

    private fun chooseConversation() {
        val ids = encryptedDataRepository.listConversationIds().distinct()
        if (ids.isEmpty()) {
            createConversation()
            return
        }
        val labels = ids.map { id -> if (id == activeConversationId) "● $id (active)" else id }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choisir une conversation")
            .setItems(labels) { _, which -> switchConversation(ids[which]) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun switchConversation(conversationId: String) {
        if (!Regex("[A-Za-z0-9_-]{1,64}").matches(conversationId)) return
        activeConversationId = conversationId
        prefs.edit().putString("active_conversation_id", conversationId).apply()
        history.clear()
        history.addAll(encryptedDataRepository.loadConversationHistory(conversationId, 200))
        showChat()
    }

    private fun showMemory() {

        page = "MÉMOIRE"
        createBase("MÉMOIRE", scrollContent = true)

        addTitle("MÉMOIRE UTILISATEUR")
        val memories = structuredMemoryRepository.snapshot().map { fact ->
            OrionKnowledgeItem(
                title = "${fact.subject} — ${fact.predicate}",
                content = fact.content,
                source = fact.source
            )
        }
        if (memories.isEmpty()) {
            addCard("AUCUNE MÉMOIRE", "Les informations explicitement mémorisées apparaîtront ici.") {}
        } else {
            memories.forEach { item ->
                addCard(item.title, item.content + (item.source?.let { "\nSource : $it" } ?: "")) {}
            }
            content.addView(makeButton("EFFACER LA MÉMOIRE UTILISATEUR").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Effacer les mémoires ?")
                        .setMessage("Cette opération supprimera les informations mémorisées par ORION.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer") { _, _ ->
                            structuredMemoryRepository.clear()
                            showMemory()
                        }
                        .show()
                }
            })
        }

        addTitle("BASE DE CONNAISSANCES")
        val knowledge = encryptedDataRepository.listKnowledge()
        if (knowledge.isEmpty()) {
            addCard("AUCUNE CONNAISSANCE", "Les résultats pertinents acquis par ORION apparaîtront ici.") {}
        } else {
            knowledge.forEach { item ->
                addCard(item.title, item.content + (item.source?.let { "\nSource : $it" } ?: "")) {}
            }
            content.addView(makeButton("EFFACER LES CONNAISSANCES").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Effacer les connaissances ?")
                        .setMessage("Cette opération supprimera les connaissances acquises localement.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer") { _, _ ->
                            encryptedDataRepository.clearKnowledge()
                            showMemory()
                        }
                        .show()
                }
            })
        }

        addTitle("MISSIONS DU CORE")
        val missions = missionJournal.list(20)
        if (missions.isEmpty()) {
            addCard("AUCUNE MISSION ARCHIVÉE", "Les missions orchestrées par les agents apparaîtront ici avec leurs checkpoints.") {}
        } else {
            missions.forEach { mission ->
                val completed = mission.tasks.count { it.state == OrionMissionTaskState.SUCCESS }
                val uncertain = mission.tasks.count {
                    ((it.state == OrionMissionTaskState.RUNNING ||
                        it.state == OrionMissionTaskState.NEEDS_CONFIRMATION) &&
                        it.attempts < 2) ||
                        (it.state == OrionMissionTaskState.FAILED && it.retryable && it.attempts < 2)
                }
                addCard(
                    "${mission.state.name} — ${mission.objective.take(72)}",
                    "${completed}/${mission.tasks.size} tâches réussies • ${uncertain} tâche(s) nécessitant une vérification • ID : ${mission.missionId}"
                ) { resumeMissionFromUi(mission.missionId) }
            }
        }

        addTitle("CONVERSATIONS")
        content.addView(makeButton("NOUVELLE CONVERSATION").apply {
            setOnClickListener { createConversation() }
        })
        content.addView(makeButton("CHANGER DE CONVERSATION").apply {
            setOnClickListener { chooseConversation() }
        })
        addCard("SESSION ACTIVE", "$activeConversationId — historique isolé et chiffré.") {}

        addTitle("HISTORIQUE CONVERSATIONNEL")
        if (history.isEmpty()) {
            addCard("AUCUN MESSAGE", "Les conversations apparaîtront ici.") {}
        } else {
            history.forEach { message ->
                addCard(message, "Conversation enregistrée sur cet appareil.") {}
            }
        }

        content.addView(makeButton("EFFACER L'HISTORIQUE").apply {
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Effacer l'historique ?")
                    .setMessage("Cette opération supprimera les conversations enregistrées.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Effacer") { _, _ ->
                        history.clear()
                        encryptedDataRepository.saveConversationHistory(activeConversationId, emptyList())
                        prefs.edit()
                            .remove("history")
                            .remove("history_ordered")
                            .apply()
                        showMemory()
                    }
                    .show()
            }
        })
    }

    private fun resumeMissionFromUi(missionId: String) {
        val checkpoint = missionJournal.load(missionId) ?: run {
            Toast.makeText(this, "Checkpoint de mission introuvable.", Toast.LENGTH_LONG).show()
            showMemory()
            return
        }
        val uncertainTasks = checkpoint.tasks.filter {
            ((it.state == OrionMissionTaskState.RUNNING ||
                it.state == OrionMissionTaskState.NEEDS_CONFIRMATION) &&
                it.attempts < 2) ||
                (it.state == OrionMissionTaskState.FAILED && it.retryable && it.attempts < 2)
        }
        if (uncertainTasks.isEmpty()) {
            executeMissionResume(missionId, emptySet())
            return
        }
        val labels = uncertainTasks.map { "${it.agentId} / ${it.taskId}" }.toTypedArray()
        val selected = BooleanArray(labels.size)
        AlertDialog.Builder(this)
            .setTitle("Vérifier avant reprise")
            .setMessage(
                "Certaines tâches étaient en cours ou ont échoué lors de la dernière sauvegarde. " +
                    "Elles ne seront pas relancées sans votre confirmation explicite. " +
                    "Ne sélectionnez une tâche qu'après avoir vérifié qu'une éventuelle action précédente n'a pas déjà été effectuée."
            )
            .setMultiChoiceItems(labels, selected) { _, which, checked ->
                selected[which] = checked
            }
            .setNegativeButton("Annuler", null)
            .setNeutralButton("Reprendre uniquement les tâches sûres") { _, _ ->
                executeMissionResume(missionId, emptySet())
            }
            .setPositiveButton("Confirmer les tâches sélectionnées") { _, _ ->
                val confirmed = uncertainTasks.filterIndexed { index, _ -> selected[index] }
                    .map { it.taskId }.toSet()
                executeMissionResume(missionId, confirmed)
            }
            .show()
    }

    private fun executeMissionResume(missionId: String, confirmedTaskIds: Set<String>) {
        Toast.makeText(this, "Reprise de la mission demandée…", Toast.LENGTH_SHORT).show()
        responseExecutor.execute {
            val result = orionCore.resumeMission(missionId, confirmedTaskIds)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val message = when {
                    result == null -> "Reprise impossible : checkpoint ou plan incomplet."
                    result.success -> "Mission terminée. Tous les résultats sont enregistrés."
                    result.errorCode == "mission_checkpoint_mismatch" ->
                        "Reprise bloquée : le checkpoint ne correspond plus au plan."
                    else -> "Mission partiellement reprise : ${result.errorCode ?: "vérification requise"}."
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                showMemory()
            }
        }
    }

    // ------------------------------------------------
    // PARAMÈTRES
    // ------------------------------------------------

    private fun showSettings() {

        page = "PARAMÈTRES"
        createBase("PARAMÈTRES", scrollContent = true)

        addTitle("CONFIGURATION ORION")
        addCard(
            "INTERFACE PRINCIPALE",
            "Choisir l'apparence générale d'ORION."
        ) { chooseTheme() }

        addTitle("MOTEUR IA LOCAL — GGUF")
        addCard(
            "GÉRER LE MODÈLE GGUF NATIF",
            "Moteur llama.cpp intégré à l’APK. Modèle actuel : " +
                (if (::nativeGgufModelGateway.isInitialized) nativeGgufModelGateway.modelDescription() else "initialisation…") +
                ". Importer un fichier GGUF pour activer l’inférence locale sans Termux."
        ) {
            startActivity(Intent(this, GgufModelManagerActivity::class.java))
        }

        addTitle("LIAISON ANDROID–TERMUX")

        addCard(
            "APPAIRER LE RUNTIME TERMUX",
            if (securePrefs.getString("termux_bridge_token", null).isNullOrBlank())
                "Aucun jeton enregistré. Générer le jeton depuis Termux puis le saisir ici."
            else "Jeton enregistré dans les préférences chiffrées. L'identité du runtime est épinglée après vérification."
        ) {
            showTermuxBridgePairing()
        }

        val authorityStorageStatus = authorityManifestAnchor.storageStatus()
        val authoritySnapshot = authorityManifestAnchor.snapshot()
        val authorityDetail = when (authorityStorageStatus) {
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.NOT_PROVISIONED ->
                "Aucune racine d’autorité provisionnée. La révocation fédérée reste désactivée."
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.INVALID ->
                "Ancre existante illisible ou incohérente. État bloqué par sécurité; aucune réinitialisation automatique."
            AndroidKeystoreAuthorityManifestAnchor.StorageStatus.VALID ->
                authoritySnapshot?.let {
                    "Racine épinglée : ${it.rootFingerprintSha256}\nManifeste v${it.manifestVersion} — ${it.manifestDigestSha256}"
                } ?: "Ancre annoncée valide mais état indisponible. Révocation désactivée."
        }
        addCard(
            "CONFIANCE FÉDÉRÉE — RACINE D’AUTORITÉ",
            authorityDetail        ) {
            showFederationAuthorityConsent()
        }

        addCard(
            "DISSOCIER CET APPAREIL",
            "Effacer le jeton et l'identité épinglée sur Android. Pour invalider aussi le secret côté Termux, effectuer ensuite sa rotation depuis Termux."
        ) {
            AlertDialog.Builder(this)
                .setTitle("Dissocier Android")
                .setMessage(
                    "Cette action efface les identifiants enregistrés sur cet appareil. Elle ne révoque pas à elle seule le jeton conservé par Termux. " +
                        "Pour invalider l'ancien jeton, arrête ORION Termux puis exécute : " +
                        "python start_orion_termux.py --rotate-bridge-pairing --data \$HOME/ORION_DATA_ADAPTIVE_VALIDATION. " +
                        "Le nouvel appairage sera nécessaire pour reconnecter Android."
                )
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Dissocier") { _, _ ->
                    securePrefs.putString("termux_bridge_token", "")
                    securePrefs.putString("termux_runtime_id", "")
                    refreshTermuxRuntime()
                }
                .show()
        }

        addTitle("DONNÉES ORION")

        addCard(
            "EXPORTER UNE SAUVEGARDE CHIFFRÉE",
            "Créer un fichier ORION DATA protégé par phrase secrète."
        ) {
            launchDataBackupPicker(exporting = true)
        }

        addCard(
            "RESTAURER UNE SAUVEGARDE",
            "Importer une sauvegarde chiffrée. Les fichiers existants sont préservés : les conflits interrompent la restauration."
        ) {
            launchDataBackupPicker(exporting = false)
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

        addCard(
            "INFORMATIONS",
            "ORION ULTIMATE — version de l'application et état des composants."
        ) { showModuleInfo("À propos d'ORION", "Interface Android native avec moteur GGUF local intégré lorsque le modèle importé est compatible.") }
    }


    private fun showFederationAuthorityConsent() {
        val bridgeToken = securePrefs.getString("termux_bridge_token", null)
        if (bridgeToken.isNullOrBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Appairage requis")
                .setMessage("Appaire d’abord le runtime Termux dans la section Android–Termux. Aucun manifeste ne sera accepté sans bridge authentifié.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        OrionFederationAuthorityConsentUi(
            activity = this,
            coordinator = termuxRuntimeCoordinator,
            anchor = authorityManifestAnchor,
            backgroundExecutor = runtimeExecutor
        ) { result ->
            result.onSuccess { snapshot ->
                Toast.makeText(
                    this,
                    "Racine vérifiée — manifeste v${snapshot.manifestVersion}. La révocation n’est pas automatiquement activée.",
                    Toast.LENGTH_LONG
                ).show()
                if (page == "PARAMÈTRES") showSettings()
            }
        }.show()
    }
    private fun showTermuxBridgePairing() {
        val field = EditText(this).apply {
            hint = "Jeton de 32 octets (Base64 URL-safe)"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(securePrefs.getString("termux_bridge_token", "") ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle("Appairage cryptographique Termux")
            .setMessage(
                "Dans Termux, exécute d'abord : python start_orion_termux.py --show-bridge-pairing --data \$HOME/ORION_DATA_ADAPTIVE_VALIDATION\n" +
                    "Copie uniquement le jeton affiché ici. Il sera conservé dans les préférences chiffrées Android. " +
                    "Le runtime sera ensuite authentifié par challenge HMAC et son identifiant sera épinglé."
            )
            .setView(field)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val token = field.text.toString().trim()
                val valid = token.matches(Regex("[A-Za-z0-9_-]{43}")) && runCatching {
                    val decoded = java.util.Base64.getUrlDecoder().decode(token)
                    decoded.size == 32 &&
                        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(decoded) == token
                }.getOrDefault(false)
                if (!valid) {
                    Toast.makeText(this, "Jeton invalide : 32 octets Base64 URL-safe requis.", Toast.LENGTH_LONG).show()
                } else {
                    securePrefs.putString("termux_bridge_token", token)
                    securePrefs.putString("termux_runtime_id", "")
                    Toast.makeText(this, "Jeton enregistré. Vérification de l'identité Termux…", Toast.LENGTH_LONG).show()
                    refreshTermuxRuntime()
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

                securePrefs.putString("interface", theme)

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

        if (requestCode == watchtowerNotificationRequestCode) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                activateWatchtowerMonitoring()
            } else {
                // A denied notification permission must not disable monitoring.
                // Only the delivery of alerts is unavailable.
                activateWatchtowerMonitoring()
            }
        } else if (requestCode == 101 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED &&
            voiceActivationRequestedFromNucleus && page == "ACCUEIL"
        ) {
            startListening()

        } else if (requestCode == 101) {
            voiceActivationRequestedFromNucleus = false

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

        // Stop UI polling and both background queues with the Activity lifecycle.
        homeStatsHandler.removeCallbacks(homeStatsUpdater)
        responseExecutor.shutdownNow()
        runtimeExecutor.shutdownNow()
        if (::orionSearchEngine.isInitialized) orionSearchEngine.close()
        if (::nativeGgufModelGateway.isInitialized) nativeGgufModelGateway.unload()
        speechRecognizer?.destroy()
        speechRecognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}
