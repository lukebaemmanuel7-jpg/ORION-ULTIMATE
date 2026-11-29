package com.orion.assistant

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.StatFs
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import android.speech.RecognizerIntent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.AndroidCapabilityProfiler
import com.orion.assistant.core.AdaptiveResourcePolicy
import com.orion.assistant.core.RuntimeCapabilityProfile
import com.orion.assistant.core.ReminderScheduler
import com.orion.assistant.core.OrionAutomationScheduler
import com.orion.assistant.core.WebSearchClient
import com.orion.assistant.core.AndroidDocumentImportBridge
import com.orion.assistant.core.OrionDocumentProcessor
import com.orion.assistant.core.OrionPdfTextExtractor
import com.orion.assistant.core.OrionOcrExtractor
import com.orion.assistant.core.OrionDocumentExtraction
import com.orion.assistant.core.DocumentExtractionStatus
import com.orion.assistant.core.OrionTranslationService
import com.orion.assistant.core.TranslationLanguage
import com.orion.assistant.core.MemoryDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class OrionTheme(val name: String, val accent: Color, val bg: Color, val panel: Color)
private val themes = listOf(
    OrionTheme("JARVIS", Color(0xFF16C8FF), Color(0xFF06111F), Color(0xFF10243A)),
    OrionTheme("NEBULA", Color(0xFFB58CFF), Color(0xFF100B20), Color(0xFF25183D)),
    OrionTheme("CYBER", Color(0xFFFF4E9B), Color(0xFF160914), Color(0xFF301323)),
    OrionTheme("MATRIX", Color(0xFF5CFF8A), Color(0xFF04140C), Color(0xFF102A1A)),
    OrionTheme("GHOST", Color(0xFFE5ECF5), Color(0xFF10151D), Color(0xFF202A36)),
    OrionTheme("AURORA", Color(0xFF55E6C1), Color(0xFF071A22), Color(0xFF12333A)),
    OrionTheme("PERSONNALISÉ", Color(0xFFFFB454), Color(0xFF17130F), Color(0xFF30261A))
)
private enum class Page(val label: String) {
    HOME("ACCUEIL"), CHAT("CONVERSATION"), INTELLIGENCE("INTELLIGENCE"),
    DOCUMENTS("DOCUMENTS"), WEB("RECHERCHE WEB"), MEMORY("MÉMOIRE"), TASKS("RAPPELS"), SKILLS("COMPÉTENCES"), BACKUPS("SAUVEGARDES"),
    COMMUNICATIONS("COMMUNICATIONS"), TRANSLATOR("TRADUCTEUR EN/FR"), EDITOR("ÉDITEUR"), SETTINGS("RÉGLAGES")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(6, 17, 31)
        window.navigationBarColor = android.graphics.Color.rgb(6, 17, 31)
        val core = OrionCore.get(applicationContext)
        setContent { OrionApp(this, core) }
    }
}

@Composable
private fun OrionApp(activity: ComponentActivity, core: OrionCore) {
    val context = activity
    val prefs = remember { context.getSharedPreferences("orion_hud", Context.MODE_PRIVATE) }
    var themeName by remember { mutableStateOf(prefs.getString("theme", "JARVIS") ?: "JARVIS") }
    val theme = themes.firstOrNull { it.name == themeName } ?: themes.first()
    var page by remember { mutableStateOf(Page.HOME) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var modelLoaded by remember { mutableStateOf(core.isModelLoaded()) }
    var documentCount by remember { mutableIntStateOf(core.universalMemoryCoordinator.count(MemoryDomain.DOCUMENT).toInt()) }
    var documentExtraction by remember { mutableStateOf<OrionDocumentExtraction?>(null) }
    var selectedDocumentChunks by remember { mutableStateOf<Set<String>>(emptySet()) }
    var documentOcrEnabled by remember { mutableStateOf(false) }
    var memoryText by remember { mutableStateOf("") }
    var webResults by remember { mutableStateOf<List<WebSearchClient.Result>>(emptyList()) }
    var webQuery by remember { mutableStateOf("") }
    var webError by remember { mutableStateOf("") }
    var reminders by remember { mutableStateOf(ReminderScheduler(context).pending()) }
    var visibleModules by remember {
        mutableStateOf(prefs.getStringSet("visible_modules", Page.entries.map { it.name }.toSet())?.toSet()?.plus(Page.BACKUPS.name) ?: Page.entries.map { it.name }.toSet())
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var voiceListening by remember { mutableStateOf(false) }
    val startVoiceService: (Boolean) -> Unit = { notificationsAllowed ->
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, VoiceService::class.java).setAction(VoiceService.ACTION_START)
            )
            voiceListening = true
            notice = if (notificationsAllowed) {
                "Écoute activée. La notification Android indique l'état du microphone."
            } else {
                "Écoute activée, mais les notifications sont refusées : l'état peut être moins visible. Active les notifications ORION dans Android."
            }
        }.onFailure {
            voiceListening = false
            notice = "Impossible de démarrer la voix : ${it.message ?: "erreur Android"}."
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> startVoiceService(granted) }
    val requestNotificationThenStart: () -> Unit = {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else startVoiceService(true)
    }
    val voicePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) requestNotificationThenStart()
        else {
            voiceListening = false
            notice = "Autorisation microphone refusée. La conversation écrite reste disponible."
        }
    }
    val startVoice: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestNotificationThenStart()
        else voicePermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    val stopVoice: () -> Unit = {
        context.stopService(Intent(context, VoiceService::class.java))
        voiceListening = false
        notice = "Écoute vocale arrêtée."
    }

    LaunchedEffect(Unit) {
        while (true) {
            voiceListening = prefs.getBoolean("voice_service_running", false)
            delay(1_000L)
        }
    }
    val documentBridge = remember(core) {
        val processor = OrionDocumentProcessor(
            pdfExtractor = OrionPdfTextExtractor { bytes, maxChars ->
                core.documents.extractPdfTextForPipeline(bytes, maxChars, allowOcr = false)
            },
            ocrExtractor = OrionOcrExtractor { input, maxChars ->
                core.documents.extractPdfTextForPipeline(input.bytes, maxChars, allowOcr = true)
            }
        )
        AndroidDocumentImportBridge(context.contentResolver, processor, core.universalMemoryCoordinator)
    }

    // Restaure le moteur GGUF après une fermeture ou un redémarrage de l'application.
    // Le chargement se fait hors du thread UI et seulement si un modèle existe.
    LaunchedEffect(core) {
        if (!core.isModelLoaded()) {
            val activeModel = core.models.activeFile()
            if (activeModel != null) {
                busy = true
                val restored = runCatching {
                    withContext(Dispatchers.IO) {
                        // Le Model Broker applique ici le budget mémoire adaptatif complet.
                        core.loadActiveModel()
                    }
                }.getOrElse {
                    notice = it.message ?: "Le moteur n'a pas pu être restauré."
                    false
                }
                modelLoaded = restored || core.isModelLoaded()
                if (modelLoaded) notice = "Moteur ORION restauré automatiquement."
                busy = false
            }
        }
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                notice = runCatching {
                    withContext(Dispatchers.IO) { core.models.import(uri) }
                    "Modèle GGUF importé dans le stockage privé. Il sera restauré automatiquement à la prochaine ouverture."
                }.getOrElse { "Import impossible : ${it.message}" }
                busy = false
            }
        }
    }
    val libraryModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { core.modelLibrary.import(uri) } }
                notice = result.fold(
                    { imported -> if (imported.alreadyPresent) "Modèle déjà présent dans la bibliothèque." else "Modèle ajouté à la bibliothèque permanente (${imported.bytes / (1024 * 1024)} Mo)." },
                    { error -> "Import bibliothèque impossible : ${error.message}" }
                )
                busy = false
            }
        }
    }
    val archiveImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) { core.modelLibrary.importArchive(uri) }
                }
                notice = result.fold(
                    { count -> "Sauvegarde ORION importée : $count modèle(s) ajouté(s) ou vérifié(s)." },
                    { error -> "Import de sauvegarde refusé : ${error.message}" }
                )
                busy = false
            }
        }
    }
    val archiveExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) { core.modelLibrary.exportArchive(uri) }
                }
                notice = result.fold(
                    { count -> "Sauvegarde créée : $count modèle(s) exporté(s)." },
                    { error -> "Export de sauvegarde impossible : ${error.message}" }
                )
                busy = false
            }
        }
    }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { documentBridge.importSelected(uri, allowOcr = documentOcrEnabled) }
                }
                try {
                    if (result.isFailure) {
                        notice = "Import impossible : ${result.exceptionOrNull()?.message ?: "erreur inconnue"}"
                    } else {
                        when (val imported = result.getOrThrow()) {
                            is com.orion.assistant.core.AndroidDocumentImportResult.Rejected ->
                                notice = imported.reason
                            is com.orion.assistant.core.AndroidDocumentImportResult.Processed -> {
                                documentExtraction = imported.extraction
                                core.setSelectedSkillDocument(imported.extraction)
                                selectedDocumentChunks = emptySet()
                                if (imported.extraction.status == DocumentExtractionStatus.EXTRACTED) {
                                    documentCount = core.universalMemoryCoordinator.count(MemoryDomain.DOCUMENT).toInt()
                                    notice = "Document analysé localement : ${imported.extraction.chunks.size} extrait(s). Sélectionne ceux à conserver dans la mémoire chiffrée."
                                } else {
                                    notice = imported.extraction.warnings.firstOrNull()
                                        ?: "Document non exploitable : ${imported.extraction.status}."
                                }
                            }
                        }
                    }
                } catch (error: Exception) {
                    notice = "Import interrompu : ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = theme.accent, secondary = theme.accent,
        background = theme.bg, surface = theme.panel,
        onPrimary = Color(0xFF001018), onBackground = Color(0xFFEAF5FF),
        onSurface = Color(0xFFEAF5FF)
    )) {
        Scaffold(
            containerColor = theme.bg,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar(containerColor = theme.panel, contentColor = theme.accent) {
                    listOf(Page.HOME, Page.CHAT, Page.INTELLIGENCE, Page.SETTINGS).forEach { item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { page = item },
                            icon = {
                                Icon(when(item) {
                                    Page.HOME -> Icons.Default.Home
                                    Page.CHAT -> Icons.Default.Chat
                                    Page.TRANSLATOR -> Icons.Default.Translate
                                    Page.INTELLIGENCE -> Icons.Default.Memory
                                    else -> Icons.Default.Settings
                                }, contentDescription = item.label)
                            },
                            label = { Text(item.label, fontSize = 9.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = theme.accent,
                                selectedTextColor = theme.accent,
                                indicatorColor = theme.accent.copy(alpha = .13f),
                                unselectedIconColor = Color.LightGray
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                TopBar(theme, page.label) { page = Page.HOME }
                when (page) {
                    Page.HOME -> HomeScreen(context, core, theme, modelLoaded, documentCount, visibleModules, voiceListening, startVoice, stopVoice) { page = it }
                    Page.CHAT -> ChatScreen(core, theme, busy, { busy = it }, { notice = it })
                    Page.TRANSLATOR -> TranslatorScreen(theme, busy, { busy = it }, { notice = it })
                    Page.INTELLIGENCE -> IntelligenceScreen(core, theme, modelLoaded, busy,
                        { modelPicker.launch(arrayOf("*/*")) },
                        { libraryModelPicker.launch(arrayOf("*/*")) },
                        { archiveExportPicker.launch("ORION-models-backup.zip") },
                        { archiveImportPicker.launch(arrayOf("application/zip", "application/octet-stream")) },
                        { modelId ->
                            busy = true
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        core.activateAndLoadLibraryModel(modelId)
                                    }
                                }.getOrElse { error -> notice = error.message ?: "Activation impossible."; false }
                                modelLoaded = result || core.isModelLoaded()
                                if (modelLoaded) notice = "Modèle de la bibliothèque activé et chargé."
                                busy = false
                            }
                        },
                        { modelId, name, contextTokens, tasks ->
                            busy = true
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        core.declareLibraryModelCapabilities(modelId, name, contextTokens, tasks)
                                    }
                                }
                                result.onSuccess { notice = "Déclaration enregistrée. Les capacités restent des déclarations locales non certifiées." }
                                    .onFailure { notice = it.message ?: "Déclaration refusée; les anciennes métadonnées sont conservées." }
                                busy = false
                            }
                        },
                        {
                            busy = true
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.loadActiveModel() } }
                                    .getOrElse { notice = it.message ?: "Erreur de chargement du moteur."; false }
                                modelLoaded = result || core.isModelLoaded()
                                if (modelLoaded) notice = "Moteur GGUF chargé."
                                else if (notice.isBlank()) notice = "Chargement impossible. Vérifie le modèle GGUF et la mémoire disponible."
                                busy = false
                            }
                        },
                        {
                            core.unloadModel(); modelLoaded = false
                            notice = "Modèle déchargé. Il sera rechargé à la prochaine ouverture d'ORION."
                        })
                    Page.DOCUMENTS -> DocumentsScreen(
                        theme, busy, documentExtraction, selectedDocumentChunks, documentOcrEnabled,
                        onOcrChange = { documentOcrEnabled = it },
                        pick = { documentPicker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.oasis.opendocument.text", "text/plain", "text/markdown", "text/csv", "text/html", "application/json", "*/*")) },
                        toggleChunk = { id -> selectedDocumentChunks = if (id in selectedDocumentChunks) selectedDocumentChunks - id else selectedDocumentChunks + id },
                        saveSelected = {
                            val extraction = documentExtraction
                            if (extraction != null && selectedDocumentChunks.isNotEmpty()) {
                                busy = true
                                scope.launch {
                                    try {
                                        val saved = withContext(Dispatchers.IO) {
                                            documentBridge.saveSelectedChunks(extraction, selectedDocumentChunks)
                                        }
                                        documentCount = core.universalMemoryCoordinator.count(MemoryDomain.DOCUMENT).toInt()
                                        notice = "$saved extrait(s) ajouté(s) à la mémoire documentaire chiffrée."
                                    } catch (error: Exception) {
                                        notice = "Enregistrement interrompu : ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                        chat = { page = Page.CHAT }
                    )
                    Page.WEB -> WebSearchScreen(theme, webQuery, { webQuery = it }, webResults, webError, busy, {
                        val query = webQuery.trim()
                        if (query.length < 2) { webError = "Saisis au moins deux caractères." }
                        else {
                            busy = true
                            webError = ""
                            webResults = emptyList()
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching { core.searchWeb(query) } }
                                result.onSuccess {
                                    webResults = it
                                    if (it.isEmpty()) webError = "Aucun résultat reçu. Essaie une autre formulation ou vérifie ta connexion Internet."
                                }.onFailure {
                                    webError = "Recherche impossible : ${it.message ?: "erreur réseau"}"
                                }
                                busy = false
                            }
                        }
                    }, { url ->
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure { webError = "Impossible d'ouvrir ce lien." }
                    }, {
                        busy = true
                        scope.launch {
                            val count = withContext(Dispatchers.IO) { core.rememberResearchResults(webResults) }
                            webResults = emptyList()
                            busy = false
                            notice = if (count > 0) "$count résultat(s) Web enregistré(s) dans la mémoire Connaissances."
                                else "Aucun résultat n'a dépassé le seuil de pertinence."
                        }
                    })
                    Page.MEMORY -> MemoryScreen(core, theme, memoryText, {
                        scope.launch { memoryText = withContext(Dispatchers.IO) { core.memory.memorySummary() } }
                    }, {
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { core.clearAllPersonalMemoryAfterConfirmation() }
                            }
                            memoryText = result.fold(
                                { "Souvenirs personnels effacés : $it élément(s). Les connaissances, documents et conversations sont conservés." },
                                { "Suppression interrompue : ${it.message ?: it.javaClass.simpleName}. Aucune confirmation de purge complète n'est annoncée." }
                            )
                        }
                    })
                    Page.TASKS -> TasksScreen(context, theme, reminders) { reminders = ReminderScheduler(context).pending() }
                    Page.SKILLS -> SkillsScreen(core, theme, busy, documentExtraction, { busy = it }, { reminders = ReminderScheduler(context).pending() }, { notice = it })
                    Page.BACKUPS -> PortableDataBackupScreen(context, theme.accent, theme.panel, theme.bg)
                    Page.COMMUNICATIONS -> CommunicationsScreen(context, theme)
                    Page.EDITOR -> EditorScreen(theme, themes, themeName, { name ->
                        themeName = name; prefs.edit().putString("theme", name).apply()
                    }, visibleModules, { next ->
                        visibleModules = next
                        prefs.edit().putStringSet("visible_modules", next).apply()
                    })
                    Page.SETTINGS -> SettingsScreenOrion(context, theme) { page = Page.EDITOR }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = theme.accent)
                if (notice.isNotBlank()) {
                    LaunchedEffect(notice) { snackbar.showSnackbar(notice); notice = "" }
                }
            }
        }
    }
}

@Composable
private fun TopBar(theme: OrionTheme, title: String, onHome: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(theme.bg).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("◈", color = theme.accent, fontSize = 25.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("ORION ULTIMATE", color = theme.accent, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text(title, color = Color.LightGray, fontSize = 10.sp, letterSpacing = 2.sp)
        }
        TextButton(onClick = onHome) { Text("HUD", color = theme.accent) }
    }
    HorizontalDivider(color = theme.accent.copy(alpha = .35f))
}

@Composable
private fun HomeScreen(
    context: Context, core: OrionCore, theme: OrionTheme, modelLoaded: Boolean,
    documentCount: Int, visibleModules: Set<String>, voiceListening: Boolean,
    startVoice: () -> Unit, stopVoice: () -> Unit, open: (Page) -> Unit
) {
    val adaptiveProfile by produceState<RuntimeCapabilityProfile?>(initialValue = null, key1 = context) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                AndroidCapabilityProfiler.collect(context, forceRefresh = true)
            }
            delay(20_000L)
        }
    }
    val battery = adaptiveProfile?.batteryPercent?.let { "$it %" } ?: "—"
    val storage = adaptiveProfile?.freeStorageBytes?.let { AdaptiveResourcePolicy.formatBytes(it) + " libres" } ?: "Analyse…"
    val network = adaptiveProfile?.networkTransport ?: "Analyse…"
    val ramAvailable = adaptiveProfile?.availableRamBytes?.let { AdaptiveResourcePolicy.formatBytes(it) } ?: "Analyse…"
    val pulse by rememberInfiniteTransition(label = "core").animateFloat(
        initialValue = .94f, targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1700), RepeatMode.Reverse), label = "pulse"
    )
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            OutlinedButton(
                onClick = { if (voiceListening) stopVoice() else startVoice() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(if (voiceListening) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (voiceListening) "ARRÊTER L'ÉCOUTE VOCALE" else "ACTIVER L'ASSISTANT VOCAL")
            }
            Text(
                if (voiceListening) "Écoute visible · « ORION, réveille-toi » · veille automatique après 60 s sans demande."
                else "Micro désactivé par défaut. Active-le ici après autorisation; la conversation écrite reste disponible.",
                color = Color.Gray, fontSize = 10.sp
            )
        }
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Column {
                        Text("CENTRE DE COMMANDE", color = Color.LightGray, fontSize = 10.sp, letterSpacing = 2.sp)
                        Text("Bonjour. Je suis ORION.", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Interface tactique personnelle", color = theme.accent.copy(alpha = .8f), fontSize = 12.sp)
                    }
                }
                StatusDot(theme.accent, modelLoaded)
            }
        }
        item {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(
                Brush.verticalGradient(listOf(theme.panel, theme.bg))
            ).border(1.dp, theme.accent.copy(alpha = .55f), RoundedCornerShape(28.dp)).padding(22.dp),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(178.dp).scale(pulse), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val c = Offset(size.width/2, size.height/2)
                            for (i in 0..2) drawCircle(theme.accent.copy(alpha = .16f - i*.035f), radius = size.minDimension*(.46f-i*.11f), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
                            drawCircle(Brush.radialGradient(listOf(theme.accent.copy(alpha=.45f), theme.accent.copy(alpha=.05f), Color.Transparent), center=c, radius=size.minDimension*.38f), radius=size.minDimension*.38f, center=c)
                            drawCircle(theme.accent, radius=size.minDimension*.055f, center=c)
                            drawCircle(theme.accent.copy(alpha=.8f), radius=size.minDimension*.22f, center=c, style = androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx()))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("ORION", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                            Text("CORE", color = theme.accent, fontSize = 9.sp, letterSpacing = 3.sp)
                        }
                    }
                    Text("SYSTÈME ${if (modelLoaded) "IA CHARGÉE" else "LOCAL DISPONIBLE"}", color = theme.accent, fontSize = 11.sp, letterSpacing = 1.5.sp)
                    Text("Le moteur génératif nécessite un modèle GGUF valide.", color = Color.LightGray, fontSize = 10.sp, textAlign = TextAlign.Center)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("RAM LIBRE", ramAvailable, theme, Modifier.weight(1f))
                StatCard("BATTERIE", battery, theme, Modifier.weight(1f))
                StatCard("STOCKAGE", storage, theme, Modifier.weight(1f))
                StatCard("RÉSEAU", network, theme, Modifier.weight(1f))
            }
        }
        item {
            val p = adaptiveProfile
            val detail = if (p == null) "Analyse des ressources de l'appareil…" else buildString {
                append(p.deviceName).append(" • ").append(p.cpuModel ?: p.cpuArchitecture).append(" • ")
                    .append(p.logicalProcessors).append(" threads\n")
                append("RAM totale : ").append(AdaptiveResourcePolicy.formatBytes(p.totalRamBytes))
                    .append(" • disponible : ").append(AdaptiveResourcePolicy.formatBytes(p.availableRamBytes)).append("\n")
                append("Stockage : ").append(AdaptiveResourcePolicy.formatBytes(p.totalStorageBytes))
                    .append(" total • ").append(AdaptiveResourcePolicy.formatBytes(p.freeStorageBytes)).append(" libre\n")
                append("Batterie : ").append(p.batteryPercent?.let { "$it %" } ?: "inconnue")
                    .append(" • ").append(if (p.charging == true) "en charge" else if (p.charging == false) "sur batterie" else "charge inconnue").append("\n")
                append("GPU : ").append(p.gpuRenderer ?: "non identifié")
                    .append(" • NPU : ").append(p.npuStatus).append("\n")
                append("Thermique : ").append(p.thermalStatus)
                    .append(" • économie d'énergie : ").append(if (p.powerSaveMode == true) "active" else if (p.powerSaveMode == false) "inactive" else "inconnu")
                    .append("\nMode conseillé : ").append(AdaptiveResourcePolicy.recommendMode(p).label)
                append("\nRuntime GGUF actuel : CPU")
            }
            InfoPanel(theme, "PROFIL ADAPTATIF", detail)
        }
        item { Text("MODULES ORION", color = theme.accent, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold) }
        items(Page.entries.filter { it != Page.HOME && it.name in visibleModules }) { item ->
            ModuleCard(item, theme) { open(item) }
        }
        item {
            Text("Le contrôle d'applications et les notifications sont facultatifs : ils restent désactivés tant que tu ne les actives pas dans Android.",
                color = Color.Gray, fontSize = 10.sp)
        }
    }
}

@Composable
private fun StatusDot(accent: Color, model: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (model) Color(0xFF54F59B) else accent))
        Spacer(Modifier.width(6.dp))
        Text(if (model) "IA PRÊTE" else "EN ATTENTE", color = Color.LightGray, fontSize = 9.sp)
    }
}
@Composable
private fun StatCard(title: String, value: String, theme: OrionTheme, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(theme.panel).border(1.dp, theme.accent.copy(alpha=.2f), RoundedCornerShape(14.dp)).padding(10.dp)) {
        Text(title, color = Color.Gray, fontSize = 9.sp)
        Text(value, color = theme.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun ModuleCard(page: Page, theme: OrionTheme, onClick: () -> Unit) {
    val icon = when(page) {
        Page.CHAT -> Icons.Default.Chat
        Page.INTELLIGENCE -> Icons.Default.Memory
        Page.DOCUMENTS -> Icons.Default.Folder
        Page.WEB -> Icons.Default.Search
        Page.MEMORY -> Icons.Default.Psychology
        Page.TASKS -> Icons.Default.Alarm
        Page.BACKUPS -> Icons.Default.Backup
        Page.COMMUNICATIONS -> Icons.Default.Message
        Page.EDITOR -> Icons.Default.Tune
        else -> Icons.Default.Settings
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(theme.panel).clickable(onClick=onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint=theme.accent)
        Spacer(Modifier.width(12.dp))
        Text(page.label, Modifier.weight(1f), color=Color.White, fontWeight=FontWeight.SemiBold)
        Icon(Icons.Default.ChevronRight, null, tint=theme.accent)
    }
}

@Composable
private fun ChatScreen(core: OrionCore, theme: OrionTheme, busy: Boolean, setBusy: (Boolean)->Unit, notify:(String)->Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(core.memory.conversationHistory(60)) }
    var latestAnswer by remember { mutableStateOf(messages.lastOrNull { it.startsWith("ORION:") }?.removePrefix("ORION: ") ?: "") }
    var webResults by remember { mutableStateOf(emptyList<WebSearchClient.Result>()) }
    var ttsReady by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val speaker = remember(context) {
        android.speech.tts.TextToSpeech(context) { status ->
            ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS
        }
    }
    LaunchedEffect(speaker, ttsReady) {
        if (ttsReady) {
            val languageStatus = speaker.setLanguage(Locale.FRENCH)
            ttsReady = languageStatus != android.speech.tts.TextToSpeech.LANG_MISSING_DATA &&
                languageStatus != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED
        }
    }
    DisposableEffect(speaker) {
        onDispose {
            runCatching { speaker.stop() }
            runCatching { speaker.shutdown() }
        }
    }


    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CONVERSATION ORION", color=theme.accent, fontWeight=FontWeight.Bold, letterSpacing=2.sp)
                Text(
                    if (core.isModelLoaded()) "Moteur GGUF chargé" else "Mode local de base — importe un modèle dans Intelligence pour la conversation IA avancée",
                    color=Color.LightGray, fontSize=10.sp
                )
            }
            IconButton(onClick = {
                if (latestAnswer.isNotBlank() && ttsReady) {
                    speaker.speak(latestAnswer.take(2500), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "orion_chat_reply")
                } else notify(if (ttsReady) "ORION n'a pas encore de réponse à lire." else "Voix française indisponible ou en cours d'initialisation.")
            }) {
                Icon(Icons.Default.VolumeUp, contentDescription="Lire la dernière réponse", tint=theme.accent)
            }
        }
        if (messages.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
                Text("ORION est prêt.", color=theme.accent, fontSize=20.sp, fontWeight=FontWeight.Bold)
                Text("Écris une demande ici. Pour parler, active l'assistant vocal depuis l'écran d'accueil.", color=Color.LightGray, textAlign=TextAlign.Center, fontSize=12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Exemples : « Quelle heure est-il ? », « Explique la télécommunication », « Souviens-toi que… »", color=Color.Gray, textAlign=TextAlign.Center, fontSize=11.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout=false, contentPadding=PaddingValues(vertical=8.dp)) {
                items(messages) { line ->
                    val isUser = line.startsWith("MOI:")
                    SelectionContainer {
                        Text(
                            line,
                        Modifier.fillMaxWidth().padding(vertical=5.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (isUser) theme.panel.copy(alpha=.72f) else theme.panel)
                            .padding(12.dp),
                        color=if(isUser) Color.White else theme.accent, fontSize=13.sp
                        )
                    }
                }
            }
        }
        if (webResults.isNotEmpty()) {
            OutlinedButton(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    setBusy(true)
                    scope.launch {
                        val count = withContext(Dispatchers.IO) { core.rememberResearchResults(webResults) }
                        webResults = emptyList()
                        setBusy(false)
                        notify(if (count > 0) "${count} résultat(s) Web enregistré(s) dans la mémoire Connaissances." else "Aucun résultat n'a dépassé le seuil de pertinence.")
                    }
                }
            ) {
                Text("ENREGISTRER ${webResults.size} RÉSULTAT(S) WEB DANS LA MÉMOIRE")
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(
                value=text, onValueChange={ text=it }, modifier=Modifier.weight(1f),
                placeholder={Text("Écris à ORION…")}, enabled=!busy,
                colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=theme.accent, cursorColor=theme.accent)
            )
            IconButton(enabled=text.isNotBlank() && !busy, onClick={
                val prompt=text.trim()
                text=""
                messages = messages + "MOI: $prompt"
                setBusy(true)
                scope.launch {
                    try {
                        val (answer, foundResults) = withContext(Dispatchers.IO) {
                            val reply = core.respond(prompt)
                            reply to core.latestResearchResults()
                        }
                        latestAnswer = answer
                        webResults = foundResults
                        messages = core.memory.conversationHistory(60)
                        if (messages.none { it.startsWith("ORION:") && it.endsWith(answer) }) {
                            messages = messages + "ORION: $answer"
                        }
                        notify("Réponse ORION reçue.")
                    } catch (error: Exception) {
                        val answer = "Je n'ai pas pu traiter cette demande : ${error.message ?: "erreur interne"}. Réessaie."
                        latestAnswer = answer
                        messages = messages + "ORION: $answer"
                        notify("Une erreur est survenue pendant la réponse.")
                    } finally {
                        setBusy(false)
                    }
                }
            }) {
                Icon(Icons.Default.Send, contentDescription="Envoyer à ORION", tint=theme.accent)
            }
        }
    }
}



@Composable
private fun TranslatorScreen(theme: OrionTheme, busy: Boolean, setBusy: (Boolean) -> Unit, notify: (String) -> Unit) {
    var direction by remember { mutableStateOf(com.orion.assistant.core.OfflineTranslator.Direction.EN_TO_FR) }
    var sourceText by remember { mutableStateOf("") }
    var translatedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Le modèle sera téléchargé lors de la première traduction. Ensuite, le module pourra fonctionner hors ligne.") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("TRADUCTEUR NEURONAL", color = theme.accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text("Traduction locale anglais ↔ français", color = Color.LightGray, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { direction = com.orion.assistant.core.OfflineTranslator.Direction.EN_TO_FR; translatedText = "" }, modifier = Modifier.weight(1f)) { Text("EN → FR") }
            Button(onClick = { direction = com.orion.assistant.core.OfflineTranslator.Direction.FR_TO_EN; translatedText = "" }, modifier = Modifier.weight(1f)) { Text("FR → EN") }
        }
        OutlinedTextField(
            value = sourceText, onValueChange = { sourceText = it; translatedText = "" },
            modifier = Modifier.fillMaxWidth(), label = { Text(if (direction == com.orion.assistant.core.OfflineTranslator.Direction.EN_TO_FR) "Texte anglais" else "Texte français") },
            minLines = 4, maxLines = 8
        )
        Button(onClick = {
            setBusy(true)
            status = "Préparation du modèle et traduction…"
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { com.orion.assistant.core.OfflineTranslator.translate(sourceText, direction) }
                }
                result.onSuccess { translatedText = it; status = "Traduction terminée sur l'appareil." }
                    .onFailure { status = "Traduction impossible : ${it.message ?: "erreur inconnue"}" }
                setBusy(false)
                notify(status)
            }
        }, enabled = sourceText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) { Text("TRADUIRE") }
        OutlinedButton(onClick = {
            setBusy(true)
            status = "Traduction lexicale hors ligne…"
            scope.launch {
                val source = if (direction == com.orion.assistant.core.OfflineTranslator.Direction.EN_TO_FR)
                    TranslationLanguage.ENGLISH else TranslationLanguage.FRENCH
                val target = if (source == TranslationLanguage.ENGLISH)
                    TranslationLanguage.FRENCH else TranslationLanguage.ENGLISH
                val result = withContext(Dispatchers.IO) {
                    runCatching { OrionTranslationService().translate(sourceText, source, target) }
                }
                result.onSuccess {
                    translatedText = it.text
                    status = if (it.quality == com.orion.assistant.core.TranslationQuality.DICTIONARY_PARTIAL)
                        "Dictionnaire local partiel · couverture ${(it.coverage * 100).toInt()} % · vérifie le contexte."
                    else "Aucune correspondance hors ligne suffisante. Utilise le traducteur neuronal."
                }.onFailure { status = "Traduction locale impossible : ${it.message}" }
                setBusy(false)
                notify(status)
            }
        }, enabled = sourceText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
            Text("TRADUCTION LEXICALE SANS INTERNET")
        }
        Text("RÉSULTAT", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        SelectionContainer {
            Text(translatedText.ifBlank { "La traduction apparaîtra ici." },
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.panel).padding(14.dp),
                color = if (translatedText.isBlank()) Color.Gray else Color.White, fontSize = 14.sp)
        }
        Text(status, color = Color.LightGray, fontSize = 10.sp)
        Text("Le modèle anglais/français est fourni par Google ML Kit. Son téléchargement initial nécessite Internet et des services Google Play compatibles. Une fois téléchargé, la traduction est effectuée localement.", color = Color.Gray, fontSize = 10.sp)
    }
}


@Composable
private fun IntelligenceScreen(
    core: OrionCore,
    theme: OrionTheme,
    loaded: Boolean,
    busy: Boolean,
    pick: () -> Unit,
    pickLibrary: () -> Unit,
    exportArchive: () -> Unit,
    importArchive: () -> Unit,
    activate: (String) -> Unit,
    declare: (String, String, Int, Set<com.orion.assistant.core.ModelTask>) -> Unit,
    load: () -> Unit,
    unload: () -> Unit
) {
    var libraryEntries by remember {
        mutableStateOf(emptyList<com.orion.assistant.core.ModelCatalogEntry>())
    }
    var rejectedCount by remember { mutableIntStateOf(0) }
    var inventoryWarning by remember { mutableStateOf("") }
    var editingEntry by remember { mutableStateOf<com.orion.assistant.core.ModelCatalogEntry?>(null) }
    var declaredName by remember { mutableStateOf("") }
    var declaredContext by remember { mutableStateOf("640") }
    var declaredTasks by remember { mutableStateOf("GENERAL_CHAT") }
    var declarationError by remember { mutableStateOf("") }

    if (editingEntry != null) {
        AlertDialog(
            onDismissRequest = { editingEntry = null; declarationError = "" },
            title = { Text("DÉCLARER LES CAPACITÉS DU MODÈLE") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ces capacités sont des déclarations locales, pas une certification indépendante.", fontSize = 11.sp)
                    OutlinedTextField(declaredName, { declaredName = it }, label = { Text("Nom d'affichage") }, singleLine = true)
                    OutlinedTextField(declaredContext, { declaredContext = it.filter(Char::isDigit) }, label = { Text("Contexte maximal (tokens)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField(declaredTasks, { declaredTasks = it.uppercase(Locale.ROOT) }, label = { Text("Tâches séparées par virgules") })
                    Text("Valeurs : GENERAL_CHAT, REASONING, CODING, TRANSLATION, SUMMARIZATION, VISION, AUDIO, EMBEDDINGS", color = Color.Gray, fontSize = 9.sp)
                    if (declarationError.isNotBlank()) Text(declarationError, color = Color(0xFFFFB454), fontSize = 10.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val rawTasks = declaredTasks.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val parsed = rawTasks.mapNotNull { raw ->
                        runCatching { com.orion.assistant.core.ModelTask.valueOf(raw) }.getOrNull()
                    }.toSet()
                    val contextTokens = declaredContext.toIntOrNull()
                    if (rawTasks.isEmpty() || parsed.size != rawTasks.size || contextTokens == null || contextTokens !in 256..131072 || declaredName.isBlank()) {
                        declarationError = "Nom, contexte et tâches valides obligatoires."
                    } else {
                        val selected = editingEntry!!
                        declare(selected.id, declaredName.trim(), contextTokens, parsed)
                        editingEntry = null
                        declarationError = ""
                    }
                }) { Text("ENREGISTRER") }
            },
            dismissButton = { TextButton(onClick = { editingEntry = null; declarationError = "" }) { Text("ANNULER") } }
        )
    }

    LaunchedEffect(busy) {
        if (!busy) {
            val result = withContext(Dispatchers.IO) { runCatching { core.modelLibrary.scan() } }
            result.onSuccess {
                libraryEntries = it.entries
                rejectedCount = it.rejectedFiles.size
                inventoryWarning = if (it.truncated) "Inventaire partiel : limite de sécurité atteinte." else ""
            }.onFailure {
                inventoryWarning = "Inventaire indisponible : ${it.message}"
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MOTEUR D'INTELLIGENCE", color=theme.accent, fontWeight=FontWeight.Bold, letterSpacing=2.sp)
        InfoPanel(theme, "Moteur natif", if(core.isNativeRuntimeAvailable()) "Bibliothèque JNI détectée" else "Bibliothèque JNI non disponible dans ce build")
        InfoPanel(theme, "Modèle actif", core.models.activeFile()?.let { "${it.name} • ${it.length()/(1024*1024)} Mo" } ?: "Aucun modèle actif")
        InfoPanel(theme, "État du moteur", if(loaded) "Modèle chargé" else "Non chargé")

        Button(onClick=pick, enabled=!busy, modifier=Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FileOpen,null); Spacer(Modifier.width(8.dp)); Text("IMPORTER ET REMPLACER LE MODÈLE ACTIF")
        }
        Button(onClick=pickLibrary, enabled=!busy, modifier=Modifier.fillMaxWidth()) {
            Icon(Icons.Default.LibraryAdd,null); Spacer(Modifier.width(8.dp)); Text("AJOUTER À LA BIBLIOTHÈQUE (SANS REMPLACER)")
        }
        OutlinedButton(onClick=exportArchive, enabled=!busy && libraryEntries.isNotEmpty(), modifier=Modifier.fillMaxWidth()) {
            Text("EXPORTER LA BIBLIOTHÈQUE • SAUVEGARDE PORTABLE")
        }
        OutlinedButton(onClick=importArchive, enabled=!busy, modifier=Modifier.fillMaxWidth()) {
            Text("RESTAURER UNE SAUVEGARDE ORION")
        }
        Button(onClick=load, enabled=!busy && core.models.activeFile()!=null && !loaded, modifier=Modifier.fillMaxWidth()) {
            Text("CHARGER LE MODÈLE ACTIF")
        }
        OutlinedButton(onClick=unload, enabled=loaded && !busy, modifier=Modifier.fillMaxWidth()) {
            Text("DÉCHARGER LE MODÈLE")
        }

        HorizontalDivider(color=theme.accent.copy(alpha=.35f))
        Text("BIBLIOTHÈQUE LOCALE • ${libraryEntries.size} MODÈLE(S)", color=theme.accent, fontWeight=FontWeight.Bold)
        Text("Les modèles ajoutés ici sont conservés séparément. Les sauvegardes ZIP contiennent les GGUF vérifiés et leurs déclarations; elles peuvent être transférées vers un autre appareil ORION. L'activation copie une version vérifiée vers le slot actif.", color=Color.LightGray, fontSize=11.sp)
        if (rejectedCount > 0) Text("$rejectedCount fichier(s) ignoré(s) : format, taille, intégrité ou métadonnées invalides.", color=Color(0xFFFFB454), fontSize=11.sp)
        if (inventoryWarning.isNotBlank()) Text(inventoryWarning, color=Color(0xFFFFB454), fontSize=11.sp)

        LazyColumn(
            modifier=Modifier.weight(1f, fill=false),
            verticalArrangement=Arrangement.spacedBy(8.dp)
        ) {
            items(libraryEntries, key = { it.id }) { entry ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(theme.panel).padding(12.dp),
                    verticalArrangement=Arrangement.spacedBy(5.dp)
                ) {
                    Text(entry.displayName, color=theme.accent, fontWeight=FontWeight.Bold, fontSize=13.sp)
                    Text("${entry.fileBytes / (1024 * 1024)} Mo • ${entry.family} • ${entry.quantization}", color=Color.White, fontSize=11.sp)
                    Text("Capacités déclarées : ${entry.tasks.joinToString()} • Licence : ${entry.licenseId}", color=Color.LightGray, fontSize=10.sp)
                    Text("SHA-256 vérifié • ${entry.id}", color=Color.Gray, fontSize=9.sp)
                    OutlinedButton(
                        onClick = {
                            editingEntry = entry
                            declaredName = entry.displayName
                            declaredContext = entry.maxContextTokens.toString()
                            declaredTasks = entry.tasks.joinToString(",")
                            declarationError = ""
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("DÉCLARER / MODIFIER LES SPÉCIALITÉS") }
                    Button(
                        onClick = { activate(entry.id) },
                        enabled = !busy && (!loaded || core.models.activeFile()?.name != entry.fileName),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ACTIVER CE MODÈLE") }
                }
            }
        }
        Text("ORION peut sélectionner automatiquement un modèle dont les tâches déclarées correspondent à la demande. Un seul GGUF est chargé à la fois; les déclarations de spécialités ne certifient pas les performances.", color=Color.Gray, fontSize=10.sp)
    }
}

@Composable
private fun WebSearchScreen(
    theme: OrionTheme,
    query: String,
    onQuery: (String) -> Unit,
    results: List<WebSearchClient.Result>,
    error: String,
    busy: Boolean,
    search: () -> Unit,
    open: (String) -> Unit,
    save: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("RECHERCHE INTERNET", color = theme.accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text("La requête est envoyée à un moteur Web lorsque tu appuies sur Rechercher. ORION n'effectue aucune recherche en arrière-plan.", color = Color.LightGray, fontSize = 11.sp)
        OutlinedTextField(
            value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(),
            label = { Text("Que veux-tu rechercher ?") }, singleLine = true
        )
        Button(onClick = search, enabled = !busy && query.trim().length >= 2, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Search, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("RECHERCHER")
        }
        if (error.isNotBlank()) Text(error, color = theme.accent, fontSize = 12.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results) { result ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.panel)
                    .clickable { open(result.url) }.padding(13.dp)) {
                    Text(result.title, color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (result.snippet.isNotBlank()) Text(result.snippet, color = Color.White, fontSize = 12.sp)
                    Text(result.url, color = Color.LightGray, fontSize = 9.sp, maxLines = 2)
                    Text("Source : ${result.providerId} · pertinence ${(result.relevance * 100).toInt()} %",
                        color = Color.Gray, fontSize = 9.sp)
                }
            }
        }
        if (results.isNotEmpty()) {
            OutlinedButton(onClick = save, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("ENREGISTRER LES RÉSULTATS PERTINENTS DANS LA MÉMOIRE")
            }
        }
    }
}

@Composable
private fun DocumentsScreen(
    theme: OrionTheme,
    busy: Boolean,
    extraction: OrionDocumentExtraction?,
    selectedChunkIds: Set<String>,
    ocrEnabled: Boolean,
    onOcrChange: (Boolean) -> Unit,
    pick: () -> Unit,
    toggleChunk: (String) -> Unit,
    saveSelected: () -> Unit,
    chat: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("BIBLIOTHÈQUE DOCUMENTAIRE", color = theme.accent, fontWeight = FontWeight.Bold)
        Text("TXT · MD · CSV · HTML · JSON · DOCX · ODT · PDF", color = Color.LightGray, fontSize = 11.sp)
        Text("Le document est traité localement. Aucun contenu n'est envoyé à un service externe.", color = Color.Gray, fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("OCR local pour les PDF scannés", color = Color.White, fontSize = 12.sp)
                Text("Désactivé par défaut; peut prendre du temps sur les documents longs.", color = Color.Gray, fontSize = 10.sp)
            }
            Switch(checked = ocrEnabled, onCheckedChange = onOcrChange, enabled = !busy)
        }
        Button(onClick = pick, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(8.dp)); Text("IMPORTER UN DOCUMENT")
        }
        if (extraction != null) {
            HorizontalDivider(color = theme.accent.copy(alpha = .35f))
            Text(extraction.fileName, color = theme.accent, fontWeight = FontWeight.Bold)
            Text("État : ${extraction.status} · Format : ${extraction.format} · Langue estimée : ${extraction.language}",
                color = Color.LightGray, fontSize = 10.sp)
            if (extraction.warnings.isNotEmpty()) {
                extraction.warnings.forEach { Text(it, color = Color(0xFFFFB454), fontSize = 10.sp) }
            }
            if (extraction.status == DocumentExtractionStatus.EXTRACTED) {
                Text("${extraction.chunks.size} extrait(s) disponibles · ${selectedChunkIds.size} sélectionné(s)",
                    color = Color.White, fontSize = 11.sp)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(extraction.chunks, key = { it.id }) { chunk ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(theme.panel).padding(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Checkbox(
                                checked = chunk.id in selectedChunkIds,
                                onCheckedChange = { toggleChunk(chunk.id) },
                                enabled = !busy
                            )
                            Column(Modifier.weight(1f)) {
                                Text("EXTRAIT ${chunk.index + 1}", color = theme.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(chunk.text.take(520), color = Color.White, fontSize = 11.sp)
                                Text("SHA-256 : ${chunk.fingerprint.take(16)}…", color = Color.Gray, fontSize = 8.sp)
                            }
                        }
                    }
                }
                Button(onClick = saveSelected, enabled = !busy && selectedChunkIds.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()) {
                    Text("ENREGISTRER LES EXTRAITS SÉLECTIONNÉS")
                }
            } else {
                Text("Aucun extrait n'a été ajouté à la mémoire.", color = Color.Gray, fontSize = 11.sp)
            }
        } else {
            Text("Aucun document sélectionné.", color = Color.Gray, fontSize = 11.sp)
        }
        OutlinedButton(onClick = chat, modifier = Modifier.fillMaxWidth()) {
            Text("POSER UNE QUESTION DANS LE CHAT")
        }
    }
}

@Composable
private fun MemoryScreen(core:OrionCore, theme:OrionTheme, content:String, refresh:()->Unit, clear:()->Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    var personalMemoryEnabled by remember { mutableStateOf(core.memory.isPersonalMemoryEnabled()) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Effacer la mémoire ORION ?") },
            text = { Text("Cette action supprimera les souvenirs locaux enregistrés par ORION. Elle ne peut pas être annulée.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; clear() }) { Text("EFFACER") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ANNULER") } }
        )
    }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("MÉMOIRE PERSONNELLE LOCALE", color=theme.accent, fontWeight=FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mémorisation personnelle", color=Color.White, fontSize=13.sp)
                Text("ORION conserve les faits uniquement lorsque tu lui demandes explicitement de les retenir.", color=Color.Gray, fontSize=10.sp)
            }
            Switch(checked=personalMemoryEnabled, onCheckedChange={ enabled ->
                personalMemoryEnabled = enabled
                core.memory.setPersonalMemoryEnabled(enabled)
            })
        }
        Text("Commande : « Souviens-toi que… ». Les identifiants, codes, données de paiement, données médicales et identifiants personnels sensibles sont refusés. Les souvenirs sont chiffrés localement.", color=Color.LightGray, fontSize=11.sp)
        Button(onClick=refresh, modifier=Modifier.fillMaxWidth()) { Text("ACTUALISER LA MÉMOIRE") }
        Text(content.ifBlank { "Appuie sur Actualiser pour consulter les souvenirs stockés localement." }, color=Color.White, fontSize=12.sp)
        OutlinedButton(onClick={ confirmClear = true }, modifier=Modifier.fillMaxWidth()) { Text("EFFACER LA MÉMOIRE") }
        Text("La suppression exige une confirmation explicite. Désactiver la mémorisation n'efface pas les souvenirs déjà enregistrés.", color=Color.Gray, fontSize=10.sp)
    }
}

@Composable
private fun TasksScreen(context:Context, theme:OrionTheme, reminders:List<Triple<Int,String,Long>>, refresh:()->Unit) {
    var title by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("30") }
    var error by remember { mutableStateOf("") }
    var routineInterval by remember { mutableStateOf("60") }
    var routines by remember { mutableStateOf(runCatching { OrionAutomationScheduler(context).all() }.getOrDefault(emptyList())) }
    fun refreshRoutines() {
        runCatching { OrionAutomationScheduler(context).all() }
            .onSuccess { routines = it }
            .onFailure { error = "Routines indisponibles : ${it.message ?: "fichier non valide"}" }
    }
    LaunchedEffect(context) {
        while (true) {
            delay(30_000L)
            refreshRoutines()
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item { Text("RAPPELS LOCAUX", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(title, {title=it}, Modifier.fillMaxWidth(), label={Text("Titre du rappel")}) }
        item { OutlinedTextField(minutes, {minutes=it.filter(Char::isDigit)}, Modifier.fillMaxWidth(), label={Text("Dans combien de minutes ?")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number)) }
        item {
            Button(onClick={
                runCatching {
                    ReminderScheduler(context).schedule((System.currentTimeMillis()%Int.MAX_VALUE).toInt().coerceAtLeast(1), title, minutes.toLong())
                    title=""; error="Rappel programmé."; refresh()
                }.onFailure { error=it.message ?: "Erreur" }
            }, enabled=title.isNotBlank() && (minutes.toLongOrNull() ?: 0L)>0, modifier=Modifier.fillMaxWidth()) { Text("PROGRAMMER") }
        }
        items(reminders) { (id,name,time) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                Text("• $name — ${SimpleDateFormat("dd/MM HH:mm",Locale.FRANCE).format(Date(time))}", Modifier.weight(1f), color=Color.White, fontSize=12.sp)
                TextButton(onClick={ ReminderScheduler(context).cancel(id); refresh() }) { Text("ANNULER", color=theme.accent) }
            }
        }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.35f)); Spacer(Modifier.height(4.dp)); Text("ROUTINES AUTOMATIQUES", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { Text("ORION peut vérifier périodiquement l'état de l'appareil ou du moteur IA. Ces routines sont locales, en lecture seule et ne chargent jamais un modèle en arrière-plan.", color=Color.LightGray, fontSize=12.sp) }
        item { OutlinedTextField(routineInterval, { routineInterval=it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label={Text("Intervalle en minutes (15 à 525600)")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number)) }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp), modifier=Modifier.fillMaxWidth()) {
                Button(onClick={
                    runCatching { OrionAutomationScheduler(context).create("device.status", routineInterval.toLong()) }
                        .onSuccess { error="Routine de surveillance appareil créée."; refreshRoutines() }
                        .onFailure { error=it.message ?: "Création impossible." }
                }, modifier=Modifier.weight(1f), enabled=(routineInterval.toLongOrNull() ?: 0L) in 15L..525600L) { Text("ÉTAT APPAREIL") }
                Button(onClick={
                    runCatching { OrionAutomationScheduler(context).create("model.status", routineInterval.toLong()) }
                        .onSuccess { error="Routine de surveillance IA créée."; refreshRoutines() }
                        .onFailure { error=it.message ?: "Création impossible." }
                }, modifier=Modifier.weight(1f), enabled=(routineInterval.toLongOrNull() ?: 0L) in 15L..525600L) { Text("ÉTAT IA") }
            }
        }
        item { Text(error, color=theme.accent, fontSize=12.sp) }
        items(routines, key={it.id}) { rule ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.panel).padding(12.dp)) {
                Text(if(rule.skillId=="device.status") "Surveillance de l'appareil" else "Surveillance du moteur IA", color=Color.White, fontWeight=FontWeight.Bold)
                Text("Toutes les ${rule.intervalMinutes} minutes · ${if(rule.enabled) "activée" else "en pause"}", color=Color.LightGray, fontSize=11.sp)
                if(rule.lastRunEpochMillis!=null) {
                    Text("Dernière vérification : ${SimpleDateFormat("dd/MM HH:mm",Locale.FRANCE).format(Date(rule.lastRunEpochMillis))}", color=Color.LightGray, fontSize=10.sp)
                    if(rule.lastResult.isNotBlank()) Text(rule.lastResult, color=Color.White, fontSize=11.sp)
                } else Text("Première vérification en attente.", color=Color.Gray, fontSize=10.sp)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Activer", Modifier.weight(1f), color=Color.White, fontSize=12.sp)
                    Switch(checked=rule.enabled, onCheckedChange={ enabled ->
                        OrionAutomationScheduler(context).setEnabled(rule.id, enabled); refreshRoutines()
                    })
                    TextButton(onClick={ OrionAutomationScheduler(context).delete(rule.id); refreshRoutines() }) { Text("SUPPRIMER", color=theme.accent) }
                }
            }
        }
        item { Text("Limites Android : WorkManager respecte les fenêtres d'exécution du système et peut différer une vérification si la batterie est faible ou si Android impose des restrictions.", color=Color.Gray, fontSize=10.sp) }
    }
}


@Composable
private fun SkillsScreen(
    core: OrionCore,
    theme: OrionTheme,
    busy: Boolean,
    selectedDocument: OrionDocumentExtraction?,
    setBusy: (Boolean) -> Unit,
    refreshReminders: () -> Unit,
    notify: (String) -> Unit
) {
    var memoryQuery by remember { mutableStateOf("") }
    var webQuery by remember { mutableStateOf("") }
    var speechText by remember { mutableStateOf("") }
    var memorySubject by remember { mutableStateOf("") }
    var memoryContent by remember { mutableStateOf("") }
    var reminderTitle by remember { mutableStateOf("") }
    var reminderDelay by remember { mutableStateOf("30") }
    var reminderId by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("Les actions de modification demandent une confirmation explicite.") }
    var skillDefinitions by remember { mutableStateOf(core.skillDefinitions()) }
    var skillGrants by remember { mutableStateOf(skillDefinitions.associate { it.id to core.isSkillGranted(it.id) }) }
    var skillTriggers by remember { mutableStateOf(skillDefinitions.associate { it.id to it.triggers.joinToString(" | ") }) }
    var configPassphrase by remember { mutableStateOf("") }
    var configBundle by remember { mutableStateOf("") }
    var auditExport by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun refreshSkills() {
        skillDefinitions = core.skillDefinitions()
        skillGrants = skillDefinitions.associate { it.id to core.isSkillGranted(it.id) }
        skillTriggers = skillDefinitions.associate { it.id to it.triggers.joinToString(" | ") }
    }

    fun invoke(skillId: String, arguments: Map<String, String>) {
        setBusy(true)
        scope.launch {
            output = withContext(Dispatchers.IO) {
                runCatching { core.requestSkill(skillId, arguments) }
                    .getOrElse { "Compétence indisponible : ${it.message ?: it.javaClass.simpleName}" }
            }
            if (skillId == "reminder.create" || skillId == "reminder.cancel") refreshReminders()
            setBusy(false)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item { Text("CATALOGUE DES COMPÉTENCES", color=theme.accent, fontWeight=FontWeight.Bold, letterSpacing=1.sp) }
        item { Text("Les recherches sont en lecture seule. Toute modification locale passe par une confirmation. Les capacités non raccordées restent bloquées.", color=Color.LightGray, fontSize=12.sp) }

        item { Text("GESTION DES COMPÉTENCES", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { Text("Active ou désactive chaque compétence, personnalise ses phrases de déclenchement et accorde ou retire son autorisation locale. Une confirmation ponctuelle reste nécessaire pour toute modification.", color=Color.LightGray, fontSize=11.sp) }
        items(skillDefinitions, key={it.id}) { skill ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.panel).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(skill.name, color=Color.White, fontWeight=FontWeight.Bold, fontSize=12.sp)
                        Text(skill.id + " · " + skill.risk.name, color=Color.Gray, fontSize=10.sp)
                    }
                    Switch(checked=skill.enabled, onCheckedChange={ enabled ->
                        runCatching { core.setSkillEnabled(skill.id, enabled); refreshSkills() }
                            .onFailure { output="Modification impossible : ${it.message}" }
                    })
                }
                OutlinedTextField(
                    value=skillTriggers[skill.id].orEmpty(),
                    onValueChange={ value -> skillTriggers = skillTriggers + (skill.id to value.take(2400)) },
                    modifier=Modifier.fillMaxWidth(),
                    label={ Text("Déclencheurs (séparés par |)") },
                    minLines=1
                )
                OutlinedButton(onClick={
                    runCatching {
                        core.setSkillTriggers(skill.id, skillTriggers[skill.id].orEmpty().split("|").map { it.trim() })
                        refreshSkills()
                        output="Déclencheurs enregistrés pour ${skill.name}."
                    }.onFailure { output="Déclencheurs refusés : ${it.message}" }
                }, modifier=Modifier.fillMaxWidth()) { Text("ENREGISTRER LES DÉCLENCHEURS") }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Autorisation locale", Modifier.weight(1f), color=Color.White, fontSize=11.sp)
                    Switch(checked=skillGrants[skill.id] == true, onCheckedChange={ granted ->
                        runCatching {
                            if (granted) core.grantSkill(skill.id) else core.revokeSkill(skill.id)
                            refreshSkills()
                        }.onFailure { output="Autorisation impossible : ${it.message}" }
                    })
                }
            }
        }
        item { Text("TRANSFERT SIGNÉ DES CONFIGURATIONS", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(configPassphrase, { configPassphrase=it.take(256) }, Modifier.fillMaxWidth(), label={Text("Phrase secrète (12 à 256 caractères)")}, visualTransformation=PasswordVisualTransformation()) }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp), modifier=Modifier.fillMaxWidth()) {
                OutlinedButton(onClick={
                    runCatching { configBundle=core.exportSkillConfiguration(configPassphrase.toCharArray()); output="Configuration exportée. Copie le bloc ci-dessous et conserve-le en lieu sûr." }
                        .onFailure { output="Export refusé : ${it.message}" }
                }, enabled=configPassphrase.length in 12..256, modifier=Modifier.weight(1f)) { Text("EXPORTER") }
                OutlinedButton(onClick={
                    runCatching { core.importSkillConfiguration(configBundle, configPassphrase.toCharArray()); refreshSkills(); output="Configuration importée après vérification de sa signature." }
                        .onFailure { output="Import refusé : ${it.message}" }
                }, enabled=configPassphrase.length in 12..256 && configBundle.isNotBlank(), modifier=Modifier.weight(1f)) { Text("IMPORTER") }
            }
        }
        item { OutlinedTextField(configBundle, { configBundle=it.take(256*1024) }, Modifier.fillMaxWidth(), label={Text("Bloc de configuration signé")}, minLines=3) }
        item { Text("HISTORIQUE PRIVÉ", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedButton(onClick={ auditExport=core.exportSkillHistory(500) }, modifier=Modifier.fillMaxWidth()) { Text("EXPORTER L'HISTORIQUE (500 ÉVÉNEMENTS MAX.)") } }
        if (auditExport.isNotBlank()) item { SelectionContainer { Text(auditExport, color=Color.LightGray, fontSize=10.sp) } }
        item { Text("ÉDITEUR DES COMPÉTENCES", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { Text("Active ou désactive une compétence, gère son autorisation persistante et personnalise ses déclencheurs. Les capacités et niveaux de risque restent verrouillés.", color=Color.LightGray, fontSize=11.sp) }
        items(skillDefinitions, key = { it.id }) { skill ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(skill.name, color=Color.White, fontWeight=FontWeight.Bold)
                        Text(skill.id + " · " + skill.capability.name + " · " + skill.risk.name, color=Color.LightGray, fontSize=9.sp)
                    }
                    Switch(checked=skill.enabled, onCheckedChange={ value ->
                        runCatching { core.setSkillEnabled(skill.id, value); refreshSkills() }
                            .onFailure { output = "Modification refusée : " + (it.message ?: "erreur") }
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(if (skillGrants[skill.id] == true) "Autorisation accordée" else "Autorisation retirée", color=Color.LightGray, fontSize=11.sp, modifier=Modifier.weight(1f))
                    Switch(checked=skillGrants[skill.id] == true, onCheckedChange={ value ->
                        runCatching { if (value) core.grantSkill(skill.id) else core.revokeSkill(skill.id); refreshSkills() }
                            .onFailure { output = "Autorisation refusée : " + (it.message ?: "erreur") }
                    })
                }
                OutlinedTextField(value=skillTriggers[skill.id] ?: "", onValueChange={ value -> skillTriggers = skillTriggers + (skill.id to value) }, modifier=Modifier.fillMaxWidth(), label={ Text("Déclencheurs séparés par |") })
                OutlinedButton(onClick={
                    runCatching { core.setSkillTriggers(skill.id, (skillTriggers[skill.id] ?: "").split("|").map { it.trim() }); refreshSkills(); output = "Déclencheurs enregistrés." }
                        .onFailure { output = "Déclencheurs refusés : " + (it.message ?: "erreur") }
                }, modifier=Modifier.fillMaxWidth()) { Text("ENREGISTRER LES DÉCLENCHEURS") }
            }
        }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("CONFIGURATION SIGNÉE", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(configPassphrase, { configPassphrase=it }, Modifier.fillMaxWidth(), label={ Text("Phrase secrète (12 caractères minimum)") }, visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation()) }
        item { OutlinedButton(onClick={
            runCatching { configBundle = core.exportSkillConfiguration(configPassphrase.toCharArray()); output = "Configuration exportée et signée. Copie le bundle ci-dessous." }
                .onFailure { output = "Export refusé : " + (it.message ?: "erreur") }
        }, enabled=configPassphrase.length >= 12, modifier=Modifier.fillMaxWidth()) { Text("EXPORTER LA CONFIGURATION SIGNÉE") } }
        item { OutlinedTextField(configBundle, { configBundle=it }, Modifier.fillMaxWidth(), label={ Text("Bundle à importer / exporter") }, minLines=3) }
        item { OutlinedButton(onClick={
            runCatching { core.importSkillConfiguration(configBundle, configPassphrase.toCharArray()); refreshSkills(); output = "Configuration importée après vérification de signature." }
                .onFailure { output = "Import refusé : " + (it.message ?: "erreur") }
        }, enabled=configPassphrase.length >= 12 && configBundle.isNotBlank(), modifier=Modifier.fillMaxWidth()) { Text("VÉRIFIER ET IMPORTER") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("HISTORIQUE DES COMPÉTENCES", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedButton(onClick={ auditExport = core.exportSkillHistory(100) }, modifier=Modifier.fillMaxWidth()) { Text("CHARGER LES 100 DERNIÈRES EXÉCUTIONS") } }
        item { SelectionContainer { Text(auditExport.ifBlank { "Aucun historique chargé. Les journaux ne conservent pas les valeurs des arguments, uniquement leurs noms." }, color=Color.LightGray, fontSize=10.sp) } }
        item { Text("MÉMOIRE", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(memoryQuery, {memoryQuery=it}, Modifier.fillMaxWidth(), label={Text("Mots à rechercher")}) }
        item { Button(onClick={invoke("memory.search", mapOf("query" to memoryQuery))}, enabled=!busy && memoryQuery.length>=2, modifier=Modifier.fillMaxWidth()) { Text("RECHERCHER DANS LA MÉMOIRE") } }
        item { OutlinedTextField(memorySubject, {memorySubject=it}, Modifier.fillMaxWidth(), label={Text("Sujet à mémoriser")}) }
        item { OutlinedTextField(memoryContent, {memoryContent=it}, Modifier.fillMaxWidth(), minLines=2, label={Text("Information à conserver")}) }
        item { OutlinedButton(onClick={invoke("memory.save_explicit", mapOf("subject" to memorySubject, "content" to memoryContent))}, enabled=!busy && memorySubject.isNotBlank() && memoryContent.isNotBlank(), modifier=Modifier.fillMaxWidth()) { Text("ENREGISTRER APRÈS CONFIRMATION") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("DOCUMENT SÉLECTIONNÉ", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { Text(selectedDocument?.let { "Document prêt : ${it.fileName} (${it.chunks.size} extrait(s))" } ?: "Aucun document analysé. Utilise d'abord l'écran Documents.", color=Color.LightGray, fontSize=11.sp) }
        item { OutlinedButton(onClick={invoke("document.read_selected", emptyMap())}, enabled=!busy && selectedDocument?.status == DocumentExtractionStatus.EXTRACTED, modifier=Modifier.fillMaxWidth()) { Text("LIRE LE DOCUMENT SÉLECTIONNÉ") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("SYNTHÈSE VOCALE", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(speechText, {speechText=it}, Modifier.fillMaxWidth(), label={Text("Texte à lire (2500 caractères max)")}, minLines=2) }
        item { OutlinedButton(onClick={invoke("voice.speak", mapOf("text" to speechText))}, enabled=!busy && speechText.isNotBlank() && speechText.length<=2500, modifier=Modifier.fillMaxWidth()) { Text("LIRE À VOIX HAUTE") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("RECHERCHE WEB", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(webQuery, {webQuery=it}, Modifier.fillMaxWidth(), label={Text("Sujet de recherche")}) }
        item { Button(onClick={invoke("web.search", mapOf("query" to webQuery))}, enabled=!busy && webQuery.length>=2, modifier=Modifier.fillMaxWidth()) { Text("RECHERCHER SUR LE WEB") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("RAPPELS", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(reminderTitle, {reminderTitle=it}, Modifier.fillMaxWidth(), label={Text("Titre du rappel")}) }
        item { OutlinedTextField(reminderDelay, {reminderDelay=it.filter(Char::isDigit)}, Modifier.fillMaxWidth(), label={Text("Délai en minutes")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number)) }
        item { OutlinedButton(onClick={invoke("reminder.create", mapOf("title" to reminderTitle, "delay_minutes" to reminderDelay))}, enabled=!busy && reminderTitle.isNotBlank() && (reminderDelay.toLongOrNull() ?: 0L) in 1L..525600L, modifier=Modifier.fillMaxWidth()) { Text("CRÉER LE RAPPEL") } }
        item { OutlinedTextField(reminderId, {reminderId=it.filter(Char::isDigit)}, Modifier.fillMaxWidth(), label={Text("Identifiant du rappel à annuler")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number)) }
        item { OutlinedButton(onClick={invoke("reminder.cancel", mapOf("reminder_id" to reminderId))}, enabled=!busy && (reminderId.toIntOrNull() ?: 0)>0, modifier=Modifier.fillMaxWidth()) { Text("ANNULER LE RAPPEL") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("APPLICATIONS", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(packageName, {packageName=it}, Modifier.fillMaxWidth(), label={Text("Nom de paquet Android exact")}, placeholder={Text("com.exemple.application")}) }
        item { OutlinedButton(onClick={invoke("app.open", mapOf("package_name" to packageName))}, enabled=!busy && packageName.isNotBlank(), modifier=Modifier.fillMaxWidth()) { Text("OUVRIR APRÈS CONFIRMATION") } }
        item { HorizontalDivider(color=theme.accent.copy(alpha=.3f)); Text("CONFIRMATION EN ATTENTE", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { OutlinedTextField(confirmation, {confirmation=it}, Modifier.fillMaxWidth(), label={Text("Écris « je confirme » ou « non »")}) }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick={
                    setBusy(true)
                    scope.launch {
                        output = withContext(Dispatchers.IO) { core.resolveSkillConfirmation(confirmation) }
                        confirmation=""
                        refreshReminders()
                        setBusy(false)
                    }
                }, enabled=!busy && confirmation.isNotBlank(), modifier=Modifier.weight(1f)) { Text("VALIDER") }
                OutlinedButton(onClick={
                    core.cancelPendingSkill()
                    confirmation=""
                    output="Action annulée. Rien n'a été exécuté."
                }, enabled=!busy, modifier=Modifier.weight(1f)) { Text("ANNULER") }
            }
        }
        item { Text("RÉSULTAT", color=theme.accent, fontWeight=FontWeight.Bold) }
        item { SelectionContainer { Text(output, color=Color.White, fontSize=12.sp) } }
        item { Text("La lecture porte uniquement sur le dernier document explicitement sélectionné et analysé. La synthèse vocale utilise le moteur TTS Android configuré sur l'appareil.", color=Color.Gray, fontSize=10.sp) }
    }
}

@Composable
private fun CommunicationsScreen(context:Context, theme:OrionTheme) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text("ORION COMMUNICATIONS", color=theme.accent, fontWeight=FontWeight.Bold, letterSpacing=1.sp)
        Text("Espace isolé. ORION ouvre l'application de messagerie choisie par l'utilisateur ; aucun SMS n'est lu ou envoyé sans action explicite.", color=Color.LightGray, fontSize=12.sp)
        Button(onClick={
            val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            runCatching { context.startActivity(intent) }
        }, modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Sms,null); Spacer(Modifier.width(8.dp)); Text("OUVRIR LA MESSAGERIE ANDROID") }
        OutlinedButton(onClick={
            val intent=Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            runCatching { context.startActivity(intent) }
        }, modifier=Modifier.fillMaxWidth()) { Text("NOUVEAU MESSAGE (APPLICATION ANDROID)") }
    }
}

@Composable
private fun EditorScreen(theme:OrionTheme, themes:List<OrionTheme>, selected:String, choose:(String)->Unit,
    visible:Set<String>, update:(Set<String>)->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("ÉDITEUR VISUEL ORION", color=theme.accent, fontWeight=FontWeight.Bold)
        Text("Choisis un thème puis active les modules visibles sur le tableau de bord.", color=Color.LightGray, fontSize=12.sp)
        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item { Text("THÈMES", color=theme.accent, modifier=Modifier.padding(top=12.dp)) }
            items(themes) { item ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(item.panel).clickable { choose(item.name) }.padding(14.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(item.accent))
                    Spacer(Modifier.width(12.dp))
                    Text(item.name, Modifier.weight(1f), color=Color.White)
                    if(item.name==selected) Icon(Icons.Default.Check,null,tint=item.accent)
                }
            }
            item { Text("MODULES DU HUD", color=theme.accent, modifier=Modifier.padding(top=12.dp)) }
            items(Page.entries.filter { it!=Page.HOME }) { item ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(item.label, Modifier.weight(1f), color=Color.White)
                    Switch(checked=item.name in visible, onCheckedChange={ on -> update(if(on) visible+item.name else visible-item.name) })
                }
            }
        }
    }
}

@Composable
private fun SettingsScreenOrion(context:Context, theme:OrionTheme, editor:()->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("RÉGLAGES ET AUTORISATIONS", color=theme.accent, fontWeight=FontWeight.Bold)
        InfoPanel(theme, "Confidentialité", "Les fonctions système avancées sont optionnelles.")
        Button(onClick=editor, modifier=Modifier.fillMaxWidth()) { Text("PERSONNALISER L'INTERFACE") }
        OutlinedButton(onClick={ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier=Modifier.fillMaxWidth()) { Text("CONFIGURER L'ACCESSIBILITÉ ANDROID") }
        OutlinedButton(onClick={ context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, modifier=Modifier.fillMaxWidth()) { Text("CONFIGURER L'ACCÈS AUX NOTIFICATIONS") }
        InfoPanel(theme, "Pilotage des applications", "L'accès Accessibilité, activé manuellement dans Android, permet à ORION d'ouvrir des applications et d'interagir avec les éléments visibles compatibles. Certaines applications et certains écrans sécurisés peuvent bloquer ces actions.")
        InfoPanel(theme, "Confidentialité numérique", "Aucune connexion universelle à tous tes comptes n'est possible. Chaque service doit être relié séparément, de préférence par son API ou son écran officiel de consentement. ORION ne doit jamais demander ni mémoriser tes mots de passe ou codes de validation.")
        Text("N'active ces accès que si tu comprends leur portée. Ils ne sont pas nécessaires au chat local, à la mémoire ou aux documents.", color=Color.Gray, fontSize=10.sp)
    }
}

@Composable
private fun InfoPanel(theme:OrionTheme, title:String, detail:String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(theme.panel).padding(14.dp)) {
        Text(title, color=theme.accent, fontWeight=FontWeight.Bold, fontSize=12.sp)
        Text(detail, color=Color.White, fontSize=12.sp)
    }
}
