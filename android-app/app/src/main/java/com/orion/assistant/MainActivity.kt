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
import android.speech.tts.UtteranceProgressListener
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
import com.orion.assistant.core.OrionStatisticsEngine
import com.orion.assistant.core.OrionStatisticsCapability
import com.orion.assistant.core.OrionTaskManager
import com.orion.assistant.core.OrionTaskCapabilities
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
import com.orion.assistant.core.AndroidOrionFederationIdentityService
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var securePrefs: AndroidEncryptedOrionPreferences
    private lateinit var missionJournal: AndroidEncryptedOrionMissionJournal
    private lateinit var agentRuntime: AndroidOrionAgentRuntime
    private lateinit var watchStore: AndroidEncryptedOrionWatchStore
    private lateinit var watchtowerEngine: OrionWatchtowerEngine
    private lateinit var skillFactory: OrionSkillFactory
    private lateinit var pedagogyEngine: OrionPedagogyEngine
    private lateinit var learningStore: AndroidEncryptedOrionLearningStore
    private lateinit var knowledgeGapStore: AndroidEncryptedOrionKnowledgeGapStore
    private lateinit var capabilityRegistryForSkills: OrionCapabilityRegistry
    private val statisticsEngine = OrionStatisticsEngine()
    private lateinit var taskManager: OrionTaskManager
    private lateinit var actionConfirmationAuthority: OrionActionConfirmationAuthority
    private lateinit var capabilityAuditSink: AndroidEncryptedOrionCapabilityAuditSink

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
    private lateinit var activityStatusView: TextView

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
    private lateinit var serverModelGateway: OrionServerModelGateway
    private lateinit var authorityManifestAnchor: AndroidKeystoreAuthorityManifestAnchor
    private lateinit var federationIdentityService: AndroidOrionFederationIdentityService
    private lateinit var documentOcr: AndroidDocumentOcr
    private val responseExecutor = Executors.newSingleThreadExecutor()
    private val runtimeExecutor = Executors.newSingleThreadExecutor()
    private var termuxRuntimeStatus = "Vérification en cours…"
    private var runtimeStartAttemptedThisSession = false

    private val documentImportRequestCode = 202
    private val dataBackupExportRequestCode = 203
    private val dataBackupImportRequestCode = 204
    private val capabilityAuditExportRequestCode = 206
    private val agentAuditExportRequestCode = 207
    private val watchtowerNotificationRequestCode = 205
    private val maxDocumentImportBytes = OrionOfficeDocumentParser.MAX_COMPRESSED_BYTES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)
        securePrefs = AndroidEncryptedOrionPreferences(java.io.File(filesDir, "data/preferences/settings.enc"))
        taskManager = OrionTaskManager(AndroidEncryptedOrionTaskStore(securePrefs))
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
        val orionApplication = application as OrionApplication
        missionJournal = orionApplication.missionJournal
        encryptedDataRepository = AndroidEncryptedOrionDataRepository(
            knowledgeJournal = java.io.File(orionDataStore.dataDirectory, "knowledge/knowledge.enc"),
            historyJournal = java.io.File(orionDataStore.dataDirectory, "conversations/history.enc"),
            legacyKnowledgeJournal = java.io.File(orionDataStore.dataDirectory, "knowledge/knowledge.tsv"),
            legacyHistoryJournal = java.io.File(orionDataStore.dataDirectory, "conversations/history.tsv")
        )
        structuredMemoryRepository = orionApplication.structuredMemoryRepository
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
        federationIdentityService = AndroidOrionFederationIdentityService(applicationContext)
        authorityManifestAnchor = federationIdentityService.authorityManifestAnchor()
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
        nativeGgufModelGateway = orionApplication.nativeGgufModelGateway
        serverModelGateway = orionApplication.serverModelGateway
        val modelRouter = orionApplication.modelRouter
        agentRuntime = orionApplication.agentRuntime
        actionConfirmationAuthority = OrionActionConfirmationAuthority()
        capabilityAuditSink = AndroidEncryptedOrionCapabilityAuditSink(securePrefs)
        val capabilityRegistry = OrionCapabilityRegistry(
            permissionChecker = capabilityPermissionChecker,
            confirmationVerifier = actionConfirmationAuthority,
            auditSink = capabilityAuditSink
        )
        capabilityRegistryForSkills = capabilityRegistry
        check(OrionStatisticsCapability.register(capabilityRegistry, statisticsEngine))
        check(OrionTaskCapabilities.register(capabilityRegistry, taskManager))
        // Expose measured Android resources through the CORE permission/capability gate.
        OrionRuntimeProfileCapability.register(capabilityRegistry) { runtimeProbe.snapshot() }
        OrionModelRouterDiagnosticsCapability.register(capabilityRegistry) { modelRouter.healthSnapshot() }
        OrionKnowledgeCapabilities.register(capabilityRegistry, encryptedDataRepository)
        OrionMemoryCapabilities.register(
            capabilityRegistry, structuredMemoryRepository, structuredMemoryRepository,
            universalCoordinator = universalMemoryCoordinator,
            personalMemoryEnabled = { securePrefs.getBoolean("personal_memory_enabled", false) }
        )
        check(OrionAndroidAutomationCapabilities.register(capabilityRegistry, this))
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
            },
            agentOrchestrator = agentRuntime.orchestrator,
            onAgentTaskQueued = { OrionAgentWorkScheduler.schedule(applicationContext) },
            onActivityEvent = { event ->
                updateActivityStatus(event.symbol, event.label, event.detail)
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
        when (intent.getStringExtra("orion_open_section")) {
            "watchtower" -> showWatchtower()
            "statistics" -> showStatistics()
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

        activityStatusView = TextView(this).apply {
            text = "⏳  EN ATTENTE  ·  ORION est prêt à recevoir une demande."
            textSize = 12f
            setTextColor(accent)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            setBackgroundColor(panel)
            contentDescription = "État de l'activité ORION"
            maxLines = 2
        }
        root.addView(activityStatusView, LinearLayout.LayoutParams(-1, -2))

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

    private fun updateActivityStatus(symbol: String, label: String, detail: String) {
        runOnUiThread {
            if (!::activityStatusView.isInitialized || isFinishing || isDestroyed) return@runOnUiThread
            activityStatusView.text = "$symbol  ${label.uppercase(Locale.FRANCE)}  ·  $detail"
            activityStatusView.contentDescription = "Activité ORION : $label. $detail"
            activityStatusView.setTextColor(
                if (symbol == "⚠️" || symbol == "✕") Color.rgb(255, 190, 90) else accent
            )
        }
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
        val orb = OrionOrbView(this)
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

        visualArea.setOnTouchListener(object : View.OnTouchListener {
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
                            return true
                        }
                        if (kotlin.math.abs(dx) < dp(12f) && kotlin.math.abs(dy) < dp(12f)) {
                            speak("ORION est disponible. En attente de vos instructions.")
                        }
                        return true
                    }
                }
                return true
            }
        })
        root.addView(visualArea, LinearLayout.LayoutParams(-1, 0, 1f))

        val talk = TextView(this).apply {
            text = "♩   Parlez à ORION"
            textSize = 20f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(58, 63, 74), Color.rgb(20, 23, 31), Color.rgb(65, 70, 82))
            ).apply {
                cornerRadius = dp(48f).toFloat()
                setStroke(dp(1f), Color.rgb(150, 165, 180))
            }
            elevation = dp(8f).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { startListening() }
        }
        root.addView(talk, LinearLayout.LayoutParams(-1, dp(76f)).apply {
            setMargins(dp(18f), dp(8f), dp(18f), dp(22f))
        })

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
        actionButton("♩", "Microphone") { startListening() }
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
        updateActivityStatus("🔍", "Vérification", "Contrôle de l’état du runtime Termux et du moteur local.")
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
            updateActivityStatus(if (snapshot.ready) "✓" else "⚠️", if (snapshot.ready) "Runtime prêt" else "Runtime limité", snapshot.detail.take(140))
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
                updateActivityStatus("⚙️", "Arrêt", "Demande d’arrêt propre des services locaux Termux.")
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
                    updateActivityStatus(if (result.isSuccess && !snapshot.bridgeReachable) "✓" else "⚠️", if (result.isSuccess && !snapshot.bridgeReachable) "Arrêt confirmé" else "Arrêt à vérifier", termuxRuntimeStatus.take(140))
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
                updateActivityStatus("⚙️", "Démarrage", "Demande de démarrage du runtime Termux.")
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
                    updateActivityStatus(if (snapshot.ready) "✓" else "⚠️", if (snapshot.ready) "Runtime prêt" else "Démarrage incomplet", snapshot.detail.take(140))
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

    private fun addMessageView(message: String): View {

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
        return row
    }

    private fun processMessage(message: String, speakResponse: Boolean = false) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return
        updateActivityStatus("🧠", "Réflexion", "Analyse de votre demande.")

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
            updateActivityStatus("💾", "Mémoire", "Enregistrement explicite demandé par l'utilisateur.")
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

        if (handleAndroidAutomationCommand(trimmed, requestConversationId, speakResponse)) return

        val pendingView = addMessageView("ORION: Je consulte mes connaissances et prépare une réponse.")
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
                val completed = reply.state == com.orion.assistant.core.OrionReplyState.MODEL_ANSWER
                finishAssistantTurn(
                    citedAnswer, pendingView, reply.speakerAgentId, requestConversationId, speakResponse,
                    activitySymbol = if (completed) "✓" else "⚠️",
                    activityLabel = if (completed) "Terminé" else "Limitation",
                    activityDetail = if (completed) "Réponse ORION finalisée." else "Réponse fournie avec une indisponibilité ou une limite du traitement."
                )
            }
        }
    }

    private fun finishAssistantTurn(
        answer: String,
        pendingView: View? = null,
        speakerAgentId: String = "orion",
        conversationId: String = activeConversationId,
        speakResponse: Boolean = false,
        activitySymbol: String = "✓",
        activityLabel: String = "Terminé",
        activityDetail: String = "Réponse ORION finalisée."
    ) {
        (pendingView?.parent as? android.view.ViewGroup)?.removeView(pendingView)
        updateActivityStatus(activitySymbol, activityLabel, activityDetail)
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
        if (page == "PARAMÈTRES") showSettings()
        if (::knowledgeGapStore.isInitialized) {
            runCatching {
                if (knowledgeGapStore.pendingRequests(limit = 1).isNotEmpty()) {
                    OrionKnowledgeAuditScheduler.enqueueImmediate(this)
                }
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

        val languageButton = makeButton(
            if (currentVoiceLanguage() == "en") "LANGUE : ENGLISH (US) — CHANGER" else "LANGUE : FRANÇAIS — CHANGER"
        )
        languageButton.setOnClickListener {
            val next = if (currentVoiceLanguage() == "fr") "en" else "fr"
            prefs.edit().putString("voice_language", next).apply()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
            showVoice()
        }
        content.addView(languageButton)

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
            "Reconnaissance vocale sur l'appareil (sans envoi audio au cloud), en français ou en anglais. Le pack de langue hors ligne doit être installé dans les services vocaux Android. La synthèse vocale utilise les voix système installées.",
        ) {
            speak("Le système vocal est prêt.")
        }
    }

    private fun currentVoiceLanguage(): String =
        prefs.getString("voice_language", "fr")?.takeIf { it == "en" } ?: "fr"

    private fun showReminders() {
        page = "RAPPELS"
        createBase("RAPPELS")
        addTitle("RAPPELS LOCAUX")
        content.addView(makeButton("＋ CRÉER UN RAPPEL").apply {
            setOnClickListener { showCreateReminderDialog() }
        })

        val notifications = getSystemService(android.app.NotificationManager::class.java)
        if (!notifications.areNotificationsEnabled()) {
            addCard(
                "NOTIFICATIONS DÉSACTIVÉES",
                "Les rappels seront planifiés, mais Android masque leurs notifications tant que l'autorisation n'est pas activée."
            ) {
                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                })
            }
        }

        val reminders = runCatching { OrionReminderScheduler(this).pending() }.getOrElse {
            addCard("STOCKAGE INDISPONIBLE", "Le journal chiffré des rappels n'a pas pu être lu.") {}
            emptyList()
        }
        if (reminders.isEmpty()) {
            addCard("AUCUN RAPPEL", "Les rappels ponctuels que tu programmes apparaîtront ici.") {}
        } else {
            val formatter = java.text.DateFormat.getDateTimeInstance()
            reminders.forEach { reminder ->
                addCard(
                    reminder.title,
                    "Échéance : ${formatter.format(java.util.Date(reminder.triggerAtEpochMillis))}\nID : ${reminder.id}"
                ) {
                    AlertDialog.Builder(this)
                        .setTitle("Annuler ce rappel ?")
                        .setMessage(reminder.title)
                        .setNegativeButton("Conserver", null)
                        .setPositiveButton("Annuler le rappel") { _, _ ->
                            val cancelled = runCatching { OrionReminderScheduler(this).cancel(reminder.id) }.getOrDefault(false)
                            Toast.makeText(
                                this,
                                if (cancelled) "Rappel annulé." else "Rappel introuvable ou stockage indisponible.",
                                Toast.LENGTH_LONG
                            ).show()
                            showReminders()
                        }
                        .show()
                }
            }
        }
    }

    private fun showCreateReminderDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 0)
        }
        val title = EditText(this).apply {
            hint = "Que faut-il te rappeler ?"
            maxLines = 3
        }
        val delay = EditText(this).apply {
            hint = "Délai en minutes (1 à 525600)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText("10")
        }
        form.addView(title)
        form.addView(delay)
        AlertDialog.Builder(this)
            .setTitle("Nouveau rappel")
            .setView(form)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Programmer") { _, _ ->
                val minutes = delay.text.toString().toLongOrNull()
                if (title.text.toString().trim().isEmpty() || minutes == null || minutes !in 1L..525_600L) {
                    Toast.makeText(this, "Indique un titre et un délai valide.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                updateActivityStatus("⏰", "Programmation", "Création du rappel local « ${title.text.toString().take(70)} ».")
                val result = runCatching {
                    OrionReminderScheduler(this).schedule(title.text.toString(), minutes)
                }
                updateActivityStatus(if (result.isSuccess) "✓" else "⚠️", if (result.isSuccess) "Rappel programmé" else "Rappel refusé", result.exceptionOrNull()?.message?.take(120) ?: "Rappel local enregistré.")
                result.onSuccess {
                    Toast.makeText(this, "Rappel programmé.", Toast.LENGTH_LONG).show()
                    showReminders()
                }.onFailure {
                    AlertDialog.Builder(this)
                        .setMessage("Impossible de programmer le rappel : ${it.message ?: it.javaClass.simpleName}")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
            .show()
    }

    private fun startListening() {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            updateVoiceStatus("RECONNAISSANCE HORS LIGNE INDISPONIBLE — ANDROID 12+ ET PACK VOCAL REQUIS")
            Toast.makeText(
                this,
                "La reconnaissance hors ligne nécessite Android 12+ et un pack vocal installé.",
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

            speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)

            speechRecognizer?.setRecognitionListener(
                object : RecognitionListener {

                    override fun onReadyForSpeech(params: Bundle?) {
                        updateVoiceStatus("ÉCOUTE EN COURS")
                        updateActivityStatus("🎙️", "Écoute", "Reconnaissance vocale sur l'appareil en cours.")
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {}

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        updateVoiceStatus("ANALYSE")
                        updateActivityStatus("🧠", "Analyse vocale", "Traitement de la transcription reçue.")
                    }

                    override fun onError(error: Int) {
                        updateActivityStatus("⚠️", "Voix", "La reconnaissance vocale a signalé une erreur.")
                        val status = when (error) {
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                                "PACK ${if (currentVoiceLanguage() == "fr") "FRANÇAIS" else "ANGLAIS"} HORS LIGNE INDISPONIBLE"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "AUTORISATION MICROPHONE REQUISE"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "MOTEUR VOCAL OCCUPÉ"
                            SpeechRecognizer.ERROR_NO_MATCH -> "AUCUNE PAROLE RECONNUE"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "AUCUNE PAROLE DÉTECTÉE"
                            else -> "ERREUR VOCALE ($error)"
                        }
                        updateVoiceStatus(status)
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (currentVoiceLanguage() == "fr") "fr-FR" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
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
                when {
                    status.contains("ÉCOUTE", ignoreCase = true) ->
                        updateActivityStatus("🎙️", "Écoute", "Reconnaissance vocale active.")
                    status.contains("ANALYSE", ignoreCase = true) ->
                        updateActivityStatus("🧠", "Analyse vocale", "Traitement de la transcription.")
                    status.contains("INDISPONIBLE", ignoreCase = true) || status.contains("ERREUR", ignoreCase = true) ->
                        updateActivityStatus("⚠️", "Voix", status)
                    status.contains("EN ATTENTE", ignoreCase = true) ->
                        updateActivityStatus("⏳", "En attente", "Aucune opération vocale en cours.")
                }
            }
        }
    }

    private fun speak(message: String, speakerAgentId: String = "orion") {

        updateActivityStatus("🔊", "Parole", "Préparation de la lecture vocale de la réponse.")
        if (tts?.isSpeaking == true) {
            tts?.stop()
        }
        voicePersonaRouter?.setLanguage(currentVoiceLanguage())
        voicePersonaRouter?.apply(speakerAgentId)

        val speechResult = tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "ORION_SPEECH"
        )
        if (speechResult == TextToSpeech.ERROR) {
            updateActivityStatus("⚠️", "Synthèse vocale", "Le moteur vocal Android n'a pas accepté la lecture.")
        }
    }

    override fun onInit(status: Int) {

        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.FRANCE
            voicePersonaRouter = tts?.let(::OrionAndroidVoicePersonaRouter)
            voicePersonaRouter?.setLanguage(currentVoiceLanguage())
            voicePersonaRouter?.apply("orion")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == "ORION_SPEECH") {
                        updateActivityStatus("🔊", "Parole", "ORION prononce sa réponse.")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "ORION_SPEECH") {
                        updateActivityStatus("✓", "Parole terminée", "Lecture vocale achevée.")
                    }
                }

                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == "ORION_SPEECH") {
                        updateActivityStatus("⚠️", "Synthèse vocale", "La lecture vocale n'a pas abouti.")
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    onError(utteranceId)
                }
            })
        }
    }

    // ------------------------------------------------
    // MODULES
    // ------------------------------------------------

    private fun showTasks() {
        page = "TÂCHES"
        createBase("TÂCHES PERSONNELLES")
        addTitle("GESTION LOCALE DES TÂCHES")

        val stats = taskManager.stats()
        addCard(
            "SYNTHÈSE",
            "Total : ${stats.total}\nEn attente : ${stats.pending}\nEn cours : ${stats.inProgress}\nTerminées : ${stats.completed}\nEn retard : ${stats.overdue}"
        ) {}

        content.addView(makeButton("＋ CRÉER UNE TÂCHE").apply {
            setOnClickListener { showCreateTaskDialog() }
        })

        val activeReminderIds = runCatching {
            OrionReminderScheduler(this).pending().map { it.id }.toSet()
        }.getOrDefault(emptySet())
        val tasks = taskManager.listTasks(limit = 100)
        if (tasks.isEmpty()) {
            addCard("AUCUNE TÂCHE", "Les tâches personnelles créées apparaîtront ici. Leur stockage est chiffré.") {}
            return
        }

        tasks.forEach { task ->
            val due = task.dueAtMillis?.let {
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
            } ?: "Aucune échéance"
            val reminder = task.reminderId?.takeIf { it in activeReminderIds }
                ?.let { "Rappel Android actif (#$it)" } ?: "Aucun rappel actif"
            addCard(
                task.title,
                "État : ${task.state}\nPriorité : ${task.priority}\nÉchéance : $due\n$reminder" +
                    if (task.description.isBlank()) "" else "\n\n${task.description.take(500)}"
            ) {
                if (task.state != com.orion.assistant.core.OrionTaskState.COMPLETED &&
                    task.state != com.orion.assistant.core.OrionTaskState.CANCELLED
                ) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(task.title)
                        .setMessage("Marquer cette tâche comme terminée ?")
                        .setNegativeButton("Garder") { _, _ -> }
                        .setPositiveButton("Terminer") { _, _ ->
                            confirmAutomationCapability(
                                capabilityId = "tasks.complete",
                                arguments = mapOf("id" to task.id),
                                summary = "Terminer la tâche « ${task.title.take(100)} ».",
                                onCompleted = { result ->
                                    if (result.status == com.orion.assistant.core.OrionCapabilityStatus.SUCCESS) {
                                        task.reminderId?.let { reminderId ->
                                            runCatching { OrionReminderScheduler(this@MainActivity).cancel(reminderId) }
                                        }
                                    }
                                    showTasks()
                                }
                            )
                        }
                        .show()
                }
            }
        }
    }

    private fun showCreateTaskDialog() {
        val titleInput = EditText(this).apply {
            hint = "Titre de la tâche"
            maxLines = 2
        }
        val descriptionInput = EditText(this).apply {
            hint = "Description (facultative)"
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP
        }
        val dueDelayInput = EditText(this).apply {
            hint = "Échéance dans X minutes (facultatif)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        val reminderDelayInput = EditText(this).apply {
            hint = "Rappel dans X minutes (facultatif)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
            addView(titleInput)
            addView(descriptionInput)
            addView(dueDelayInput)
            addView(reminderDelayInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Nouvelle tâche")
            .setView(form)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val title = titleInput.text.toString().trim()
                val description = descriptionInput.text.toString().trim()
                val dueDelayMinutes = dueDelayInput.text.toString().trim().takeIf { it.isNotEmpty() }?.toLongOrNull()
                val reminderDelayMinutes = reminderDelayInput.text.toString().trim().takeIf { it.isNotEmpty() }?.toLongOrNull()
                if (title.isBlank() || title.length > 180 || description.length > 4_000 ||
                    (dueDelayInput.text.isNotBlank() && (dueDelayMinutes == null || dueDelayMinutes !in 1L..525_600L)) ||
                    (reminderDelayInput.text.isNotBlank() &&
                        (reminderDelayMinutes == null || reminderDelayMinutes !in 1L..525_600L ||
                            dueDelayMinutes == null || reminderDelayMinutes >= dueDelayMinutes))
                ) {
                    Toast.makeText(this, "Titre, échéance ou rappel invalide. Un rappel doit précéder l'échéance.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val arguments = mutableMapOf("title" to title, "description" to description)
                dueDelayMinutes?.let {
                    arguments["dueAtMillis"] = (System.currentTimeMillis() + it * 60_000L).toString()
                }
                reminderDelayMinutes?.let {
                    // Bind the reminder choice to the same one-time user approval as task creation.
                    arguments["reminderDelayMinutes"] = it.toString()
                }
                confirmAutomationCapability(
                    capabilityId = "tasks.create",
                    arguments = arguments,
                    summary = "Créer la tâche « ${title.take(100)} » dans le stockage chiffré ORION." +
                        (dueDelayMinutes?.let { "\nÉchéance dans $it minute(s)." } ?: "") +
                        (reminderDelayMinutes?.let { "\nProgrammer un rappel local dans $it minute(s)." } ?: ""),
                    onCompleted = { capabilityResult ->
                        if (capabilityResult.status == com.orion.assistant.core.OrionCapabilityStatus.SUCCESS &&
                            reminderDelayMinutes != null
                        ) {
                            val taskId = capabilityResult.data["taskId"]
                            if (taskId != null) {
                                val scheduled = runCatching {
                                    OrionReminderScheduler(this@MainActivity).schedule("Tâche : $title", reminderDelayMinutes)
                                }
                                scheduled.onSuccess { reminder ->
                                    val linked = orionCore.executeCapability(
                                        OrionCapabilityRequest(
                                            capabilityId = "tasks.attach_reminder",
                                            arguments = mapOf(
                                                "id" to taskId,
                                                "reminderId" to reminder.id.toString()
                                            )
                                        )
                                    )
                                    if (linked.status != com.orion.assistant.core.OrionCapabilityStatus.SUCCESS) {
                                        runCatching { OrionReminderScheduler(this@MainActivity).cancel(reminder.id) }
                                        Toast.makeText(this@MainActivity, "Tâche créée, mais le rappel n'a pas pu être associé via CORE.", Toast.LENGTH_LONG).show()
                                    }
                                }.onFailure {
                                    Toast.makeText(this@MainActivity, "Tâche créée, mais le rappel n'a pas pu être programmé : ${it.message ?: "erreur inconnue"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        showTasks()
                    }
                )
            }
            .show()
    }

    private fun showStatistics() {
        page = "STATISTIQUES"
        createBase("STATISTIQUES")
        addTitle("ANALYSE QUANTITATIVE LOCALE")
        val valuesInput = EditText(this).apply {
            hint = "Valeurs séparées par des espaces, virgules ou points-virgules"
            minLines = 2
            maxLines = 4
            setTextColor(textColor())
            setHintTextColor(Color.LTGRAY)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
        }
        content.addView(valuesInput)
        val resultView = TextView(this).apply {
            text = "Les résultats apparaîtront ici."
            textSize = 14f
            setTextColor(textColor())
            setPadding(dp(12f), dp(16f), dp(12f), dp(16f))
        }
        content.addView(resultView)
        content.addView(makeButton("CALCULER").apply {
            setOnClickListener {
                val values = statisticsEngine.parseValues(valuesInput.text.toString())
                if (values == null) {
                    resultView.text = "Format invalide ou données hors limites."
                    return@setOnClickListener
                }
                val stats = statisticsEngine.compute(values)
                if (stats == null) {
                    resultView.text = "Aucune donnée exploitable."
                    return@setOnClickListener
                }
                resultView.text = buildString {
                    append("N = ").append(stats.count).append("\n")
                    append("Somme : ").append(stats.sum.toPlainString()).append("\n")
                    append("Moyenne : ").append(stats.mean.toPlainString()).append("\n")
                    append("Médiane : ").append(stats.median.toPlainString()).append("\n")
                    append("Minimum : ").append(stats.min.toPlainString()).append("\n")
                    append("Maximum : ").append(stats.max.toPlainString()).append("\n")
                    append("Étendue : ").append(stats.range.toPlainString()).append("\n")
                    append("Variance (population) : ").append(stats.variance.toPlainString()).append("\n")
                    append("Écart-type : ").append(stats.standardDeviation.toPlainString()).append("\n")
                    append("Q1 : ").append(stats.q1.toPlainString()).append("\n")
                    append("Q3 : ").append(stats.q3.toPlainString())
                }
            }
        })
    }

    private fun showModules() {

        page = "MODULES"
        createBase("MODULES")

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
            "🗂 TÂCHES PERSONNELLES",
            "Créer, consulter et terminer des tâches via les capacités protégées du CORE.",
        ) {
            showTasks()
        }

        addCard(
            "📊 STATISTIQUES",
            "Calculs descriptifs locaux : moyenne, médiane, variance, écart-type et quartiles.",
        ) {
            showStatistics()
        }

        addCard(
            "🌐 RECHERCHE",
            "SESHAT interroge d'abord DATA local, puis les fournisseurs connectés : Wikipédia FR, DuckDuckGo Instant Answers et Bing RSS.",
        ) {
            showModuleInfo("Recherche", "SESHAT recherche d'abord dans les connaissances locales chiffrées, puis interroge les fournisseurs connectés (Wikipédia FR, DuckDuckGo Instant Answers et Bing RSS). Les résultats en ligne doivent conserver une source HTTPS.")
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
        summary: String,
        onCompleted: ((com.orion.assistant.core.OrionCapabilityResult) -> Unit)? = null
    ) {
        val details = arguments["content"]?.take(500)?.let { "\n\nContenu :\n$it" }.orEmpty()
        AlertDialog.Builder(this)
            .setTitle("Confirmation requise")
            .setMessage(summary + details + "\n\nCette autorisation sera valable une seule fois pour cette action exacte.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Confirmer") { _, _ ->
                val token = actionConfirmationAuthority.issueAfterUserApproval(capabilityId, arguments)
                val result = executeAutomationCapability(capabilityId, arguments, token)
                onCompleted?.invoke(result)
            }
            .show()
    }

    private fun executeAutomationCapability(
        capabilityId: String,
        arguments: Map<String, String>,
        confirmationToken: String? = null
    ): com.orion.assistant.core.OrionCapabilityResult {
        val result = orionCore.executeCapability(
            OrionCapabilityRequest(
                capabilityId = capabilityId,
                arguments = arguments,
                confirmationToken = confirmationToken
            )
        )
        val details = result.data.entries
            .filterNot { it.key == "status" || it.key == "message" }
            .take(5)
            .joinToString("\n") { "${it.key} : ${it.value.take(300)}" }
        val baseMessage = capabilityResultMessage(result)
        val message = if (details.isBlank()) baseMessage else baseMessage + "\n" + details
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        return result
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
            updateActivityStatus("🧠", "Orchestration", "CORE prépare le plan et coordonne les tâches autorisées.")
            responseExecutor.execute {
                val result = runCatching { orionCore.orchestrateRequest(request) }
                updateActivityStatus(if (result.getOrNull()?.success == true) "✓" else "⚠️", if (result.getOrNull()?.success == true) "Mission terminée" else "Mission incomplète", result.getOrNull()?.errorCode ?: result.exceptionOrNull()?.message?.take(120) ?: "Le CORE a terminé l’orchestration.")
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
            capabilityAuditExportRequestCode -> writeCapabilityAuditExport(uri)
            agentAuditExportRequestCode -> writeAgentTaskAuditExport(uri)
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

    private fun showAutomaticPortableBackups() {
        val scheduler = com.orion.assistant.core.PortableDataBackupWorkScheduler.get(this)
        val current = scheduler.currentSchedule()
        val state = scheduler.currentState()
        val status = buildString {
            append(if (current?.enabled == true) "Sauvegarde automatique : ACTIVÉE" else "Sauvegarde automatique : désactivée")
            append("\nDernière réussite : ")
            append(state.lastSuccessEpochMillis?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "aucune")
            append("\nÉchecs consécutifs : ")
            append(state.consecutiveFailures)
            append("\nDernier résultat : ")
            append(state.lastResultCode ?: "aucun")
        }
        AlertDialog.Builder(this)
            .setTitle("Sauvegardes automatiques ORION")
            .setMessage(status + "\n\nActiver un snapshot quotidien à 03:00 (heure locale), uniquement sur réseau non mesuré, avec vérification des ressources avant chaque exécution ?")
            .setPositiveButton(if (current?.enabled == true) "Actualiser le planning" else "Activer") { _, _ ->
                updateActivityStatus("⏰", "Planification", "Configuration de la sauvegarde automatique quotidienne.")
                runtimeExecutor.execute {
                    val now = System.currentTimeMillis()
                    val schedule = com.orion.assistant.core.PortableDataBackupSchedule(
                        enabled = true,
                        cadence = com.orion.assistant.core.PortableDataBackupCadence.DAILY,
                        createdAtEpochMillis = now,
                        localTime = "03:00",
                        zoneId = java.time.ZoneId.systemDefault().id,
                        wifiOnly = true,
                        chargingOnly = false,
                        minimumBatteryPercent = 25,
                        pauseWhenLowMemory = true,
                        maximumThermalSeverity = 2
                    )
                    val result = runCatching { scheduler.configure(schedule) }.getOrDefault(false)
                    updateActivityStatus(if (result) "✓" else "⚠️", if (result) "Sauvegarde planifiée" else "Planification refusée", if (result) "Snapshot quotidien à 03:00, selon les contraintes locales." else "Le planning n’a pas été enregistré.")
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            AlertDialog.Builder(this)
                                .setMessage(if (result) "Planning quotidien activé. WorkManager le conservera après fermeture de l'application et redémarrage du téléphone. Aucun transfert réseau de vos données n'est effectué." else "Impossible d'enregistrer le planning automatique.")
                                .setPositiveButton("OK", null).show()
                        }
                    }
                }
            }
            .setNeutralButton("Sauvegarder maintenant") { _, _ ->
                updateActivityStatus("💾", "Sauvegarde", "Demande de snapshot local immédiat.")
                val queued = scheduler.requestBackupNow()
                updateActivityStatus(if (queued) "✓" else "⚠️", if (queued) "Sauvegarde en file" else "Sauvegarde refusée", if (queued) "Les contrôles d’intégrité et de ressources seront exécutés." else "Impossible de mettre la sauvegarde en file.")
                AlertDialog.Builder(this)
                    .setMessage(if (queued) "Une sauvegarde locale a été mise en file. Les contrôles d'intégrité, d'espace et de ressources seront appliqués avant capture." else "Impossible de mettre la sauvegarde en file.")
                    .setPositiveButton("OK", null).show()
            }
            .setNegativeButton(if (current?.enabled == true) "Désactiver" else "Fermer") { _, _ ->
                if (current?.enabled == true) {
                    updateActivityStatus("⚙️", "Désactivation", "Arrêt du planning automatique, sans supprimer les snapshots existants.")
                    runtimeExecutor.execute {
                        val disabled = runCatching { scheduler.disable() }.getOrDefault(false)
                        updateActivityStatus(if (disabled) "✓" else "⚠️", if (disabled) "Planning désactivé" else "Désactivation refusée", if (disabled) "Les snapshots existants sont conservés." else "Le planning reste inchangé.")
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                AlertDialog.Builder(this)
                                    .setMessage(if (disabled) "Sauvegardes automatiques désactivées. Les snapshots existants sont conservés." else "Impossible de désactiver le planning.")
                                    .setPositiveButton("OK", null).show()
                            }
                        }
                    }
                }
            }
            .show()
    }

    private fun createPortableDataSnapshot() {
        AlertDialog.Builder(this)
            .setTitle("Créer un snapshot local ?")
            .setMessage(
                "ORION va créer un point de restauration incrémental du dossier privé data/. " +
                    "Les snapshots restent dans le stockage privé de l'application. " +
                    "Cette opération ne remplace pas l'export chiffré ORION DATA."
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Créer") { _, _ ->
                updateActivityStatus("💾", "Snapshot", "Création d’un point de restauration local incrémental.")
                runtimeExecutor.execute {
                    val outcome = runCatching {
                        com.orion.assistant.core.PortableDataSnapshotStore(filesDir.toPath())
                            .createSnapshot(System.currentTimeMillis())
                    }
                    val snapshotResult = outcome.getOrNull()
                    updateActivityStatus(
                        if (snapshotResult?.created == true) "✓" else "⚠️",
                        if (snapshotResult?.created == true) "Snapshot créé" else "Snapshot non créé",
                        snapshotResult?.detail?.take(140) ?: outcome.exceptionOrNull()?.message?.take(140) ?: "Résultat de création indisponible."
                    )
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            val message = outcome.fold(
                                { result ->
                                    if (result.created) {
                                        "Snapshot créé et publié. ID : ${result.manifest?.snapshotId ?: "inconnu"}\n" +
                                            "Objets créés : ${result.objectCountCreated} • Réutilisés : ${result.objectCountReused}"
                                    } else {
                                        "Snapshot non créé : ${result.status}\n${result.detail}"
                                    }
                                },
                                { "Création impossible : ${it.message ?: it.javaClass.simpleName}" }
                            )
                            AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun verifyPortableDataSnapshots() {
        updateActivityStatus("🔐", "Vérification", "Contrôle d’intégrité des snapshots locaux.")
        runtimeExecutor.execute {
            val outcome = runCatching {
                val store = com.orion.assistant.core.PortableDataSnapshotStore(filesDir.toPath())
                val recent = store.listSnapshots()?.takeLast(5).orEmpty()
                recent.map { snapshot ->
                    val valid = store.verifySnapshot(snapshot.snapshotId)
                    "${snapshot.snapshotId} — ${if (valid) "INTÉGRITÉ OK" else "ÉCHEC D'INTÉGRITÉ"}"
                }
            }
            val verificationRows = outcome.getOrNull()
            val verificationPassed = outcome.isSuccess && !verificationRows.isNullOrEmpty() && verificationRows.all { it.contains("INTÉGRITÉ OK") }
            updateActivityStatus(
                if (verificationPassed) "✓" else "⚠️",
                if (verificationPassed) "Intégrité vérifiée" else "Vérification limitée",
                verificationRows?.joinToString(" ; ")?.take(140) ?: outcome.exceptionOrNull()?.message?.take(140) ?: "Aucun snapshot à vérifier."
            )
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    val message = outcome.fold(
                        { rows -> if (rows.isEmpty()) "Aucun snapshot local enregistré." else rows.joinToString("\n") },
                        { "Vérification impossible : ${it.message ?: it.javaClass.simpleName}" }
                    )
                    AlertDialog.Builder(this)
                        .setTitle("Vérification des snapshots")
                        .setMessage(message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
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
                updateActivityStatus(if (exporting) "🔐" else "📦", if (exporting) "Chiffrement" else "Restauration", if (exporting) "Création d’une sauvegarde ORION DATA chiffrée." else "Contrôle et restauration de la sauvegarde ORION DATA.")
                responseExecutor.execute {
                    var dataRestored = false
                    val result = runCatching {
                        orionCore.executeHeavyTask("data.backup.restore") {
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
                        }
                    }.getOrElse { "Échec de la sauvegarde/restauration : ${it.message ?: "erreur inconnue"}" }
                        .also { passphrase.fill(0.toChar()) }
                    updateActivityStatus(if (result.startsWith("Sauvegarde ORION DATA chiffrée créée") || result.startsWith("Restauration terminée")) "✓" else "⚠️", if (result.startsWith("Sauvegarde ORION DATA chiffrée créée")) "Sauvegarde chiffrée" else if (result.startsWith("Restauration terminée")) "Restauration terminée" else "Opération limitée", result.take(140))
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
        updateActivityStatus("📄", "Importation", "Lecture et extraction du document « ${documentName.take(60)} ».")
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
                // Prefer the authenticated Termux parser when its compatible API is available.
                // Any outage, unsupported format or incomplete response falls back to the APK parser.
                val serverText = orionCore.executeHeavyTask("document.server.parse") {
                    serverModelGateway.parseDocument(documentName, mimeType, bytes)
                }
                val text = serverText ?: orionCore.executeHeavyTask("document.extract.local") {
                    when (extension) {
                        "docx", "xlsx", "pptx" ->
                            OrionOfficeDocumentParser.extract(bytes, extension)
                        "pdf" -> documentOcr.extractPdf(bytes)
                        "jpg", "jpeg", "png", "webp" -> documentOcr.extractImageText(bytes)
                        else -> com.orion.assistant.core.OrionTextDocumentPolicy.decode(bytes)
                    }
                }
                val importSource = if (serverText != null) {
                    "document-termux-server-import"
                } else {
                    "document-local-import"
                }
                val saved = encryptedDataRepository.save(
                    OrionKnowledgeItem(
                        title = documentName.take(180),
                        content = text,
                        source = "$importSource:$extension"
                    )
                )
                if (!saved) throw IllegalStateException("Document déjà présent ou impossible à enregistrer.")
                "Document enregistré dans la base de connaissances ORION."
            }.getOrElse { failure ->
                failure.message ?: "Échec de l'importation du document."
            }
            updateActivityStatus(if (result.startsWith("Document enregistré")) "✓" else "⚠️", if (result.startsWith("Document enregistré")) "Document archivé" else "Import limité", result.take(140))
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
        createBase("INTELLIGENCE")

        addTitle("ÉTAT DU MOTEUR")

        addCard(
            "PASSERELLE QWEN / TERMUX",
            "Connecteur local configuré sur localhost:8080. Le modèle doit être démarré dans Termux ; sa disponibilité est vérifiée lors des requêtes.",
        ) {}

        addCard(
            "TRAITEMENT LOCAL",
            "Le CORE consulte la mémoire et les connaissances locales avant la recherche distante et la génération par modèle.",
        ) {}

        addCard(
            "MÉMOIRE",
            "Historique conversationnel enregistré localement.",
        ) {
            showMemory()
        }

        addCard(
            "PROCHAINE ÉTAPE",
            "Intégration d'un modèle compatible avec les ressources du téléphone.",
        ) {}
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

        updateActivityStatus("📚", "Consultation mémoire", "Lecture des mémoires privées et de la bibliothèque locale.")
        page = "MÉMOIRE"
        createBase("MÉMOIRE")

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

        addTitle("SUPERVISION DES AGENTS IA")
        content.addView(makeButton("LANCER UNE MISSION COMPLEXE").apply {
            setOnClickListener { showNewAgentMissionDialog() }
        })
        val agentTasks = agentRuntime.taskStore.snapshot()
        val archivedAgentTasks = agentRuntime.taskStore.archivedSnapshot(40)
        val qaReviewsByTask = agentTasks
            .filter { it.teamId == "qa-01" && it.parentTaskId != null }
            .mapNotNull { qaTask ->
                val verdict = com.orion.assistant.core.OrionQaVerdictProtocol.parse(qaTask.output)
                verdict?.let { qaTask.parentTaskId!! to it }
            }.toMap()
        val taskIdsWithChildren = agentTasks.mapNotNull { it.parentTaskId }.toSet()
        val agentCounts = agentTasks.groupingBy { it.status }.eachCount()
        addCard(
            "FILE D'EXÉCUTION — ${agentTasks.size} tâche(s)",
            "En attente : ${agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.QUEUED] ?: 0} • " +
                "En cours : ${agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.RUNNING] ?: 0} • " +
                "Enfants : ${agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.WAITING_CHILDREN] ?: 0} • " +
                "Terminées : ${agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.COMPLETED] ?: 0} • " +
                "Suspendues : ${agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.SUSPENDED] ?: 0} • " +
                "Échecs : ${(agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.FAILED] ?: 0) + (agentCounts[com.orion.assistant.core.OrionAgentTaskStatus.BLOCKED] ?: 0)}"
        ) {}
        content.addView(makeButton("ACTUALISER LA SUPERVISION").apply {
            setOnClickListener { showMemory() }
        })
        content.addView(makeButton("EXPORTER L'HISTORIQUE DES AGENTS (JSON)").apply {
            setOnClickListener { launchAgentTaskAuditExport() }
        })
        content.addView(makeButton("ARCHIVER LES MISSIONS TERMINÉES DE PLUS DE 30 JOURS").apply {
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Archiver les anciennes missions ?")
                    .setMessage("Les arbres de missions entièrement terminés depuis au moins 30 jours seront déplacés vers un second journal chiffré. Aucun prompt ni livrable ne sera supprimé. Les missions encore actives ou incomplètes resteront dans la file.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Archiver") { _, _ ->
                        runtimeExecutor.execute {
                            val cutoff = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1_000L
                            val count = agentRuntime.taskStore.archiveTerminalMissions(cutoff, maxMissions = 20)
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        if (count > 0) "$count mission(s) archivée(s) dans le journal chiffré."
                                        else "Aucune mission complète éligible à l'archivage.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    showMemory()
                                }
                            }
                        }
                    }
                    .show()
            }
        })
        if (agentTasks.isEmpty()) {
            addCard("AUCUNE TÂCHE D'AGENT", "Aucune mission n'est actuellement enregistrée dans le journal chiffré des agents.") {}
        } else {
            agentTasks.asReversed().take(40).forEach { task ->
                val state = task.status.name.replace('_', ' ')
                val details = buildString {
                    append("Équipe : ").append(task.teamId).append(" • Agent : ").append(task.agentId)
                    append("\nTentatives : ").append(task.attempt)
                    append(" • Mise à jour : ").append(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(task.updatedAtEpochMillis)))
                    task.parentTaskId?.let { append("\nMission parente : ").append(it) }
                    if (task.transitions.isNotEmpty()) {
                        append("\n\nHISTORIQUE DES TRANSITIONS (")
                            .append(task.transitions.size).append("/32)")
                        task.transitions.takeLast(8).forEach { event ->
                            append("\n• ")
                                .append(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.atEpochMillis)))
                                .append(" — ")
                                .append(event.fromStatus?.name ?: "CRÉATION")
                                .append(" → ")
                                .append(event.toStatus.name)
                                .append(" [").append(event.reasonCode).append("]")
                        }
                    }
                    qaReviewsByTask[task.id]?.let { review ->
                        append("\nRevue QA-01 : ").append(review.verdict.name)
                        review.findings.forEach { append("\n• ").append(it) }
                    }
                    task.errorCode?.let { append("\nErreur : ").append(it) }
                    task.output?.takeIf { it.isNotBlank() }?.let {
                        append("\n\nLivrable :\n").append(it.take(1_200))
                    }
                }
                addCard("$state — ${task.title}", details) {}
                if (task.status == com.orion.assistant.core.OrionAgentTaskStatus.SUSPENDED) {
                    content.addView(makeButton("REPRENDRE AVEC INSTRUCTIONS RÉVISÉES").apply {
                        setOnClickListener { showSuspendedAgentTaskResumeDialog(task) }
                    })
                }
                if (task.status == com.orion.assistant.core.OrionAgentTaskStatus.FAILED &&
                    task.id !in taskIdsWithChildren && task.errorCode != "child_task_failed"
                ) {
                    content.addView(makeButton("RÉESSAYER CETTE TÂCHE").apply {
                        setOnClickListener { showFailedAgentTaskRetryDialog(task) }
                    })
                }
                if (task.status == com.orion.assistant.core.OrionAgentTaskStatus.BLOCKED &&
                    task.errorCode in setOf("authorization_denied", "delegation_unavailable") &&
                    task.id !in taskIdsWithChildren
                ) {
                    content.addView(makeButton("RÉÉVALUER L'AUTORISATION").apply {
                        setOnClickListener { showBlockedAgentTaskRecheckDialog(task) }
                    })
                }
            }
            if (agentTasks.size > 40) {
                addCard("AFFICHAGE LIMITÉ", "40 tâches récentes affichées sur ${agentTasks.size}. Le journal chiffré conserve la source complète.") {}
            }
        }
        if (agentTasks.any { it.status == com.orion.assistant.core.OrionAgentTaskStatus.QUEUED }) {
            content.addView(makeButton("RELANCER LA FILE DES AGENTS").apply {
                setOnClickListener {
                    OrionAgentWorkScheduler.schedule(applicationContext)
                    Toast.makeText(this@MainActivity, "Réveil de la file demandé à WorkManager.", Toast.LENGTH_SHORT).show()
                }
            })
        }

        addTitle("ARCHIVES DES MISSIONS")
        if (archivedAgentTasks.isEmpty()) {
            addCard("AUCUNE MISSION ARCHIVÉE", "Les missions archivées restent conservées dans un second journal chiffré.") {}
        } else {
            archivedAgentTasks.asReversed().take(20).forEach { archived ->
                addCard(
                    "ARCHIVÉE — ${archived.status.name} — ${archived.id}",
                    "Équipe : ${archived.teamId} • Agent : ${archived.agentId}\n" +
                        "Transitions conservées : ${archived.transitions.size}/32 • " +
                        "Mise à jour : ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(archived.updatedAtEpochMillis))}"
                ) {}
            }
            if (archivedAgentTasks.size >= 40) {
                addCard("ARCHIVES LIMITÉES", "40 entrées récentes affichées. L'export JSON contient jusqu'à 512 entrées archivées.") {}
            }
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

    private fun launchAgentTaskAuditExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "orion-agent-task-history.json")
        }
        startActivityForResult(intent, agentAuditExportRequestCode)
    }

    private fun writeAgentTaskAuditExport(uri: Uri) {
        updateActivityStatus("📤", "Export", "Préparation de l’export de l’historique des tâches et de son empreinte SHA-256.")
        val activeTasks = agentRuntime.taskStore.snapshot()
        val archivedTasks = agentRuntime.taskStore.archivedSnapshot(512)
        val tasks = activeTasks.map { it to false } + archivedTasks.map { it to true }
        val root = org.json.JSONObject()
            .put("format", "ORION_AGENT_TASK_AUDIT_V2")
            .put("exportedAtEpochMillis", System.currentTimeMillis())
            .put("taskCount", tasks.size)
            .put("activeTaskCount", activeTasks.size)
            .put("archivedTaskCount", archivedTasks.size)
        val entries = JSONArray()
        tasks.sortedBy { it.first.createdAtEpochMillis }.forEach { (task, archived) ->
            val transitions = JSONArray()
            task.transitions.forEach { event ->
                transitions.put(
                    org.json.JSONObject()
                        .put("fromStatus", event.fromStatus?.name ?: org.json.JSONObject.NULL)
                        .put("toStatus", event.toStatus.name)
                        .put("atEpochMillis", event.atEpochMillis)
                        .put("reasonCode", event.reasonCode)
                )
            }
            entries.put(
                org.json.JSONObject()
                    .put("id", task.id)
                    .put("teamId", task.teamId)
                    .put("agentId", task.agentId)
                    .put("status", task.status.name)
                    .put("attempt", task.attempt)
                    .put("createdAtEpochMillis", task.createdAtEpochMillis)
                    .put("updatedAtEpochMillis", task.updatedAtEpochMillis)
                    .put("parentTaskId", task.parentTaskId ?: org.json.JSONObject.NULL)
                    .put("errorCode", task.errorCode ?: org.json.JSONObject.NULL)
                    .put("archived", archived)
                    .put("transitions", transitions)
            )
        }
        root.put("tasks", entries)
        val bytes = (root.toString(2) + "\n").toByteArray(Charsets.UTF_8)
        val result = runCatching {
            contentResolver.openOutputStream(uri, "w")?.use { output ->
                output.write(bytes)
                output.flush()
            } ?: throw IllegalStateException("destination_unavailable")
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(bytes).joinToString("") { "%02x".format(it) }
        }
        updateActivityStatus(if (result.isSuccess) "✓" else "⚠️", if (result.isSuccess) "Export terminé" else "Export échoué", result.getOrNull()?.let { "Empreinte SHA-256 : $it" } ?: "Le journal source est conservé.")
        result.onSuccess { checksum ->
            Toast.makeText(
                this,
                "Historique exporté (${activeTasks.size} actives, ${archivedTasks.size} archivées). SHA-256 : $checksum",
                Toast.LENGTH_LONG
            ).show()
        }.onFailure {
            Toast.makeText(this, "Échec de l'export. Le journal source reste intact.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSuspendedAgentTaskResumeDialog(
        task: com.orion.assistant.core.OrionPersistedAgentTask
    ) {
        val revisedInput = EditText(this).apply {
            hint = "Explique les modifications à effectuer avant de relancer cette mission."
            minLines = 4
            maxLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(32, 24, 32, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Reprendre — ${task.title}")
            .setMessage(
                "Cette mission est suspendue après une revue QA-01. Examine les constats affichés, " +
                    "puis fournis des instructions révisées. Après confirmation, la tâche sera remise en file. " +
                    "Le contexte conservera le motif et un extrait de 4 000 caractères au maximum de l'ancien livrable. " +
                    "Les instructions révisées ne seront pas tronquées."
            )
            .setView(revisedInput)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Reprendre", null)
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val prompt = revisedInput.text?.toString()?.trim().orEmpty()
                        if (prompt.isBlank() || prompt.length > 16_384) {
                            revisedInput.error = "Saisis des instructions de 1 à 16 384 caractères."
                            return@setOnClickListener
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Confirmer la reprise")
                            .setMessage("La tâche sera remise en file d'exécution. Confirmer ?")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Confirmer") { _, _ ->
                                dialog.dismiss()
                                updateActivityStatus("⚙️", "Reprise de mission", "Remise en file de la tâche ${task.id.take(32)} après confirmation.")
                                runtimeExecutor.execute {
                                    val resumed = agentRuntime.taskStore.resumeSuspended(task.id, prompt)
                                    updateActivityStatus(if (resumed) "✓" else "⚠️", if (resumed) "Mission remise en file" else "Reprise refusée", if (resumed) "Planification WorkManager demandée." else "L’état de la tâche ne permet plus sa reprise.")
                                    if (resumed) OrionAgentWorkScheduler.schedule(applicationContext)
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            Toast.makeText(
                                                this,
                                                if (resumed) "Mission remise en file. Réveil WorkManager demandé."
                                                else "Reprise refusée : l'état de la mission a changé.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            if (resumed) showMemory()
                                        }
                                    }
                                }
                            }
                            .show()
                    }
                }
                dialog.show()
            }
    }

    private fun showFailedAgentTaskRetryDialog(
        task: com.orion.assistant.core.OrionPersistedAgentTask
    ) {
        val revisedInput = EditText(this).apply {
            hint = "Précise les corrections à apporter avant la nouvelle tentative."
            minLines = 4
            maxLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(32, 24, 32, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Nouvelle tentative — ${task.title}")
            .setMessage(
                "Échec enregistré : ${task.errorCode}. La nouvelle tentative est réservée aux tâches terminales sans sous-tâches. " +
                    "Les tâches BLOCKED exigent d'abord une résolution des autorisations."
            )
            .setView(revisedInput)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Réessayer", null)
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val prompt = revisedInput.text?.toString()?.trim().orEmpty()
                        if (prompt.isBlank() || prompt.length > 16_384) {
                            revisedInput.error = "Saisis des instructions de 1 à 16 384 caractères."
                            return@setOnClickListener
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Confirmer la nouvelle tentative")
                            .setMessage("La tâche sera remise en file avec un budget de tentatives réinitialisé. Confirmer ?")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Confirmer") { _, _ ->
                                dialog.dismiss()
                                updateActivityStatus("⚙️", "Nouvelle tentative", "Remise en file contrôlée de la tâche ${task.id.take(32)} après confirmation.")
                                runtimeExecutor.execute {
                                    val retried = agentRuntime.taskStore.retryFailed(task.id, prompt)
                                    updateActivityStatus(if (retried) "✓" else "⚠️", if (retried) "Tâche remise en file" else "Nouvelle tentative refusée", if (retried) "Planification WorkManager demandée." else "L’état ou les dépendances de la tâche ont changé.")
                                    if (retried) OrionAgentWorkScheduler.schedule(applicationContext)
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            Toast.makeText(
                                                this,
                                                if (retried) "Tâche remise en file. Réveil WorkManager demandé."
                                                else "Nouvelle tentative refusée : l'état ou les dépendances ont changé.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            if (retried) showMemory()
                                        }
                                    }
                                }
                            }
                            .show()
                    }
                }
                dialog.show()
            }
    }

    private fun showBlockedAgentTaskRecheckDialog(
        task: com.orion.assistant.core.OrionPersistedAgentTask
    ) {
        val revisedInput = EditText(this).apply {
            hint = "Décris les conditions corrigées et les instructions de reprise."
            minLines = 4
            maxLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(32, 24, 32, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Réévaluer le blocage — ${task.title}")
            .setMessage(
                "Blocage enregistré : ${task.errorCode}. Vérifie d'abord les autorisations ou la disponibilité du fournisseur. " +
                    "Après confirmation, la tâche sera remise en file; CORE réexaminera les autorisations avant toute exécution. " +
                    "Cette action ne contourne aucune permission."
            )
            .setView(revisedInput)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Réévaluer", null)
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val prompt = revisedInput.text?.toString()?.trim().orEmpty()
                        if (prompt.isBlank() || prompt.length > 16_384) {
                            revisedInput.error = "Saisis des instructions de 1 à 16 384 caractères."
                            return@setOnClickListener
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Confirmer la réévaluation")
                            .setMessage("Si l'autorisation reste refusée, la tâche sera de nouveau bloquée. Continuer ?")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Confirmer") { _, _ ->
                                dialog.dismiss()
                                updateActivityStatus("🔐", "Réévaluation", "Nouvel examen des autorisations pour la tâche ${task.id.take(32)}.")
                                runtimeExecutor.execute {
                                    val requeued = agentRuntime.taskStore.retryBlocked(task.id, prompt)
                                    updateActivityStatus(if (requeued) "✓" else "⚠️", if (requeued) "Réévaluation en file" else "Réévaluation refusée", if (requeued) "CORE contrôlera à nouveau les permissions." else "Le blocage ou les dépendances ont changé.")
                                    if (requeued) OrionAgentWorkScheduler.schedule(applicationContext)
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            Toast.makeText(
                                                this,
                                                if (requeued) "Réévaluation mise en file. Les permissions seront contrôlées à nouveau."
                                                else "Réévaluation refusée : le blocage ou les dépendances ont changé.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            if (requeued) showMemory()
                                        }
                                    }
                                }
                            }
                            .show()
                    }
                }
                dialog.show()
            }
    }

    private fun showNewAgentMissionDialog() {
        val teams = com.orion.assistant.core.OrionAgentOrganization.teams()
            .filterNot { it.independent }
        val labels = teams.map { it.displayName }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choisir l'équipe responsable")
            .setItems(labels) { _, selected ->
                val team = teams.getOrNull(selected) ?: return@setItems
                val objectiveInput = android.widget.EditText(this).apply {
                    hint = "Décris le résultat attendu, les contraintes et les critères de réussite."
                    minLines = 4
                    maxLines = 8
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    setPadding(32, 24, 32, 24)
                }
                AlertDialog.Builder(this)
                    .setTitle("Nouvelle mission — ${team.displayName}")
                    .setMessage("Le responsable IA planifiera la mission et la répartira uniquement entre ses collaborateurs autorisés. QA-01 sera chargé de la revue indépendante.")
                    .setView(object : android.widget.FrameLayout(this) {
                        init { addView(objectiveInput) }
                    })
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Créer la mission", null)
                    .create()
                    .also { dialog ->
                        dialog.setOnShowListener {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                val objective = objectiveInput.text?.toString()?.trim().orEmpty()
                                if (objective.isBlank() || objective.length > 12_000) {
                                    objectiveInput.error = "Saisis un objectif de 1 à 12 000 caractères."
                                    return@setOnClickListener
                                }
                                dialog.dismiss()
                                updateActivityStatus("⚙️", "Création de mission", "Enregistrement d’une mission pour l’équipe ${team.displayName}.")
                                runtimeExecutor.execute {
                                    val missionId = "mission-" + java.util.UUID.randomUUID().toString().lowercase()
                                    val accepted = agentRuntime.orchestrator.submitMission(
                                        id = missionId,
                                        teamId = team.id,
                                        title = objective.take(150),
                                        objective = objective
                                    )
                                    updateActivityStatus(if (accepted) "✓" else "⚠️", if (accepted) "Mission enregistrée" else "Mission refusée", if (accepted) "Planification WorkManager demandée." else "Vérifie l’équipe, l’objectif et les autorisations.")
                                    if (accepted) OrionAgentWorkScheduler.schedule(applicationContext)
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed) {
                                            Toast.makeText(
                                                this,
                                                if (accepted) "Mission enregistrée. Réveil de la file demandé."
                                                else "Mission refusée : vérifie l'équipe, l'objectif et les autorisations.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            if (accepted) showMemory()
                                        }
                                    }
                                }
                            }
                        }
                        dialog.show()
                    }
            }
            .setNegativeButton("Fermer", null)
            .show()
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
        updateActivityStatus("⚙️", "Reprise de mission", "Reprise contrôlée de la mission ${missionId.take(24)}.")
        responseExecutor.execute {
            val result = orionCore.resumeMission(missionId, confirmedTaskIds)
            updateActivityStatus(if (result?.success == true) "✓" else "⚠️", if (result?.success == true) "Mission terminée" else "Mission à vérifier", result?.errorCode ?: if (result == null) "Aucun résultat de reprise." else "Résultat partiel ou contrôle requis.")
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

    private fun isAndroidCapabilitySuccess(
        result: com.orion.assistant.core.OrionCapabilityResult
    ): Boolean =
        result.status == com.orion.assistant.core.OrionCapabilityStatus.SUCCESS &&
            result.data["status"] == "SUCCESS"

    private fun capabilityResultMessage(
        result: com.orion.assistant.core.OrionCapabilityResult
    ): String =
        result.data["message"]?.takeIf { it.isNotBlank() } ?: result.message

    private fun handleAndroidAutomationCommand(
        message: String,
        conversationId: String,
        speakResponse: Boolean
    ): Boolean {
        val normalized = message.trim().lowercase(Locale.ROOT)
        val readRequests = setOf(
            "lis l'écran", "lis mon écran", "lis l'ecran", "lis mon ecran",
            "lis ce qui est affiché", "que vois-tu à l'écran", "que vois tu a l'ecran",
            "qu'y a-t-il à l'écran", "qu'y a t il a l'ecran"
        )
        if (normalized in readRequests) {
            val result = orionCore.executeCapability(
                OrionCapabilityRequest(OrionAndroidAutomationCapabilities.READ_SCREEN_ID, emptyMap())
            )
            val output = if (isAndroidCapabilitySuccess(result)) {
                val packageName = result.data["package"].orEmpty()
                val visibleText = result.data["text"].orEmpty()
                val limitNotice = if (result.data["truncated"] == "true") {
                    "\n\nLecture partielle : limite de sécurité atteinte."
                } else ""
                if (visibleText.isBlank()) {
                    "La fenêtre active est accessible, mais aucun texte lisible n'a été exposé."
                } else {
                    "Contenu visible dans $packageName :\n$visibleText$limitNotice"
                }
            } else {
                capabilityResultMessage(result) + " Active le service dans Paramètres > Contrôle Android."
            }
            finishAssistantTurn(output, conversationId = conversationId, speakResponse = speakResponse)
            return true
        }

        val launchMatch = Regex(
            "^(?:ouvre|lance|démarre)\\s+(?:l'application\\s+)?(whatsapp|facebook|messenger|telegram|instagram)$",
            RegexOption.IGNORE_CASE
        ).find(message.trim())
        if (launchMatch != null) {
            val packageName = when (launchMatch.groupValues[1].lowercase(Locale.ROOT)) {
                "whatsapp" -> "com.whatsapp"
                "facebook" -> "com.facebook.katana"
                "messenger" -> "com.facebook.orca"
                "telegram" -> "org.telegram.messenger"
                "instagram" -> "com.instagram.android"
                else -> return false
            }
            confirmAutomationCapability(
                OrionAndroidAutomationCapabilities.LAUNCH_APP_ID,
                mapOf("package_name" to packageName),
                "ORION va ouvrir ${launchMatch.groupValues[1]}. Confirme pour continuer."
            ) { result ->
                finishAssistantTurn(capabilityResultMessage(result), conversationId = conversationId, speakResponse = speakResponse)
            }
            return true
        }

        val typeMatch = Regex(
            "^(?:écris|ecris|saisis)\\s+(?:dans le champ actif\\s*:?[ ]*)?(.+)$",
            RegexOption.IGNORE_CASE
        ).find(message.trim())
        if (typeMatch != null) {
            val content = typeMatch.groupValues[1].trim().trim('«', '»', '"')
            if (content.isBlank() || content.length > OrionAccessibilityService.MAX_TYPED_CHARS) {
                finishAssistantTurn("Le texte à saisir est vide ou dépasse 500 caractères.", conversationId = conversationId, speakResponse = speakResponse)
                return true
            }
            val screen = orionCore.executeCapability(
                OrionCapabilityRequest(OrionAndroidAutomationCapabilities.READ_SCREEN_ID, emptyMap())
            )
            if (!isAndroidCapabilitySuccess(screen)) {
                finishAssistantTurn(
                    capabilityResultMessage(screen) + " Active le service dans Paramètres > Contrôle Android.",
                    conversationId = conversationId,
                    speakResponse = speakResponse
                )
                return true
            }
            val packageName = screen.data["package"].orEmpty()
            confirmAutomationCapability(
                OrionAndroidAutomationCapabilities.TYPE_TEXT_ID,
                mapOf("expected_package" to packageName, "content" to content),
                "ORION va remplacer le contenu du champ actif dans $packageName. Aucun message ne sera envoyé automatiquement."
            ) { result ->
                finishAssistantTurn(capabilityResultMessage(result), conversationId = conversationId, speakResponse = speakResponse)
            }
            return true
        }

        val clickMatch = Regex(
            "^(?:clique|appuie)\\s+sur\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(message.trim())
        if (clickMatch != null) {
            val targetText = clickMatch.groupValues[1].trim().trim('«', '»', '"')
            if (targetText.isBlank() || targetText.length > OrionAccessibilityService.MAX_TARGET_CHARS) {
                finishAssistantTurn("Le libellé à cliquer est vide ou trop long.", conversationId = conversationId, speakResponse = speakResponse)
                return true
            }
            val screen = orionCore.executeCapability(
                OrionCapabilityRequest(OrionAndroidAutomationCapabilities.READ_SCREEN_ID, emptyMap())
            )
            if (!isAndroidCapabilitySuccess(screen)) {
                finishAssistantTurn(
                    capabilityResultMessage(screen) + " Active le service dans Paramètres > Contrôle Android.",
                    conversationId = conversationId,
                    speakResponse = speakResponse
                )
                return true
            }
            val packageName = screen.data["package"].orEmpty()
            confirmAutomationCapability(
                OrionAndroidAutomationCapabilities.CLICK_ID,
                mapOf("expected_package" to packageName, "target_text" to targetText),
                "ORION va cliquer sur «${targetText}» dans $packageName. Vérifie que la fenêtre affichée est la bonne."
            ) { result ->
                finishAssistantTurn(capabilityResultMessage(result), conversationId = conversationId, speakResponse = speakResponse)
            }
            return true
        }

        val scrollDirection = when (normalized) {
            "fais défiler vers le bas", "défile vers le bas", "scroll down" -> "forward"
            "fais défiler vers le haut", "défile vers le haut", "scroll up" -> "backward"
            else -> null
        }
        if (scrollDirection != null || normalized in setOf("retour", "reviens en arrière", "retourne en arrière", "go back")) {
            val screen = orionCore.executeCapability(
                OrionCapabilityRequest(OrionAndroidAutomationCapabilities.READ_SCREEN_ID, emptyMap())
            )
            if (!isAndroidCapabilitySuccess(screen)) {
                finishAssistantTurn(
                    capabilityResultMessage(screen) + " Active le service dans Paramètres > Contrôle Android.",
                    conversationId = conversationId,
                    speakResponse = speakResponse
                )
                return true
            }
            val packageName = screen.data["package"].orEmpty()
            val capabilityId = if (scrollDirection != null) OrionAndroidAutomationCapabilities.SCROLL_ID
                else OrionAndroidAutomationCapabilities.BACK_ID
            val arguments = if (scrollDirection != null) {
                mapOf("expected_package" to packageName, "direction" to scrollDirection)
            } else {
                mapOf("expected_package" to packageName)
            }
            val summary = if (scrollDirection != null) {
                if (scrollDirection == "forward") "ORION va faire défiler l'application vers le bas."
                else "ORION va faire défiler l'application vers le haut."
            } else {
                "ORION va effectuer une action de retour dans l'application active."
            }
            confirmAutomationCapability(capabilityId, arguments, summary) { result ->
                finishAssistantTurn(capabilityResultMessage(result), conversationId = conversationId, speakResponse = speakResponse)
            }
            return true
        }
        return false
    }

    private fun showSettings() {

        page = "PARAMÈTRES"
        createBase("PARAMÈTRES")

        addTitle("CONFIGURATION ORION")
        addCard(
            "INTERFACE PRINCIPALE",
            "Interface ORION sombre et minimaliste. Les espaces fonctionnels sont accessibles par les gestes et les raccourcis."
        ) {}

        val personalMemoryEnabled = securePrefs.getBoolean("personal_memory_enabled", false)
        addCard(
            "MÉMOIRE PERSONNELLE — " + if (personalMemoryEnabled) "ACTIVÉE" else "DÉSACTIVÉE",
            if (personalMemoryEnabled)
                "Le CORE peut retrouver les informations personnelles que vous avez explicitement demandé à ORION de mémoriser. Le stockage Android reste chiffré. Vous pouvez désactiver cette fonction à tout moment."
            else
                "Désactivée par défaut. Aucun fait personnel ne peut être mémorisé ni récupéré par le CORE tant que vous n'avez pas donné votre accord ici."
        ) {
            AlertDialog.Builder(this)
                .setTitle(if (personalMemoryEnabled) "Désactiver la mémoire personnelle ?" else "Autoriser la mémoire personnelle ?")
                .setMessage(
                    if (personalMemoryEnabled)
                        "ORION cessera d'enregistrer et de rappeler les informations personnelles. Les données déjà enregistrées ne seront pas supprimées; vous pourrez les examiner ou les effacer dans Mémoire."
                    else
                        "J'autorise ORION à enregistrer et retrouver uniquement les faits personnels que je lui demande explicitement de mémoriser. Ces données restent dans le stockage chiffré Android. Elles ne sont pas partagées automatiquement."
                )
                .setNegativeButton("Annuler", null)
                .setPositiveButton(if (personalMemoryEnabled) "Désactiver" else "J'autorise") { _, _ ->
                    securePrefs.putBoolean("personal_memory_enabled", !personalMemoryEnabled)
                    if (page == "PARAMÈTRES") showSettings()
                }
                .show()
        }

        addTitle("CONTRÔLE ANDROID")
        val accessibilityEnabled = OrionAccessibilityService.isEnabled(this)
        val accessibilityConnected = OrionAccessibilityService.isConnected()
        addCard(
            if (accessibilityEnabled && accessibilityConnected) "SERVICE D’ACCESSIBILITÉ — ACTIF"
            else if (accessibilityEnabled) "SERVICE D’ACCESSIBILITÉ — CONNEXION EN ATTENTE"
            else "AUTORISER LE CONTRÔLE ANDROID",
            "Activation manuelle requise. ORION pourra lire ponctuellement la fenêtre active et effectuer les clics explicitement demandés. Les champs de mot de passe et les écrans système sensibles sont exclus; les clics demandent une confirmation."
        ) {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        addTitle("MOTEUR IA LOCAL — GGUF")
        addCard(
            "GÉRER LE MODÈLE GGUF NATIF",
            "Moteur llama.cpp intégré à l’APK. Modèle actuel : " +
                nativeGgufModelGateway.modelDescription() +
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

        val localFederatedIdentity = federationIdentityService.existingIdentity()
        val federationIdentityDetail = localFederatedIdentity?.let {
            "Identité locale provisionnée.\nAppareil : ${it.deviceId}\nEmpreinte de signature SHA-256 :\n${it.signingKeyId}\nProtocole : v${it.protocolVersion}"
        } ?: "Aucune identité cryptographique locale. Les clés privées resteront dans Android Keystore et ne seront créées qu'après confirmation explicite."
        addCard(
            "IDENTITÉ FÉDÉRÉE LOCALE",
            federationIdentityDetail
        ) {
            if (localFederatedIdentity != null) {
                AlertDialog.Builder(this)
                    .setTitle("Identité ORION déjà provisionnée")
                    .setMessage("L'identité et ses clés sont conservées localement. La clé privée n'est jamais exportée.\n\nEmpreinte : ${localFederatedIdentity.signingKeyId}")
                    .setPositiveButton("OK", null)
                    .show()
            } else {
                AlertDialog.Builder(this)
                    .setTitle("Créer l'identité fédérée ?")
                    .setMessage("Cette opération crée une identité cryptographique propre à cet appareil. Elle ne connecte aucun pair et ne partage aucune donnée. Android 12 ou ultérieur est requis.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Créer l'identité") { _, _ ->
                        runtimeExecutor.execute {
                            val created = runCatching {
                                federationIdentityService.loadOrCreateIdentity("ORION Android")
                            }
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                created.onSuccess { identity ->
                                    Toast.makeText(
                                        this,
                                        "Identité créée. Empreinte SHA-256 : ${identity.signingKeyId}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    if (page == "PARAMÈTRES") showSettings()
                                }.onFailure { error ->
                                    AlertDialog.Builder(this)
                                        .setTitle("Identité non créée")
                                        .setMessage(error.message ?: "Échec de création dans Android Keystore.")
                                        .setPositiveButton("OK", null)
                                        .show()
                                }
                            }
                        }
                    }
                    .show()
            }
        }

        addCard(
            "PAIRS FÉDÉRÉS ET RÉVOCATION LOCALE",
            "Consulter les appareils approuvés, leurs autorisations et retirer explicitement la confiance locale. Une révocation locale bloque immédiatement leur accès et purge les éléments de synchronisation associés."
        ) {
            showFederationPeers()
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
                        "python start_orion_termux.py --rotate-bridge-pairing --data CHEMIN_DATA_ORION. " +
                        "Le nouvel appairage sera nécessaire pour reconnecter Android."
                )
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Dissocier") { _, _ ->
                    AndroidTermuxBridgeTlsTrust(securePrefs).clear()
                    securePrefs.putString("termux_bridge_token", "")
                    securePrefs.putString("termux_runtime_id", "")
                    refreshTermuxRuntime()
                }
                .show()
        }

        addTitle("SÉCURITÉ ET TRAÇABILITÉ")

        addCard(
            "EXAMINER UNE OPÉRATION GITHUB",
            "Lire un fichier ou les exécutions CI, ou examiner une demande de branche, de remplacement de fichier ou de Pull Request. Toute écriture exige une confirmation explicite."
        ) {
            startActivity(Intent(this, OrionGitHubOperationReviewActivity::class.java))
        }

        addCard(
            "PASSERELLE GITHUB — IDENTIFIANTS ET AUDIT",
            "Gérer le stockage chiffré du jeton GitHub, le révoquer et consulter le journal local. Les opérations restent réservées à l'interface humaine."
        ) {
            startActivity(Intent(this, OrionGitHubSecurityActivity::class.java))
        }

        addCard(
            "JOURNAL D’AUDIT DES COMPÉTENCES",
            "Consulter les événements autorisés et refusés. Les arguments sont remplacés par leur empreinte SHA-256."
        ) {
            showCapabilityAudit()
        }

        addCard(
            "EXPORTER LE JOURNAL D’AUDIT (CSV)",
            "Enregistrer une copie CSV du journal. Le fichier contient uniquement les métadonnées et empreintes, jamais les arguments bruts."
        ) {
            launchCapabilityAuditExport()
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

        addCard(
            "SAUVEGARDES AUTOMATIQUES (WORKMANAGER)",
            "Activer ou désactiver les snapshots quotidiens locaux, consulter le dernier résultat ou lancer une sauvegarde ponctuelle. Désactivé par défaut."
        ) {
            showAutomaticPortableBackups()
        }

        addCard(
            "CRÉER UN SNAPSHOT LOCAL INCRÉMENTAL",
            "Créer un point de restauration du dossier privé data/. Les objets identiques sont réutilisés; aucune donnée n'est envoyée sur le réseau."
        ) {
            createPortableDataSnapshot()
        }

        addCard(
            "VÉRIFIER LES SNAPSHOTS LOCAUX",
            "Vérifier l'intégrité des cinq derniers snapshots et détecter toute altération."
        ) {
            verifyPortableDataSnapshots()
        }

        addTitle("ORGANISATION")

        addCard(
            "RAPPELS LOCAUX",
            "Programmer, consulter et annuler des rappels persistants. Ils sont restaurés après le redémarrage du téléphone."
        ) {
            showReminders()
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
            "ORION ULTIMATE — Version 0.4"
        ) {}
    }



    private fun showCapabilityAudit() {
        val events = runCatching { capabilityAuditSink.readAll() }.getOrElse { error ->
            AlertDialog.Builder(this)
                .setTitle("Journal d’audit indisponible")
                .setMessage("La lecture a échoué ou les données sont incohérentes. Le journal est conservé sans réinitialisation automatique.\n\n${error.message ?: "Erreur de lecture."}")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val formatter = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val body = if (events.isEmpty()) {
            "Aucun événement enregistré."
        } else {
            events.takeLast(100).asReversed().joinToString("\n\n") { event ->
                val date = formatter.format(java.util.Date(event.occurredAtEpochMillis))
                "$date\n${event.phase} — ${event.capabilityId}\nRésultat : ${event.outcome}\nEmpreinte arguments : ${event.argumentsSha256}"
            } + if (events.size > 100) "\n\nAffichage limité aux 100 événements les plus récents (${events.size} au total)." else ""
        }
        val text = TextView(this).apply {
            this.text = body
            textSize = 13f
            setTextColor(textColor())
            setPadding(20, 12, 20, 12)
        }
        val scrollView = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this)
            .setTitle("Journal d’audit (${events.size})")
            .setView(scrollView)
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun launchCapabilityAuditExport() {
        AlertDialog.Builder(this)
            .setTitle("Exporter le journal d’audit ?")
            .setMessage("Le CSV contiendra les dates, identifiants de compétences, phases, résultats et empreintes SHA-256. Aucun argument brut ni secret ne sera exporté.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/csv"
                    putExtra(Intent.EXTRA_TITLE, "ORION_CAPABILITY_AUDIT.csv")
                }
                startActivityForResult(intent, capabilityAuditExportRequestCode)
            }
            .show()
    }

    private fun writeCapabilityAuditExport(uri: Uri) {
        updateActivityStatus("📤", "Export d’audit", "Préparation du journal chiffré des capacités.")
        responseExecutor.execute {
            val result = runCatching {
                val csv = capabilityAuditSink.exportCsv()
                contentResolver.openOutputStream(uri, "w")?.use { output ->
                    output.write(csv.toByteArray(Charsets.UTF_8))
                    output.flush()
                } ?: throw IllegalStateException("Impossible d’écrire dans le fichier sélectionné.")
            }
            updateActivityStatus(if (result.isSuccess) "✓" else "⚠️", if (result.isSuccess) "Audit exporté" else "Export d’audit échoué", result.exceptionOrNull()?.message?.take(120) ?: "Journal d’audit exporté.")
            runOnUiThread {
                val message = result.fold(
                    onSuccess = { "Export du journal d’audit terminé." },
                    onFailure = { "Export impossible : ${it.message ?: "erreur d’écriture"}" }
                )
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }


    private fun showFederationPeers() {
        updateActivityStatus("🔐", "Registre fédéré", "Lecture des appareils de confiance et de leurs autorisations.")
        val peers = runCatching { federationIdentityService.peerTrustStore().listTrustedPeers() }
            .getOrElse { error ->
                AlertDialog.Builder(this).setTitle("Registre fédéré indisponible")
                    .setMessage(error.message ?: "Impossible de lire le registre chiffré.")
                    .setPositiveButton("OK", null).show()
                return
            }
        if (peers.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Aucun pair fédéré")
                .setMessage("Aucun appareil distant n'est actuellement enregistré. La création de l'identité locale ne suffit pas à appairer un pair.")
                .setPositiveButton("OK", null).show()
            return
        }
        val now = System.currentTimeMillis() / 1000L
        val labels = peers.map { peer ->
            val state = when {
                peer.expiresAtEpochSeconds == 0L -> "RÉVOQUÉ"
                peer.expiresAtEpochSeconds <= now -> "EXPIRÉ"
                else -> "APPROUVÉ"
            }
            "${peer.device.displayName} — $state\nID : ${peer.device.deviceId}\nSHA-256 : ${peer.device.signingKeyId}\nPermissions : ${peer.permissions.sorted().joinToString().ifBlank { "aucune" }}\nDomaines : ${peer.allowedDomains.sorted().joinToString().ifBlank { "aucun" }}"
        }
        AlertDialog.Builder(this)
            .setTitle("Registre de confiance fédéré")
            .setItems(labels.toTypedArray()) { _, index ->
                val peer = peers[index]
                if (peer.expiresAtEpochSeconds == 0L || peer.expiresAtEpochSeconds <= now) {
                    AlertDialog.Builder(this).setTitle("Pair non actif")
                        .setMessage("Ce pair est déjà révoqué ou son autorisation a expiré. Aucune action de synchronisation ne sera autorisée.")
                        .setPositiveButton("OK", null).show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Révoquer la confiance locale ?")
                        .setMessage("ORION va écrire un tombstone chiffré, retirer les permissions et purger les éléments de synchronisation associés. Cette opération n'envoie pas à elle seule un événement de révocation à l'appareil distant.\n\n${peer.device.deviceId}")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Révoquer") { _, _ ->
                            updateActivityStatus("🔐", "Révocation", "Révocation locale confirmée pour le pair ${peer.device.deviceId.take(24)}.")
                            runtimeExecutor.execute {
                                val result = federationIdentityService.revokePeer(
                                    peer.device.deviceId, explicitlyApproved = true
                                )
                                updateActivityStatus("✓", "Révocation traitée", "Résultat de révocation locale : $result".take(140))
                                runOnUiThread {
                                    if (isFinishing || isDestroyed) return@runOnUiThread
                                    Toast.makeText(
                                        this,
                                        "Révocation locale : $result",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    if (page == "PARAMÈTRES") showSettings()
                                }
                            }
                        }.show()
                }
            }
            .setPositiveButton("Fermer", null)
            .show()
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
        val tokenField = EditText(this).apply {
            hint = "Jeton bridge (32 octets, Base64 URL-safe)"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(securePrefs.getString("termux_bridge_token", "") ?: "")
        }
        val bridgeTlsTrust = AndroidTermuxBridgeTlsTrust(securePrefs)
        val certificatePinField = EditText(this).apply {
            hint = "Empreinte SHA-256 TLS (64 caractères hexadécimaux, facultative)"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(bridgeTlsTrust.certificateFingerprint() ?: "")
        }
        val fields = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(40, 8, 40, 8)
            addView(tokenField)
            addView(certificatePinField)
        }
        AlertDialog.Builder(this)
            .setTitle("Appairage cryptographique Termux")
            .setMessage(
                "Si aucun certificat n'existe, exécute d'abord : python start_orion_termux.py --provision-federation-tls --data CHEMIN_DATA_ORION. " +
                    "Utilise exactement le même dossier de données que celui du démarrage ORION Termux. Cette commande crée uniquement le certificat local et ne démarre aucun serveur.\n\n" +
                    "Puis exécute : python start_orion_termux.py --show-federation-tls-pairing --data CHEMIN_DATA_ORION\n\n" +
                    "Recopie manuellement le jeton privé et l'empreinte TLS affichés dans la session Termux locale. " +
                    "Ne récupère jamais l'empreinte depuis une réponse réseau. Le jeton sera conservé dans Android Keystore chiffré. " +
                    "Sans empreinte, seul le bridge HTTP existant sera appairé et la livraison fédérée HTTPS restera désactivée."
            )
            .setView(fields)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Vérifier et enregistrer") { _, _ ->
                val token = tokenField.text.toString().trim()
                val pin = certificatePinField.text.toString().trim().lowercase()
                val validToken = token.matches(Regex("[A-Za-z0-9_-]{43}")) && runCatching {
                    val decoded = java.util.Base64.getUrlDecoder().decode(token)
                    decoded.size == 32 &&
                        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(decoded) == token
                }.getOrDefault(false)
                val validPin = pin.isEmpty() || pin.matches(Regex("[0-9a-f]{64}"))
                if (!validToken || !validPin) {
                    Toast.makeText(
                        this,
                        "Jeton ou empreinte invalide. Vérifie les 32 octets Base64 URL-safe et les 64 caractères hexadécimaux.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }
                val trust = bridgeTlsTrust
                val persist = {
                    if (pin.isEmpty()) {
                        trust.clear()
                        securePrefs.putString("termux_bridge_token", token)
                    } else {
                        trust.provision(token, pin)
                    }
                    securePrefs.putString("termux_runtime_id", "")
                    Toast.makeText(
                        this,
                        if (pin.isEmpty())
                            "Bridge appairé. Le canal fédéré HTTPS reste désactivé faute d'empreinte TLS."
                        else
                            "Bridge et certificat TLS épinglés. Vérification de l'identité Termux…",
                        Toast.LENGTH_LONG
                    ).show()
                    refreshTermuxRuntime()
                }
                if (pin.isEmpty()) {
                    persist()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Confirmer l'empreinte TLS")
                        .setMessage(
                            "Épingler ce certificat obtenu par transfert manuel depuis la session Termux locale ?\n\n$pin\n\n" +
                                "Vérifie visuellement l'empreinte avant de confirmer. Cette opération ne démarre aucun serveur."
                        )
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Épingler") { _, _ -> persist() }
                        .show()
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
