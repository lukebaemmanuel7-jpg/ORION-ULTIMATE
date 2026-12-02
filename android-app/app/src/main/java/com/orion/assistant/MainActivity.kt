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
import com.orion.assistant.core.OrionFileDataStore
import com.orion.assistant.core.OrionDataBackupManager
import com.orion.assistant.core.OrionUnifiedSearchEngine
import com.orion.assistant.core.OrionConversationTurn
import com.orion.assistant.core.OrionTurnRole
import com.orion.assistant.core.OrionModelGatewayRouter
import com.orion.assistant.core.OrionModelCandidate
import com.orion.assistant.core.OrionModelRequirements
import com.orion.assistant.core.OrionCapabilityRegistry
import com.orion.assistant.core.OrionIndependentClaimReview
import com.orion.assistant.core.OrionAutomationRule
import com.orion.assistant.core.OrionAutomationCondition
import com.orion.assistant.core.OrionConditionOperator
import com.orion.assistant.core.OrionRecurrence
import com.orion.assistant.core.OrionRecurrenceUnit
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {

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
    private lateinit var orionCore: OrionCore
    private lateinit var capabilityRegistry: OrionCapabilityRegistry
    private lateinit var orionDataStore: OrionFileDataStore
    private lateinit var structuredMemoryRepository: AndroidEncryptedOrionMemoryRepository
    private lateinit var orionSearchEngine: OrionUnifiedSearchEngine
    private lateinit var runtimeProbe: AndroidOrionRuntimeProbe
    private val responseExecutor = Executors.newSingleThreadExecutor()
    private var speakNextAssistantTurn = false
    private var pendingReminderDraft: Pair<String, Long>? = null

    private val documentImportRequestCode = 202
    private val dataBackupExportRequestCode = 203
    private val dataBackupImportRequestCode = 204
    private val maxDocumentImportBytes = 8 * 1024 * 1024

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("orion_settings", MODE_PRIVATE)
        orionDataStore = OrionFileDataStore(filesDir, AndroidKeystoreOrionDataCipher())
        structuredMemoryRepository = AndroidEncryptedOrionMemoryRepository(
            encryptedJournal = java.io.File(orionDataStore.dataDirectory, "memory/facts.enc"),
            legacyPlainJournal = java.io.File(orionDataStore.dataDirectory, "memory/facts.tsv")
        )
        runtimeProbe = AndroidOrionRuntimeProbe(applicationContext)
        orionSearchEngine = OrionUnifiedSearchEngine(
            listOf(WikipediaSearchProvider(), DuckDuckGoInstantAnswerProvider(), BingRssSearchProvider())
        )
        capabilityRegistry = OrionCapabilityRegistry(
            permissionChecker = AndroidOrionCapabilityPermissionChecker(applicationContext)
        )
        rebuildOrionCore()

        theme = prefs.getString("interface", "JARVIS") ?: "JARVIS"

        // DATA commun est désormais la source prioritaire de l'historique.
        history.addAll(orionDataStore.loadConversationHistory(200))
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
            history.isNotEmpty() -> orionDataStore.saveConversationHistory(history, 200)
            hasLegacyHistory -> false
            else -> true
        }
        if (migrationPersisted) {
            prefs.edit().remove("history").remove("history_ordered").apply()
        }

        applyTheme()

        tts = TextToSpeech(this, this)

        showHome()
    }

    private fun rebuildOrionCore() {
        val candidates = mutableListOf(
            OrionModelCandidate(
                id = "termux-qwen-local",
                gateway = TermuxQwenModelGateway(),
                requirements = OrionModelRequirements(
                    minimumAvailableRamBytes = 768L * 1024L * 1024L,
                    minimumCpuCores = 4, requiredAbi = "arm64-v8a",
                    localOnly = true, preferred = true
                )
            )
        )
        val endpoint = prefs.getString("remote_model_endpoint", null)
        val model = prefs.getString("remote_model_name", null)
        val encryptedKey = prefs.getString("remote_model_key_enc", null)
        if (!endpoint.isNullOrBlank() && !model.isNullOrBlank() && !encryptedKey.isNullOrBlank() &&
            prefs.getBoolean("remote_model_consent", false)) {
            runCatching {
                val cipher = AndroidKeystoreOrionDataCipher()
                val gateway = OpenAiCompatibleRemoteModelGateway(endpoint, model) {
                    runCatching {
                        val encrypted = android.util.Base64.decode(encryptedKey, android.util.Base64.NO_WRAP)
                        val clear = cipher.decrypt(encrypted, "settings/remote-model-api-key")
                        try { String(clear, Charsets.UTF_8) } finally { clear.fill(0) }
                    }.getOrNull()
                }
                candidates += OrionModelCandidate(
                    id = "remote-openai-compatible", gateway = gateway,
                    requirements = OrionModelRequirements(requiresNetwork = true)
                )
            }
        }
        val router = OrionModelGatewayRouter(candidates, runtimeProfileProvider = { runtimeProbe.snapshot() })
        orionCore = OrionCore(
            modelGateway = router, capabilityRegistry = capabilityRegistry,
            claimReview = OrionIndependentClaimReview(
                evidenceProvider = OrionHttpClaimEvidenceProvider(orionSearchEngine),
                entailmentJudge = OrionModelSemanticEntailmentJudge(router),
                maxSourcesPerClaim = 4
            ),
            memoryRepository = structuredMemoryRepository,
            knowledgeRepository = orionDataStore.knowledgeRepository,
            searchProvider = orionSearchEngine
        )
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
            "Historique local des conversations",
        ) {
            showMemory()
        }

        addCard(
            "🧩 MODULES",
            "Accéder aux différents modules",
        ) {
            showModules()
        }

        val automationCount = OrionAutomationScheduler(this).list().size
        addCard(
            "⏱ AUTOMATISATIONS",
            "$automationCount règle(s) récurrente(s) et conditionnelle(s)",
        ) {
            showAutomationDialog()
        }

        val trustedSyncPeers = OrionSyncPeerStore(this).list().size
        addCard(
            "🔐 SYNCHRONISATION SÉCURISÉE",
            "$trustedSyncPeers appareil(s) approuvé(s) — Android / Termux / PC",
        ) {
            showSyncDialog()
        }

        addCard(
            "⚙ PARAMÈTRES",
            "Personnalisation et configuration",
        ) {
            showSettings()
        }
    }


    private fun showAutomationDialog() {
        val scheduler = OrionAutomationScheduler(this)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
        }
        fun field(hintText: String): EditText = EditText(this).apply {
            hint = hintText
            setSingleLine(true)
            setTextColor(textColor())
            setHintTextColor(Color.GRAY)
        }
        val title = field("Nom de l'automatisation")
        val interval = field("Répéter tous les combien ? (nombre)")
        interval.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        val unit = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Minutes", "Heures", "Jours", "Semaines")
            )
        }
        val conditionKey = field("Condition facultative (ex. battery.percent)")
        val conditionOperator = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Présence", "Égal à", "Différent de", "Contient", "Supérieur à")
            )
        }
        val conditionValue = field("Valeur attendue (vide = présence du signal)")
        form.addView(title)
        form.addView(interval)
        form.addView(unit)
        form.addView(conditionKey)
        form.addView(conditionOperator)
        form.addView(conditionValue)

        val current = scheduler.list()
        val existing = current.joinToString("\n") { (rule, label) ->
            "• $label — toutes les ${rule.recurrence.every} ${rule.recurrence.unit.name.lowercase(Locale.ROOT)}"
        }.ifBlank { "Aucune automatisation enregistrée." }

        val dialog = AlertDialog.Builder(this)
            .setTitle("AUTOMATISATIONS ORION")
            .setMessage(existing)
            .setView(form)
            .setNegativeButton("Fermer", null)
            .setPositiveButton("Créer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 305)
                    Toast.makeText(this, "Autorisez les notifications, puis recréez la règle.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val label = title.text.toString().trim()
                val count = interval.text.toString().toIntOrNull()
                if (label.isBlank() || count == null || count !in 1..10_000) {
                    Toast.makeText(this, "Saisissez un nom et un intervalle valide.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val recurrenceUnit = when (unit.selectedItemPosition) {
                    0 -> OrionRecurrenceUnit.MINUTES
                    1 -> OrionRecurrenceUnit.HOURS
                    2 -> OrionRecurrenceUnit.DAYS
                    else -> OrionRecurrenceUnit.WEEKS
                }
                val intervalMillis = count.toLong() * when (recurrenceUnit) {
                    OrionRecurrenceUnit.MINUTES -> 60_000L
                    OrionRecurrenceUnit.HOURS -> 3_600_000L
                    OrionRecurrenceUnit.DAYS -> 86_400_000L
                    OrionRecurrenceUnit.WEEKS -> 604_800_000L
                }
                val key = conditionKey.text.toString().trim()
                val expected = conditionValue.text.toString().trim()
                val conditions = if (key.isBlank()) {
                    if (expected.isNotBlank()) {
                        Toast.makeText(this, "La condition nécessite une clé.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    emptyList()
                } else {
                    val operator = when (conditionOperator.selectedItemPosition) {
                        0 -> OrionConditionOperator.EXISTS
                        1 -> OrionConditionOperator.EQUALS
                        2 -> OrionConditionOperator.NOT_EQUALS
                        3 -> OrionConditionOperator.CONTAINS
                        else -> OrionConditionOperator.GREATER_THAN
                    }
                    if (operator != OrionConditionOperator.EXISTS && expected.isBlank()) {
                        Toast.makeText(this, "Saisissez la valeur attendue pour cette condition.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    runCatching {
                        listOf(OrionAutomationCondition(
                            key, operator,
                            if (operator == OrionConditionOperator.EXISTS) null else expected
                        ))
                    }.getOrElse {
                        Toast.makeText(this, "Clé de condition invalide.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                }
                val now = System.currentTimeMillis()
                val rule = runCatching {
                    OrionAutomationRule(
                        "auto_${now}",
                        OrionRecurrence(count, recurrenceUnit, now + intervalMillis),
                        conditions
                    )
                }.getOrElse {
                    Toast.makeText(this, "Paramètres de récurrence invalides.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                runCatching { scheduler.put(rule, label) }.onSuccess {
                    dialog.dismiss()
                    Toast.makeText(this, "Automatisation enregistrée.", Toast.LENGTH_LONG).show()
                    showHome()
                }.onFailure {
                    Toast.makeText(this, "Impossible d'enregistrer la règle.", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }


    private fun syncLocalDeviceId(): String {
        prefs.getString("sync_device_id", null)?.let { return it }
        val created = "android-" + java.util.UUID.randomUUID().toString().replace("-", "")
        prefs.edit().putString("sync_device_id", created).apply()
        return created
    }

    private fun showSyncIdentityExport() {
        val identity = OrionSyncKeystoreIdentity()
        val bundle = runCatching {
            identity.pairingBundle(syncLocalDeviceId(), "ORION Android")
        }.getOrElse {
            Toast.makeText(this, "Impossible de préparer l'identité sécurisée.", Toast.LENGTH_LONG).show()
            return
        }
        val display = TextView(this).apply {
            text = "Empreinte SHA-256 :\n${identity.fingerprint()}\n\nBundle public à transférer :\n$bundle"
            setTextIsSelectable(true)
            setPadding(24, 16, 24, 16)
            setTextColor(textColor())
        }
        AlertDialog.Builder(this)
            .setTitle("IDENTITÉ PUBLIQUE ORION")
            .setView(ScrollView(this).apply { addView(display) })
            .setPositiveButton("Copier le bundle") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ORION pairing", bundle))
                Toast.makeText(this, "Bundle public copié. Vérifiez l'empreinte par un autre canal.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun showSyncPairingDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
        }
        val bundle = EditText(this).apply {
            hint = "Coller le bundle public reçu de Termux ou du PC"
            minLines = 4
            maxLines = 8
            setTextColor(textColor())
        }
        val fingerprint = EditText(this).apply {
            hint = "Empreinte SHA-256 vérifiée hors bande"
            setSingleLine(true)
            setTextColor(textColor())
        }
        val approval = CheckBox(this).apply {
            text = "J'ai comparé l'empreinte par un canal distinct et j'approuve ce pair."
            setTextColor(textColor())
        }
        form.addView(bundle)
        form.addView(fingerprint)
        form.addView(approval)
        val dialog = AlertDialog.Builder(this)
            .setTitle("JUMELER UN APPAREIL")
            .setView(form)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Approuver la clé", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val result = runCatching {
                    OrionSyncKeystoreIdentity.parseApprovedPairingBundle(
                        bundle.text.toString().trim(),
                        fingerprint.text.toString().trim(),
                        approval.isChecked
                    )
                }
                result.onSuccess { peer ->
                    OrionSyncPeerStore(this).trust(peer, userApproved = true)
                    dialog.dismiss()
                    Toast.makeText(this, "Pair approuvé et clé publique chiffrée.", Toast.LENGTH_LONG).show()
                    showSyncDialog()
                }.onFailure {
                    Toast.makeText(this, it.message ?: "Jumelage refusé.", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    private fun showSyncDialog() {
        val peerStore = OrionSyncPeerStore(this)
        val peers = peerStore.list()
        var syncDialog: AlertDialog? = null
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
        }
        val endpoint = EditText(this).apply {
            hint = "URL HTTPS du service Termux (ex. https://127.0.0.1:8769)"
            setSingleLine(true)
            setText(prefs.getString("sync_endpoint", "https://127.0.0.1:8769"))
            setTextColor(textColor())
        }
        val peerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                peers.map { "${it.displayName} — ${it.deviceId}" }.ifEmpty { listOf("Aucun pair approuvé") }
            )
        }
        form.addView(TextView(this).apply {
            text = "Point de synchronisation HTTPS"
            setTextColor(textColor())
        })
        form.addView(endpoint)
        form.addView(TextView(this).apply {
            text = "Appareil approuvé"
            setTextColor(textColor())
        })
        form.addView(peerSpinner)
        form.addView(makeButton("RÉVOQUER LE PAIR SÉLECTIONNÉ").apply {
            setOnClickListener {
                val selected = peers.getOrNull(peerSpinner.selectedItemPosition)
                if (selected == null) {
                    Toast.makeText(this@MainActivity, "Aucun pair sélectionné.", Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Révoquer l'appareil ?")
                        .setMessage("Les prochains échanges avec cet appareil seront refusés.")
                        .setNegativeButton("Garder", null)
                        .setPositiveButton("Révoquer") { _, _ ->
                            peerStore.revoke(selected.deviceId, selected.keyId)
                            syncDialog?.dismiss()
                            showSyncDialog()
                        }.show()
                }
            }
        })
        form.addView(makeButton("EXPORTER MON IDENTITÉ PUBLIQUE").apply {
            setOnClickListener { showSyncIdentityExport() }
        })
        val dialog = AlertDialog.Builder(this)
            .setTitle("SYNCHRONISATION CHIFFRÉE")
            .setView(form)
            .setNegativeButton("Fermer", null)
            .setNeutralButton("Jumeler", null)
            .setPositiveButton("Synchroniser", null)
            .create()
        syncDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                showSyncPairingDialog()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = peers.getOrNull(peerSpinner.selectedItemPosition)
                val address = endpoint.text.toString().trim().trimEnd('/')
                if (selected == null) {
                    Toast.makeText(this, "Approuvez d'abord un appareil.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val validEndpoint = runCatching {
                    val uri = java.net.URI(address)
                    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                        uri.userInfo == null && uri.query == null && uri.fragment == null &&
                        uri.path.isNullOrEmpty())
                    address
                }.getOrNull()
                if (validEndpoint == null) {
                    Toast.makeText(this, "L'adresse doit être une origine HTTPS valide.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                prefs.edit().putString("sync_endpoint", validEndpoint).apply()
                dialog.dismiss()
                val coordinator = OrionBidirectionalSyncCoordinator(
                    OrionSyncKeystoreIdentity(), peerStore, OrionSyncHttpsClient(),
                    syncLocalDeviceId()
                )
                val dataPort = OrionAndroidDataSyncPort(this, orionDataStore, structuredMemoryRepository)
                Toast.makeText(this, "Synchronisation en cours…", Toast.LENGTH_SHORT).show()
                responseExecutor.execute {
                    val report = runCatching {
                        coordinator.synchronize(validEndpoint, selected.deviceId, selected.keyId, dataPort)
                    }.getOrElse {
                        OrionBidirectionalSyncReport(false, false,
                            message = it.message ?: "Échec de la synchronisation sécurisée.")
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(this, report.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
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

    private fun processMessage(message: String) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return

        history.add("MOI: $trimmed")
        addMessageView("MOI: $trimmed")
        // Persister immédiatement le message utilisateur, même si le modèle
        // devient indisponible ou si l'activité est interrompue pendant le calcul.
        while (history.size > 200) history.removeAt(0)
        orionDataStore.saveConversationHistory(history, 200)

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
                else "Cette information est vide ou déjà présente dans la mémoire locale."
            )
            return
        }

        if (trimmed.contains("paramètre", true)) {
            finishAssistantTurn("Ouverture des paramètres.")
            showSettings()
            return
        }
        if (trimmed.contains("module", true)) {
            finishAssistantTurn("Ouverture des modules.")
            showModules()
            return
        }
        if (trimmed.contains("mémoire", true)) {
            finishAssistantTurn("Ouverture de la mémoire locale.")
            showMemory()
            return
        }

        val pendingView = addMessageView("ORION: Je consulte mes connaissances et prépare une réponse.")
        val previousTurns = history.dropLast(1).mapNotNull { entry ->
            when {
                entry.startsWith("MOI:") ->
                    OrionConversationTurn(OrionTurnRole.USER, entry.removePrefix("MOI:").trim())
                entry.startsWith("ORION:") ->
                    OrionConversationTurn(OrionTurnRole.ASSISTANT, entry.removePrefix("ORION:").trim())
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
                finishAssistantTurn(citedAnswer, pendingView)
            }
        }
    }

    private fun finishAssistantTurn(answer: String, pendingView: View? = null) {
        (pendingView?.parent as? android.view.ViewGroup)?.removeView(pendingView)
        val response = "ORION: $answer"
        history.add(response)
        addMessageView(response)
        if (speakNextAssistantTurn) {
            speakNextAssistantTurn = false
            speak(answer)
        }

        while (history.size > 200) history.removeAt(0)
        // Texte et voix écrivent dans le même historique persistant DATA.
        orionDataStore.saveConversationHistory(history, 200)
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
                speakNextAssistantTurn = true
                showChat()
                processMessage(command)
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
            "Recherche fédérée via Wikipédia FR, DuckDuckGo Instant Answer et Bing RSS, avec références et cache.",
        ) {
            showModuleInfo("Recherche", "ORION interroge en parallèle Wikipédia FR, DuckDuckGo Instant Answer et Bing RSS. Les résultats sont dédupliqués, classés et conservés avec leur URL source. La recherche reste dépendante de la disponibilité de ces services publics.")
        }

        addCard(
            "⏰ RAPPELS ET AUTOMATISATIONS",
            "Créer un rappel local ponctuel, restauré après redémarrage. Aucun micro permanent ni surveillance en arrière-plan.",
        ) {
            showReminderDialog()
        }

        addCard(
            "📁 IMPORTER UN DOCUMENT",
            "Importer TXT, Markdown, CSV, JSON, XML, DOCX, XLSX, PPTX, PDF et images (OCR + étiquetage visuel local).",
        ) {
            openDocumentPicker()
        }

        addCard(
            "⚙ SYSTÈME",
            "Commandes Android avec autorisations.",
        ) {
            showModuleInfo("Système", "Les actions Android seront ajoutées progressivement.")
        }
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
                                history.clear()
                                history.addAll(orionDataStore.loadConversationHistory(200))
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
                            throw IllegalArgumentException("Document trop volumineux : limite de 8 Mio.")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val extension = documentName.substringAfterLast('.', "").lowercase()
                val text = when (extension) {
                    "docx", "xlsx", "pptx" ->
                        com.orion.assistant.core.OrionOfficeDocumentExtractor.extract(documentName, bytes)
                    "pdf" -> AndroidVisualDocumentExtractor.extractPdf(contentResolver, uri)
                    "jpg", "jpeg", "png", "webp" ->
                        AndroidVisualDocumentExtractor.analyzeImage(contentResolver, uri)
                    "csv" -> {
                        val rawCsv = com.orion.assistant.core.OrionTextDocumentPolicy.decode(bytes)
                        rawCsv + "\n\n" + com.orion.assistant.core.OrionCsvDataAnalyzer.analyze(rawCsv).render()
                    }
                    else -> com.orion.assistant.core.OrionTextDocumentPolicy.decode(bytes)
                }
                val saved = orionDataStore.learn(
                    title = documentName.take(180),
                    content = text,
                    source = "document-local-import"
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

    private fun showReminderDialog() {
        val title = EditText(this).apply { hint = "Que faut-il rappeler ?" }
        val delay = EditText(this).apply {
            hint = "Dans combien de minutes ? (1 à 525600)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8)
            addView(title); addView(delay)
        }
        val scheduler = OrionReminderScheduler(applicationContext)
        val pending = scheduler.pending()
        val message = if (pending.isEmpty()) "Aucun rappel programmé." else pending.joinToString("\n") {
            "• ${it.second} — ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.third))}"
        }
        AlertDialog.Builder(this).setTitle("Rappels ORION").setMessage(message).setView(form)
            .setNegativeButton("Fermer", null)
            .setNeutralButton("Annuler le plus proche", if (pending.isEmpty()) null else { _, _ -> scheduler.cancel(pending.first().first); showReminderDialog() })
            .setPositiveButton("Programmer", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val minutes = delay.text.toString().toLongOrNull()
                        val valid = runCatching {
                            require(title.text.isNotBlank()) { "Le rappel doit avoir un titre." }
                            require(minutes != null && minutes in 1..525_600) { "Délai invalide : 1 à 525600 minutes." }
                            title.text.toString().trim().take(180) to minutes!!
                        }
                        if (valid.isFailure) {
                            AlertDialog.Builder(this).setMessage(valid.exceptionOrNull()?.message ?: "Délai invalide.").setPositiveButton("OK", null).show()
                            return@setOnClickListener
                        }
                        val draft = valid.getOrThrow()
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            pendingReminderDraft = draft
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 301)
                            dialog.dismiss()
                            return@setOnClickListener
                        }
                        scheduleReminder(draft.first, draft.second)
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }
    }
    private fun scheduleReminder(title: String, minutes: Long) {
        runCatching {
            val id = kotlin.random.Random.nextInt(1, Int.MAX_VALUE)
            OrionReminderScheduler(applicationContext).schedule(id, title, minutes)
        }.onSuccess {
            Toast.makeText(this, "Rappel programmé sur cet appareil.", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, it.message ?: "Impossible de programmer le rappel.", Toast.LENGTH_LONG).show()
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
            "Connecteur local sur localhost:8080. Le modèle doit être démarré dans Termux ; sa disponibilité est vérifiée à chaque requête.",
        ) {}

        addCard(
            "CONFIGURER UN MODÈLE DISTANT",
            "Passerelle HTTPS compatible OpenAI, facultative et chiffrée dans Android Keystore. ORION essaie d'abord le modèle local puis le distant si nécessaire.",
        ) {
            showRemoteModelSettings()
        }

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
            "SÉLECTION ADAPTATIVE",
            "Le routeur classe les modèles selon la RAM, le CPU, l'ABI et le réseau ; priorité au modèle local, puis basculement distant HTTPS si autorisé et disponible.",
        ) {}
    }

    private fun showRemoteModelSettings() {
        val endpoint = EditText(this).apply {
            hint = "https://fournisseur.example/v1"
            setText(prefs.getString("remote_model_endpoint", ""))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val model = EditText(this).apply {
            hint = "Nom exact du modèle"
            setText(prefs.getString("remote_model_name", ""))
        }
        val key = EditText(this).apply {
            hint = "Clé API (jamais affichée ni conservée en clair)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val consent = CheckBox(this).apply {
            text = "J'autorise explicitement l'envoi de mes messages et du contexte utile à ce fournisseur HTTPS. Je comprends que son service peut être payant."
            isChecked = prefs.getBoolean("remote_model_consent", false)
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 8)
            addView(endpoint); addView(model); addView(key); addView(consent)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Modèle distant facultatif")
            .setMessage("Utilise uniquement un fournisseur auquel tu es autorisé à accéder. La clé est chiffrée avec Android Keystore. L'URL doit être en HTTPS.")
            .setView(form)
            .setNegativeButton("Annuler", null)
            .setNeutralButton("Désactiver", null)
            .setPositiveButton("Enregistrer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val enteredKey = key.text.toString().trim()
                val existingKey = prefs.getString("remote_model_key_enc", null)
                val validation = runCatching {
                    val normalizedEndpoint = com.orion.assistant.core.OrionRemoteModelEndpointPolicy.normalize(endpoint.text.toString())
                    val modelName = model.text.toString().trim()
                    require(modelName.isNotBlank() && modelName.length <= 160) { "Nom de modèle invalide." }
                    require(consent.isChecked) { "Le consentement explicite est requis pour activer le fournisseur distant." }
                    require(enteredKey.isNotBlank() || !existingKey.isNullOrBlank()) { "Une clé API est nécessaire." }
                    val editor = prefs.edit()
                        .putString("remote_model_endpoint", normalizedEndpoint)
                        .putString("remote_model_name", modelName)
                        .putBoolean("remote_model_consent", true)
                    if (enteredKey.isNotBlank()) {
                        require(enteredKey.length in 12..8_192) { "Format de clé API invalide." }
                        val encrypted = AndroidKeystoreOrionDataCipher().encrypt(
                            enteredKey.toByteArray(Charsets.UTF_8), "settings/remote-model-api-key"
                        )
                        editor.putString("remote_model_key_enc", android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP))
                    }
                    editor.apply()
                    rebuildOrionCore()
                    true
                }
                if (validation.isSuccess) {
                    key.text.clear()
                    dialog.dismiss()
                    Toast.makeText(this, "Passerelle distante enregistrée et chiffrée.", Toast.LENGTH_LONG).show()
                } else {
                    AlertDialog.Builder(this).setMessage(validation.exceptionOrNull()?.message ?: "Configuration invalide.").setPositiveButton("OK", null).show()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                prefs.edit().remove("remote_model_endpoint").remove("remote_model_name")
                    .remove("remote_model_key_enc").putBoolean("remote_model_consent", false).apply()
                rebuildOrionCore()
                dialog.dismiss()
                Toast.makeText(this, "Fournisseur distant désactivé.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }
    // ------------------------------------------------
    // MEMORY
    // ------------------------------------------------

    private fun showMemory() {

        page = "MÉMOIRE"
        createBase("MÉMOIRE")

        addTitle("MÉMOIRE UTILISATEUR")
        val memories = orionDataStore.listMemory()
        if (memories.isEmpty()) {
            addCard("AUCUNE MÉMOIRE", "Les informations explicitement mémorisées apparaîtront ici.") {}
        } else {
            memories.forEach { item ->
                addCard(item.title, item.content + (item.source?.let { "\\nSource : $it" } ?: "")) {}
            }
            content.addView(makeButton("EFFACER LA MÉMOIRE UTILISATEUR").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Effacer les mémoires ?")
                        .setMessage("Cette opération supprimera les informations mémorisées par ORION.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer") { _, _ ->
                            orionDataStore.clearMemory()
                            showMemory()
                        }
                        .show()
                }
            })
        }

        addTitle("BASE DE CONNAISSANCES")
        val knowledge = orionDataStore.listKnowledge()
        if (knowledge.isEmpty()) {
            addCard("AUCUNE CONNAISSANCE", "Les résultats pertinents acquis par ORION apparaîtront ici.") {}
        } else {
            knowledge.forEach { item ->
                addCard(item.title, item.content + (item.source?.let { "\\nSource : $it" } ?: "")) {}
            }
            content.addView(makeButton("EFFACER LES CONNAISSANCES").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Effacer les connaissances ?")
                        .setMessage("Cette opération supprimera les connaissances acquises localement.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Effacer") { _, _ ->
                            orionDataStore.clearKnowledge()
                            showMemory()
                        }
                        .show()
                }
            })
        }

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
                        orionDataStore.clearConversationHistory()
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
            "ORION ULTIMATE — Version 0.4"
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

        if (requestCode == 301) {
            val draft = pendingReminderDraft
            pendingReminderDraft = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && draft != null) {
                scheduleReminder(draft.first, draft.second)
            } else if (draft != null) {
                Toast.makeText(this, "Autorisation de notifications refusée : le rappel n'a pas été programmé.", Toast.LENGTH_LONG).show()
            }
            return
        }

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

        responseExecutor.shutdownNow()
        if (::orionSearchEngine.isInitialized) orionSearchEngine.close()
        speechRecognizer?.destroy()
        speechRecognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}
