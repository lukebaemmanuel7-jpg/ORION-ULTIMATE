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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.orion.assistant.core.OrionCore
import com.orion.assistant.core.ReminderScheduler
import com.orion.assistant.core.WebSearchClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    DOCUMENTS("DOCUMENTS"), WEB("RECHERCHE WEB"), MEMORY("MÉMOIRE"), VAULT("BIBLIOTHÈQUE ORION_DATA"), TASKS("RAPPELS"),
    COMMUNICATIONS("COMMUNICATIONS"), TRANSLATOR("TRADUCTEUR EN/FR"), DICTIONARY("DICTIONNAIRES"), EDITOR("ÉDITEUR"), TERMUX("CONNEXION TERMUX"), SETTINGS("RÉGLAGES")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(6, 17, 31)
        window.navigationBarColor = android.graphics.Color.rgb(6, 17, 31)
        val core = OrionCore.get(applicationContext)
        com.orion.assistant.core.OrionKnowledgeEvolutionScheduler.schedule(applicationContext)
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
    var documentCount by remember { mutableIntStateOf(0) }
    var memoryText by remember { mutableStateOf("") }
    var webResults by remember { mutableStateOf<List<WebSearchClient.Result>>(emptyList()) }
    var webQuery by remember { mutableStateOf("") }
    var webError by remember { mutableStateOf("") }
    var vaultQuery by remember { mutableStateOf("") }
    var pendingVaultPassphrase by remember { mutableStateOf("") }
    var pendingDictionaryLanguage by remember { mutableStateOf("fr") }
    var vaultResults by remember { mutableStateOf(emptyList<com.orion.assistant.core.OrionDataVault.KnowledgeEntry>()) }
    val webSearchClient = remember { WebSearchClient() }
    val knowledgeRepository = remember { com.orion.assistant.core.OrionKnowledgeRepository(context, core.dataVault, core.documents) }
    val termuxBridgeClient = remember { com.orion.assistant.core.TermuxBridgeClient(context) }
    var reminders by remember { mutableStateOf(ReminderScheduler(context).pending()) }
    var visibleModules by remember {
        mutableStateOf(prefs.getStringSet("visible_modules", Page.entries.map { it.name }.toSet())?.toSet() ?: emptySet())
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // Microphone global : disponible depuis l'accueil et tous les autres écrans.
    var globalVoiceBusy by remember { mutableStateOf(false) }
    var globalTtsReady by remember { mutableStateOf(false) }
    val globalTts = remember(context) {
        android.speech.tts.TextToSpeech(context) { status ->
            globalTtsReady = status == android.speech.tts.TextToSpeech.SUCCESS
        }
    }
    LaunchedEffect(globalTts, globalTtsReady) {
        if (globalTtsReady) {
            val result = globalTts.setLanguage(Locale.FRENCH)
            globalTtsReady = result != android.speech.tts.TextToSpeech.LANG_MISSING_DATA &&
                result != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED
        }
    }
    DisposableEffect(globalTts) {
        onDispose {
            runCatching { globalTts.stop() }
            runCatching { globalTts.shutdown() }
        }
    }
    val globalSpeechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty().trim()
            if (spoken.isBlank()) {
                notice = "Aucune parole reconnue. Rapproche-toi du microphone et réessaie."
            } else {
                globalVoiceBusy = true
                notice = "ORION traite : ${spoken.take(90)}"
                scope.launch {
                    val answer = withContext(Dispatchers.IO) { runCatching { core.respond(spoken) } }
                        .getOrElse { "Je n'ai pas pu traiter cette demande : ${it.message ?: "erreur interne"}." }
                    notice = answer.take(180)
                    if (globalTtsReady) {
                        globalTts.speak(answer.take(1800), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "orion_global_voice")
                    }
                    globalVoiceBusy = false
                }
            }
        } else if (result.resultCode != android.app.Activity.RESULT_CANCELED) {
            notice = "Le service de reconnaissance vocale Android a échoué. Vérifie qu'un service vocal français est installé."
        }
    }
    val globalMicPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Parle à ORION en français")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { globalSpeechLauncher.launch(request) }
                .onFailure { notice = "Impossible d'ouvrir la reconnaissance vocale : ${it.message ?: "service absent"}." }
        } else {
            notice = "Autorisation du microphone refusée. Active Microphone pour ORION dans les paramètres Android."
        }
    }

    // Restaure le moteur GGUF après une fermeture ou un redémarrage de l'application.
    // Réactive les rappels portables à l'ouverture de l'application, même après une réinstallation.
    LaunchedEffect(core) {
        val portableSettings = withContext(Dispatchers.IO) { core.dataVault.readUiPreferences() }
        portableSettings?.let { saved ->
            themeName = saved.theme.takeIf { name -> themes.any { it.name == name } } ?: "JARVIS"
            visibleModules = saved.visibleModules.intersect(Page.entries.map { it.name }.toSet())
        }
        withContext(Dispatchers.IO) { ReminderScheduler(context).restorePending() }
        reminders = ReminderScheduler(context).pending()
    }

    // Le chargement se fait hors du thread UI et seulement si un modèle existe.
    LaunchedEffect(core) {
        if (!core.isModelLoaded()) {
            busy = true
            val restored = runCatching {
                withContext(Dispatchers.IO) {
                    // Après réinstallation, la copie privée peut manquer : ORION_DATA reste la source durable.
                    core.models.restoreFromVault(core.dataVault)
                    if (core.models.activeFile() == null) return@withContext false
                    val blockReason = core.modelLoadBlockReason()
                    if (blockReason != null) throw IllegalStateException(blockReason)
                    core.loadActiveModel()
                }
            }.getOrElse {
                notice = it.message ?: "Le moteur n'a pas pu être restauré."
                false
            }
            modelLoaded = restored || core.isModelLoaded()
            if (modelLoaded) notice = "Moteur ORION restauré depuis son stockage durable."
            busy = false
        }
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                notice = runCatching {
                    withContext(Dispatchers.IO) {
                        // Libère le modèle mappé avant de remplacer le fichier actif, même si le nouveau GGUF a la même taille.
                        core.unloadModel()
                        core.models.import(uri)
                        if (!core.dataVault.isConfigured()) {
                            "Modèle GGUF importé pour le moteur local. Connecte ORION_DATA pour en conserver une copie portable."
                        } else {
                            runCatching { core.copyActiveModelToVault() }.fold(
                                onSuccess = { vaultCopy ->
                                    "Modèle GGUF importé et copie durable vérifiée dans ORION_DATA/models : $vaultCopy."
                                },
                                onFailure = { error ->
                                    "Modèle GGUF importé localement, mais sa copie durable dans ORION_DATA a échoué : ${error.message ?: "erreur d'accès"}. Réessaie depuis Intelligence."
                                }
                            )
                        }
                    }
                }.getOrElse { "Import impossible : ${it.message}" }
                busy = false
            }
        }
    }
    val vaultTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val connected = core.dataVault.attachTree(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            if (connected) {
                busy = true
                scope.launch {
                    val restoredModel = withContext(Dispatchers.IO) {
                        runCatching { core.models.restoreFromVault(core.dataVault) }.getOrNull()
                    }
                    notice = if (restoredModel != null) {
                        "ORION_DATA connecté. Le modèle GGUF durable a été restauré dans le cache privé."
                    } else {
                        "Dossier ORION_DATA connecté et structure vérifiée."
                    }
                    busy = false
                }
            } else {
                notice = "Connexion du dossier impossible. Vérifie les autorisations Android."
            }
        }
    }
    val backupDestinationPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { destinationUri: Uri? ->
        val sourceUri = core.dataVault.configuredTreeUri()
        if (destinationUri != null && sourceUri != null) {
            busy = true
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        com.orion.assistant.core.OrionDataBackup(context).exportEncryptedTree(sourceUri, destinationUri, pendingVaultPassphrase.toCharArray())
                    }
                }
                notice = result.fold(
                    { "Sauvegarde chiffrée créée : ${it.bytes / 1024} Ko. ${if (it.excludedPaths.isEmpty()) "Aucun dossier exclu." else "Éléments exclus : ${it.excludedPaths.joinToString()} À copier séparément pour conserver les modèles GGUF."} Conserve ta phrase secrète." },
                    { "Sauvegarde impossible : ${it.message}" }
                )
                pendingVaultPassphrase = ""
                busy = false
            }
        } else {
            pendingVaultPassphrase = ""
        }
    }
    val backupArchivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { archiveUri: Uri? ->
        val rootUri = core.dataVault.configuredTreeUri()
        if (archiveUri != null && rootUri != null) {
            busy = true
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        com.orion.assistant.core.OrionDataBackup(context).importEncryptedArchive(rootUri, archiveUri, pendingVaultPassphrase.toCharArray())
                    }
                }
                notice = result.fold(
                    { "Restauration terminée : ${it.importedFiles} fichier(s) ajoutés, ${it.renamedFiles} renommé(s) pour préserver les fichiers existants. ${if (it.excludedPaths.isEmpty()) "" else "Non inclus dans cette archive : ${it.excludedPaths.joinToString()}"}" },
                    { "Restauration impossible : ${it.message}" }
                )
                pendingVaultPassphrase = ""
                busy = false
            }
        } else {
            pendingVaultPassphrase = ""
        }
    }

    val scanRootPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val added = knowledgeRepository.registerScanRoot(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            notice = if (added) "Dossier ajouté à l'analyse hebdomadaire. ORION ne lira que ce dossier autorisé."
                else "Impossible d'enregistrer l'autorisation de ce dossier."
        }
    }
    val dictionaryPackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { knowledgeRepository.importDictionaryPack(uri, pendingDictionaryLanguage) } }
                notice = result.fold({ "$it entrée(s) ajoutée(s) au dictionnaire ORION." }, { "Import du dictionnaire impossible : ${it.message}" })
                busy = false
            }
        }
    }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = true
            scope.launch {
                notice = runCatching {
                    withContext(Dispatchers.IO) { knowledgeRepository.importDocument(uri) }
                }.getOrElse { "Import impossible : ${it.message}" }
                busy = false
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
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (!globalVoiceBusy && !busy) {
                            globalMicPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    icon = {
                        Icon(
                            if (globalVoiceBusy) Icons.Default.GraphicEq else Icons.Default.Mic,
                            contentDescription = "Microphone ORION"
                        )
                    },
                    text = { Text(if (globalVoiceBusy) "ORION RÉPOND…" else "PARLER À ORION") },
                    expanded = true,
                    containerColor = theme.accent,
                    contentColor = Color(0xFF001018)
                )
            },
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
                    Page.HOME -> HomeScreen(
                        context, core, theme, modelLoaded, documentCount, visibleModules,
                        { page = it },
                        {
                            themeName = "JARVIS"
                            prefs.edit().putString("theme", "JARVIS").apply()
                            if (core.dataVault.isConfigured()) runCatching {
                                core.dataVault.saveUiPreferences("JARVIS", visibleModules)
                            }
                            notice = "Interface JARVIS activée."
                        }
                    )
                    Page.CHAT -> ChatScreen(core, theme, busy, { busy = it }, { notice = it })
                    Page.TRANSLATOR -> TranslatorScreen(theme, busy, { busy = it }, { notice = it })
                    Page.INTELLIGENCE -> IntelligenceScreen(core, theme, modelLoaded, busy,
                        { modelPicker.launch(arrayOf("*/*")) },
                        {
                            busy = true
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.loadActiveModel() } }
                                    .getOrElse { notice = it.message ?: "Erreur de chargement du moteur."; false }
                                modelLoaded = result || core.isModelLoaded()
                                if (modelLoaded) notice = "Moteur GGUF chargé."
                                else if (notice.isBlank()) notice = core.modelLoadBlockReason()
                                    ?: "Chargement impossible. Vérifie le modèle GGUF et la mémoire disponible."
                                busy = false
                            }
                        },
                        {
                            core.unloadModel(); modelLoaded = false
                            notice = "Modèle déchargé. Il sera rechargé à la prochaine ouverture d'ORION."
                        })
                    Page.DOCUMENTS -> DocumentsScreen(theme, busy, { documentPicker.launch(arrayOf("*/*")) }, { page = Page.CHAT })
                    Page.WEB -> WebSearchScreen(theme, webQuery, { webQuery = it }, webResults, webError, busy, {
                        val query = webQuery.trim()
                        if (query.length < 2) { webError = "Saisis au moins deux caractères." }
                        else {
                            busy = true
                            webError = ""
                            webResults = emptyList()
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching { webSearchClient.search(query) } }
                                result.onSuccess {
                                    webResults = it
                                    if (it.isNotEmpty() && core.dataVault.isConfigured()) {
                                        val saved = withContext(Dispatchers.IO) {
                                            runCatching { knowledgeRepository.ingestSearchResults(query, it) }.getOrDefault(0)
                                        }
                                        if (saved > 0) notice = "$saved source(s) pertinente(s) ajoutée(s) à la mémoire ORION_DATA."
                                    }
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
                    })
                    Page.DICTIONARY -> DictionaryLibraryScreen(theme, busy) { language ->
                        pendingDictionaryLanguage = language
                        dictionaryPackPicker.launch(arrayOf("text/plain", "text/tab-separated-values", "text/csv", "*/*"))
                    }
                    Page.VAULT -> VaultScreen(
                        core, theme, core.dataVault.isConfigured(), vaultQuery, { vaultQuery = it },
                        vaultResults, { vaultResults = it }, { vaultTreePicker.launch(null) },
                        { password -> pendingVaultPassphrase = password; backupDestinationPicker.launch(null) },
                        { password -> pendingVaultPassphrase = password; backupArchivePicker.launch(arrayOf("application/octet-stream", "*/*")) },
                        {
                            busy = true
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.migrateLegacyDataToVault() } }
                                notice = result.getOrElse { "Migration impossible : ${it.message}" }
                                busy = false
                            }
                        },
                        {
                            busy = true
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.copyActiveModelToVault() } }
                                notice = result.fold({ "Modèle copié dans ORION_DATA/models : $it" }, { "Copie du modèle impossible : ${it.message}" })
                                busy = false
                            }
                        },
                        {
                            busy = true
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.restorePortableReminders() } }
                                notice = result.getOrElse { "Restauration des rappels impossible : ${it.message}" }
                                reminders = ReminderScheduler(context).pending()
                                busy = false
                            }
                        },
                        { word, definition, language ->
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { knowledgeRepository.saveDictionaryEntry(word, definition, language) } }
                                notice = result.fold({ "Entrée de dictionnaire enregistrée : $word" }, { "Enregistrement impossible : ${it.message}" })
                            }
                        },
                        {
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.dataVault.saveUiPreferences(themeName, visibleModules) } }
                                notice = result.fold({ "Préférences sauvegardées dans ORION_DATA : $it" }, { "Sauvegarde des préférences impossible : ${it.message}" })
                            }
                        },
                        {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { core.dataVault.readUiPreferences() }
                                if (result == null) {
                                    notice = "Aucune préférence ORION exportée n'a été trouvée."
                                } else {
                                    themeName = result.theme
                                    visibleModules = result.visibleModules
                                    prefs.edit().putString("theme", result.theme).putStringSet("visible_modules", result.visibleModules).apply()
                                    notice = "Préférences ORION restaurées."
                                }
                            }
                        },
                        { title, category, content ->
                            scope.launch {
                                val result = runCatching { withContext(Dispatchers.IO) { core.dataVault.saveKnowledge(title, category, content) } }
                                notice = result.fold({ "Connaissance enregistrée dans ORION_DATA (ID : $it)." }, { "Enregistrement impossible : ${it.message}" })
                            }
                        }
                    )
                    Page.MEMORY -> MemoryScreen(core, theme, memoryText, {
                        scope.launch { memoryText = withContext(Dispatchers.IO) { core.portableMemorySummary() } }
                    }, {
                        scope.launch {
                            val result = runCatching { withContext(Dispatchers.IO) { core.clearPortableMemory() } }
                            memoryText = result.fold(
                                { "Mémoire ORION_DATA effacée : $it souvenir(s)." },
                                { "Suppression impossible : ${it.message ?: "erreur d'accès à ORION_DATA"}" }
                            )
                        }
                    })
                    Page.TASKS -> TasksScreen(context, theme, reminders) { reminders = ReminderScheduler(context).pending() }
                    Page.COMMUNICATIONS -> CommunicationsScreen(context, theme)
                    Page.EDITOR -> EditorScreen(theme, themes, themeName, { name ->
                        themeName = name
                        prefs.edit().putString("theme", name).apply()
                        if (core.dataVault.isConfigured()) runCatching {
                            core.dataVault.saveUiPreferences(name, visibleModules)
                        }
                    }, visibleModules, { next ->
                        visibleModules = next
                        prefs.edit().putStringSet("visible_modules", next).apply()
                        if (core.dataVault.isConfigured()) runCatching {
                            core.dataVault.saveUiPreferences(themeName, next)
                        }
                    })
                    Page.TERMUX -> TermuxBridgeScreen(theme, termuxBridgeClient, busy, { busy = it }, { notice = it })
                    Page.SETTINGS -> SettingsScreenOrion(
                        context, theme, { page = Page.EDITOR }, { page = Page.VAULT },
                        { scanRootPicker.launch(null) }, { page = Page.TERMUX }, { page = Page.DICTIONARY }, knowledgeRepository.scanRootCount()
                    )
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
    documentCount: Int, visibleModules: Set<String>, open: (Page) -> Unit,
    selectJarvis: () -> Unit
) {
    val manager = remember { context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }
    val mem = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
    val battery = remember {
        (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }
    val storage = remember {
        val stat = StatFs(context.filesDir.absolutePath)
        "${stat.availableBytes / (1024 * 1024)} Mo libres"
    }
    val network = remember {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork
        val caps = active?.let(cm::getNetworkCapabilities)
        when {
            caps == null -> "Hors ligne"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
            else -> "Connecté"
        }
    }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = selectJarvis, modifier = Modifier.weight(1f)) {
                    Text("ACTIVER JARVIS")
                }
                OutlinedButton(onClick = { open(Page.EDITOR) }, modifier = Modifier.weight(1f)) {
                    Text("AUTRES INTERFACES")
                }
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
                StatCard("RAM LIBRE", "${mem.availMem / (1024*1024)} Mo", theme, Modifier.weight(1f))
                StatCard("BATTERIE", "$battery %", theme, Modifier.weight(1f))
                StatCard("STOCKAGE", storage, theme, Modifier.weight(1f))
                StatCard("RÉSEAU", network, theme, Modifier.weight(1f))
            }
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
    var messages by remember { mutableStateOf(core.recentConversationHistory(60)) }
    var latestAnswer by remember { mutableStateOf(messages.lastOrNull { it.startsWith("ORION:") }?.removePrefix("ORION: ") ?: "") }
    var ttsReady by remember { mutableStateOf(false) }
    var wakeListening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val chatWebSearch = remember { WebSearchClient() }
    val chatKnowledgeRepository = remember { com.orion.assistant.core.OrionKnowledgeRepository(context, core.dataVault, core.documents) }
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

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) text = spoken
            else notify("Aucune parole reconnue. Réessaie.")
        } else if (result.resultCode != android.app.Activity.RESULT_CANCELED) {
            notify("La reconnaissance vocale a échoué.")
        }
    }
    val wakePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, VoiceService::class.java).setAction(VoiceService.ACTION_START)
                )
                wakeListening = true
                notify("Écoute continue activée. Dis « ORION, réveille-toi ». L'indicateur Android reste visible.")
            }.onFailure { notify("Impossible de démarrer l'écoute vocale : ${it.message ?: "erreur Android"}.") }
        } else notify("Autorisation du microphone refusée. L'écoute continue reste désactivée.")
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Parle à ORION en français")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { speechLauncher.launch(intent) }
                .onFailure { notify("Reconnaissance vocale indisponible sur cet appareil.") }
        } else notify("Autorisation du microphone refusée. La conversation écrite reste disponible.")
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
        OutlinedButton(
            onClick = {
                if (wakeListening) {
                    context.stopService(Intent(context, VoiceService::class.java))
                    wakeListening = false
                    notify("Écoute continue arrêtée.")
                } else {
                    wakePermission.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(if (wakeListening) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (wakeListening) "ARRÊTER L'ÉCOUTE CONTINUE" else "ACTIVER « ORION RÉVEILLE-TOI »")
        }
        if (messages.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
                Text("ORION est prêt.", color=theme.accent, fontSize=20.sp, fontWeight=FontWeight.Bold)
                Text("Écris ou dicte une demande. Les réponses et l'historique apparaîtront ici.", color=Color.LightGray, textAlign=TextAlign.Center, fontSize=12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Exemples : « Bonjour ORION », « Quelle heure est-il ? », « Souviens-toi que… »", color=Color.Gray, textAlign=TextAlign.Center, fontSize=11.sp)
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
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(enabled=!busy, onClick={
                if (wakeListening) {
                    context.stopService(Intent(context, VoiceService::class.java))
                    wakeListening = false
                }
                microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
            }) {
                Icon(Icons.Default.Mic, contentDescription="Dicter un message", tint=theme.accent)
            }
            OutlinedTextField(
                value=text, onValueChange={ text=it }, modifier=Modifier.weight(1f),
                placeholder={Text("Écris ou dicte à ORION…")}, enabled=!busy,
                colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=theme.accent, cursorColor=theme.accent)
            )
            IconButton(enabled=text.isNotBlank() && !busy, onClick={
                val prompt=text.trim()
                text=""
                messages = messages + "MOI: $prompt"
                setBusy(true)
                scope.launch {
                    try {
                        val answer = withContext(Dispatchers.IO) {
                            if (shouldUseWebForChat(prompt)) {
                                
                                core.archiveConversationRecord("user", prompt)
                                val found = chatWebSearch.search(prompt)
                                val savedSources = if (found.isNotEmpty() && core.dataVault.isConfigured()) {
                                    runCatching { chatKnowledgeRepository.ingestSearchResults(prompt, found) }.getOrDefault(0)
                                } else 0
                                val reply = if (found.isEmpty()) {
                                    "Je n'ai pas trouvé de résultat Web exploitable pour cette question. Vérifie ta connexion ou reformule la recherche."
                                } else {
                                    "Voici les informations trouvées sur le Web :\n\n" +
                                        found.take(4).joinToString("\n\n") { result ->
                                            buildString {
                                                append("• ").append(result.title)
                                                if (result.snippet.isNotBlank()) append("\n").append(result.snippet)
                                                append("\nSource : ").append(result.url)
                                            }
                                        }
                                }
                                
                                core.archiveConversationRecord("assistant", reply)
                                if (savedSources > 0) "$reply\n\n[$savedSources source(s) pertinente(s) conservée(s) dans ORION_DATA.]" else reply
                            } else {
                                core.respond(prompt)
                            }
                        }
                        latestAnswer = answer
                        messages = core.recentConversationHistory(60)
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
        Text("Microphone utilisé uniquement après pression sur le bouton. La dictée dépend du service vocal installé sur Android.", color=Color.Gray, fontSize=9.sp)
    }
}



private fun shouldUseWebForChat(input: String): Boolean {
    val normalized = java.text.Normalizer.normalize(
        input.lowercase(Locale.FRENCH),
        java.text.Normalizer.Form.NFD
    ).replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    // Les commandes locales et personnelles doivent rester hors recherche Web.
    if (listOf(
        "souviens toi", "retiens que", "memorise que", "n oublie pas",
        "oublie ", "ma memoire", "combien de souvenirs", "quelle heure",
        "quelle date", "etat du systeme", "diagnostic"
    ).any { normalized.contains(it) }) return false

    return listOf(
        "qu est ce que", "c est quoi", "c quoi", "explique",
        "definition de", "definis", "qui est", "quelle est",
        "quel est", "comment fonctionne", "comment marche",
        "pourquoi", "ou se trouve", "quand a ete"
    ).any { normalized.startsWith(it) || normalized.contains(" $it") }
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
private fun IntelligenceScreen(core: OrionCore, theme: OrionTheme, loaded:Boolean, busy:Boolean,
    pick:()->Unit, load:()->Unit, unload:()->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text("MOTEUR D'INTELLIGENCE", color=theme.accent, fontWeight=FontWeight.Bold, letterSpacing=2.sp)
        InfoPanel(theme, "Moteur natif", if(core.isNativeRuntimeAvailable()) "Bibliothèque JNI détectée" else "Bibliothèque JNI non disponible dans ce build")
        InfoPanel(theme, "Modèle GGUF", core.models.activeFile()?.let { "${it.name} • ${it.length()/(1024*1024)} Mo" } ?: "Aucun modèle importé")
        InfoPanel(theme, "État", if(loaded) "Modèle chargé" else "Non chargé")
        Button(onClick=pick, modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.FileOpen,null); Spacer(Modifier.width(8.dp)); Text("IMPORTER UN MODÈLE GGUF") }
        Button(onClick=load, enabled=!busy && core.models.activeFile()!=null && !loaded, modifier=Modifier.fillMaxWidth()) { Text("CHARGER LE MODÈLE") }
        OutlinedButton(onClick=unload, enabled=loaded, modifier=Modifier.fillMaxWidth()) { Text("DÉCHARGER LE MODÈLE") }
        Text("Un GGUF volumineux peut dépasser la mémoire disponible de ce téléphone. Commence avec un modèle quantifié léger et ferme les autres applications.", color=Color.LightGray, fontSize=11.sp)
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
    open: (String) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("RECHERCHE INTERNET", color = theme.accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text("Les recherches manuelles enrichissent ORION_DATA. Une veille hebdomadaire peut aussi fonctionner lorsque le réseau est disponible et que la batterie le permet.", color = Color.LightGray, fontSize = 11.sp)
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
                }
            }
        }
    }
}

@Composable
private fun DocumentsScreen(theme:OrionTheme, busy:Boolean, pick:()->Unit, chat:()->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("BIBLIOTHÈQUE DOCUMENTAIRE", color=theme.accent, fontWeight=FontWeight.Bold)
        Text("Importe PDF, DOCX, EPUB, TXT, MD, CSV et HTML. ORION conserve l'original et le texte extrait dans ORION_DATA, puis indexe les connaissances.", color=Color.LightGray)
        Button(onClick=pick, enabled=!busy, modifier=Modifier.fillMaxWidth()) { Text("IMPORTER UN DOCUMENT") }
        OutlinedButton(onClick=chat, modifier=Modifier.fillMaxWidth()) { Text("POSER UNE QUESTION DANS LE CHAT") }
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
            text = { Text("Cette action supprimera les souvenirs enregistrés dans ORION_DATA. Les conversations et les documents ne seront pas supprimés.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; clear() }) { Text("EFFACER") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ANNULER") } }
        )
    }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("MÉMOIRE PORTABLE ORION_DATA", color=theme.accent, fontWeight=FontWeight.Bold)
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
        Text("Commande : « Souviens-toi que… ». Les souvenirs personnels sont conservés dans ORION_DATA. Les identifiants, codes, données de paiement, données médicales et identifiants personnels sensibles sont refusés.", color=Color.LightGray, fontSize=11.sp)
        Text("Attention : ORION_DATA se trouve dans le stockage partagé. Ses fichiers JSON ne sont pas chiffrés individuellement; ne conserve aucun secret et choisis un dossier privé. Les sauvegardes exportées peuvent, elles, être chiffrées.", color=Color(0xFFFFC46B), fontSize=10.sp)
        Button(onClick=refresh, modifier=Modifier.fillMaxWidth()) { Text("ACTUALISER LA MÉMOIRE") }
        Text(content.ifBlank { "Connecte ORION_DATA pour consulter les souvenirs portables." }, color=Color.White, fontSize=12.sp)
        OutlinedButton(onClick={ confirmClear = true }, modifier=Modifier.fillMaxWidth()) { Text("EFFACER LA MÉMOIRE") }
        Text("La suppression exige une confirmation explicite. Désactiver la mémorisation n'efface pas les souvenirs déjà enregistrés.", color=Color.Gray, fontSize=10.sp)
    }
}

@Composable
private fun TasksScreen(context:Context, theme:OrionTheme, reminders:List<Triple<Int,String,Long>>, refresh:()->Unit) {
    var title by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("30") }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("RAPPELS ORION_DATA + LOCAUX", color=theme.accent, fontWeight=FontWeight.Bold)
        OutlinedTextField(title, {title=it}, Modifier.fillMaxWidth(), label={Text("Titre du rappel")})
        OutlinedTextField(minutes, {minutes=it.filter(Char::isDigit)}, Modifier.fillMaxWidth(), label={Text("Dans combien de minutes ?")}, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        Text("Les rappels sont synchronisés dans ORION_DATA lorsque le dossier est connecté; sinon ils restent sur ce téléphone.", color=Color.Gray, fontSize=10.sp)
        Button(onClick={
            runCatching {
                ReminderScheduler(context).schedule((System.currentTimeMillis()%Int.MAX_VALUE).toInt().coerceAtLeast(1), title, minutes.toLong())
                title=""; error="Rappel programmé."; refresh()
            }.onFailure { error=it.message ?: "Erreur" }
        }, enabled=title.isNotBlank() && (minutes.toLongOrNull() ?: 0L)>0, modifier=Modifier.fillMaxWidth()) { Text("PROGRAMMER") }
        Text(error, color=theme.accent, fontSize=12.sp)
        reminders.forEach { (id,name,time) ->
            Text("• $name — ${SimpleDateFormat("dd/MM HH:mm",Locale.FRANCE).format(Date(time))}", color=Color.White, fontSize=12.sp)
        }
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
private fun DictionaryLibraryScreen(theme: OrionTheme, busy: Boolean, importPack: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("BIBLIOTHÈQUE LINGUISTIQUE ORION", color = theme.accent, fontWeight = FontWeight.Bold)
        Text("Importe des packs UTF-8 TSV ou des dictionnaires Kaikki/Wiktextract JSONL (.jsonl.gz). Les packs JSONL sont traités en flux, filtrés par langue et rangés en shards consultables hors ligne dans ORION_DATA.", color = Color.LightGray, fontSize = 12.sp)
        Button(onClick = { importPack("fr") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("IMPORTER DICTIONNAIRE FRANÇAIS") }
        Button(onClick = { importPack("en") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("IMPORTER DICTIONNAIRE ANGLAIS") }
        Button(onClick = { importPack("fr-en") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("IMPORTER TRADUCTION FRANÇAIS ↔ ANGLAIS") }
        Text("Pour les données Kaikki, choisis le fichier .jsonl.gz téléchargé depuis sa page officielle. Les données Wiktionary exigent l'attribution et le respect des licences CC BY-SA / GFDL. L'import ne télécharge pas automatiquement les fichiers.", color = Color.Gray, fontSize = 10.sp)
    }
}

@Composable
private fun TermuxBridgeScreen(
    theme: OrionTheme,
    client: com.orion.assistant.core.TermuxBridgeClient,
    busy: Boolean,
    setBusy: (Boolean) -> Unit,
    notify: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(if (client.isPaired()) "Jeton enregistré. Vérifie le service Termux." else "Non appairé") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ORION ↔ TERMUX BRIDGE", color = theme.accent, fontWeight = FontWeight.Bold)
        Text("Démarre server.py dans Termux, puis saisis le jeton affiché. Le pont est limité à 127.0.0.1 et à une liste d'actions autorisées.", color = Color.LightGray, fontSize = 12.sp)
        OutlinedTextField(value = token, onValueChange = { token = it.take(160) }, modifier = Modifier.fillMaxWidth(), label = { Text("Jeton d'appairage Termux") }, singleLine = true)
        Button(onClick = {
            runCatching { client.savePairingToken(token.trim()) }
                .onSuccess { token = ""; status = "Jeton enregistré. Teste la connexion."; notify(status) }
                .onFailure { status = it.message ?: "Jeton invalide." }
        }, enabled = token.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) { Text("ENREGISTRER LE JETON") }
        OutlinedButton(onClick = {
            setBusy(true)
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching {
                    val health = client.health()
                    val caps = if (client.isPaired()) client.capabilities().optJSONArray("capabilities")?.toString().orEmpty() else ""
                    "Service: ${health.optString("service")} • OK. Capacités: $caps"
                } }
                status = result.getOrElse { "Connexion impossible : ${it.message}" }
                setBusy(false)
                notify(status)
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("TESTER LA CONNEXION") }
        OutlinedButton(onClick = {
         val revoked = client.disconnect()
         status = if (revoked) "Jeton révoqué côté serveur et supprimé localement."
             else "Connexion locale supprimée. Le service Termux était indisponible : exécute orion-bridge-rotate-token dans Termux, puis appaire le nouveau jeton."
         notify(status)
     }, modifier = Modifier.fillMaxWidth()) { Text("DÉCONNECTER / RÉVOQUER") }
        Text(status, color = theme.accent, fontSize = 12.sp)
        Text("Termux reste facultatif. Aucune commande shell arbitraire n'est exposée par le client Android.", color = Color.Gray, fontSize = 10.sp)
    }
}

@Composable
private fun SettingsScreenOrion(
    context:Context, theme:OrionTheme, editor:()->Unit, vault:()->Unit,
    scanDocuments:()->Unit, termux:()->Unit, dictionary:()->Unit, scanRootCount:Int
) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("RÉGLAGES ET AUTORISATIONS", color=theme.accent, fontWeight=FontWeight.Bold)
        InfoPanel(theme, "Confidentialité", "Les fonctions système avancées sont optionnelles.")
        Button(onClick=editor, modifier=Modifier.fillMaxWidth()) { Text("PERSONNALISER L'INTERFACE") }
        OutlinedButton(onClick=vault, modifier=Modifier.fillMaxWidth()) { Text("BIBLIOTHÈQUE ET MÉMOIRE EXTERNE ORION_DATA") }
        OutlinedButton(onClick=scanDocuments, modifier=Modifier.fillMaxWidth()) { Text("AUTORISER UN DOSSIER POUR L'ANALYSE HEBDOMADAIRE") }
        InfoPanel(theme, "Veille documentaire", "$scanRootCount dossier(s) autorisé(s). Analyse hebdomadaire indépendante de la connexion Internet; la veille Web est effectuée si le réseau est disponible.")
        OutlinedButton(onClick=termux, modifier=Modifier.fillMaxWidth()) { Text("CONNECTER ORION À TERMUX") }
        OutlinedButton(onClick=dictionary, modifier=Modifier.fillMaxWidth()) { Text("DICTIONNAIRES FRANÇAIS / ANGLAIS / TRADUCTION") }
        Text("L'analyse hebdomadaire respecte les dossiers explicitement autorisés et les contraintes de batterie/réseau Android.", color=Color.Gray, fontSize=10.sp)
        InfoPanel(theme, "Automatisation des applications", "Désactivée dans cette version. Les prototypes Accessibilité et Notification ne sont pas intégrés au moteur actif; ORION ne demande donc pas ces accès et n'automatise pas les applications tierces.")
        InfoPanel(theme, "Confidentialité numérique", "Aucune connexion universelle à tous tes comptes n'est possible. Chaque service doit être relié séparément, de préférence par son API ou son écran officiel de consentement. ORION ne doit jamais demander ni mémoriser tes mots de passe ou codes de validation.")
        Text("N'active ces accès que si tu comprends leur portée. Ils ne sont pas nécessaires au chat local, à la mémoire ou aux documents.", color=Color.Gray, fontSize=10.sp)
    }
}


@Composable
private fun VaultScreen(
    core: OrionCore,
    theme: OrionTheme,
    configured: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    results: List<com.orion.assistant.core.OrionDataVault.KnowledgeEntry>,
    onResults: (List<com.orion.assistant.core.OrionDataVault.KnowledgeEntry>) -> Unit,
    chooseFolder: () -> Unit,
    exportBackup: (String) -> Unit,
    importBackup: (String) -> Unit,
    migrateLegacy: () -> Unit,
    copyModel: () -> Unit,
    restoreReminders: () -> Unit,
    saveDictionary: (String, String, String) -> Unit,
    saveSettings: () -> Unit,
    restoreSettings: () -> Unit,
    save: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("general") }
    var content by remember { mutableStateOf("") }
    var backupPassphrase by remember { mutableStateOf("") }
    var confirmMigration by remember { mutableStateOf(false) }
    var dictionaryWord by remember { mutableStateOf("") }
    var dictionaryDefinition by remember { mutableStateOf("") }
    var dictionaryLanguage by remember { mutableStateOf("fr") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ORION DATA — MÉMOIRE EXTERNE", color = theme.accent, fontWeight = FontWeight.Bold)
        InfoPanel(theme, "Stockage indépendant", if (configured)
            "Le dossier ORION_DATA est connecté. Les nouvelles connaissances enregistrées ici y seront conservées."
        else "Choisis un dossier dans le stockage du téléphone. ORION y créera son arborescence sans déplacer ni supprimer les données existantes.")
        Button(onClick = chooseFolder, modifier = Modifier.fillMaxWidth()) {
            Text(if (configured) "RECONNECTER / CHANGER LE DOSSIER" else "CHOISIR LE DOSSIER ORION_DATA")
        }
        if (configured) {
            Text("TRANSFERT ET SAUVEGARDE", color = theme.accent, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = backupPassphrase, onValueChange = { backupPassphrase = it },
                label = { Text("Phrase secrète de sauvegarde (10 caractères minimum)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
            )
            OutlinedButton(onClick = { exportBackup(backupPassphrase); backupPassphrase = "" }, enabled = backupPassphrase.length >= 10, modifier = Modifier.fillMaxWidth()) {
                Text("CRÉER UNE SAUVEGARDE CHIFFRÉE")
            }
            OutlinedButton(onClick = { importBackup(backupPassphrase); backupPassphrase = "" }, enabled = backupPassphrase.length >= 10, modifier = Modifier.fillMaxWidth()) {
                Text("RESTAURER UNE SAUVEGARDE CHIFFRÉE")
            }
            Text("Chiffrement AES-256-GCM avec phrase secrète portable. La restauration vérifie ensuite le manifeste SHA-256 et fusionne sans écraser les fichiers existants. Utilise exactement la même phrase secrète sur le nouveau téléphone : ORION ne peut pas la récupérer.", color = Color.LightGray, fontSize = 11.sp)
            OutlinedButton(onClick = { confirmMigration = true }, modifier = Modifier.fillMaxWidth()) {
                Text("COPIER L'ANCIENNE MÉMOIRE VERS ORION_DATA")
            }
            Text("Cette opération copie les souvenirs et conversations locaux vers deux fichiers JSON. La base chiffrée d'origine reste intacte. Les fichiers exportés seront inclus dans les prochaines sauvegardes chiffrées.", color = Color.LightGray, fontSize = 11.sp)
            OutlinedButton(onClick = copyModel, modifier = Modifier.fillMaxWidth()) {
                Text("COPIER LE MODÈLE GGUF ACTIF VERS ORION_DATA")
            }
            Text("Les modèles GGUF volumineux sont conservés séparément et exclus du ZIP de sauvegarde. Pour changer de téléphone, copie le dossier ORION_DATA/models avec le gestionnaire de fichiers, puis importe le fichier GGUF depuis ORION.", color = Color.LightGray, fontSize = 11.sp)
            OutlinedButton(onClick = restoreReminders, modifier = Modifier.fillMaxWidth()) {
                Text("RESTAURER LES RAPPELS DEPUIS ORION_DATA")
            }
            Text("Après avoir restauré une sauvegarde sur un nouveau téléphone, utilise ce bouton pour réactiver les rappels encore à venir. Les identifiants existants ne sont pas remplacés.", color = Color.LightGray, fontSize = 11.sp)
            HorizontalDivider()
            Text("ENREGISTRER UNE CONNAISSANCE", color = theme.accent, fontWeight = FontWeight.Bold)
            OutlinedTextField(title, { title = it }, label = { Text("Titre") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(category, { category = it }, label = { Text("Catégorie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(content, { content = it }, label = { Text("Information à conserver") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Button(onClick = {
                if (title.isNotBlank() && content.isNotBlank()) {
                    save(title, category, content)
                    title = ""; content = ""
                }
            }, enabled = title.isNotBlank() && content.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("ENREGISTRER DANS ORION_DATA")
            }
            HorizontalDivider()
            Text("PRÉFÉRENCES PORTABLES", color = theme.accent, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = saveSettings, modifier = Modifier.fillMaxWidth()) {
                Text("SAUVEGARDER LE THÈME ET LES MODULES")
            }
            OutlinedButton(onClick = restoreSettings, modifier = Modifier.fillMaxWidth()) {
                Text("RESTAURER LE THÈME ET LES MODULES")
            }
            HorizontalDivider()
            Text("DICTIONNAIRE PERSONNEL HORS LIGNE", color = theme.accent, fontWeight = FontWeight.Bold)
            OutlinedTextField(dictionaryWord, { dictionaryWord = it }, label = { Text("Mot ou expression") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(dictionaryLanguage, { dictionaryLanguage = it }, label = { Text("Langue (ex. fr, en)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(dictionaryDefinition, { dictionaryDefinition = it }, label = { Text("Définition ou traduction") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            OutlinedButton(onClick = {
                if (dictionaryWord.isNotBlank() && dictionaryDefinition.isNotBlank()) {
                    saveDictionary(dictionaryWord, dictionaryDefinition, dictionaryLanguage)
                    dictionaryWord = ""; dictionaryDefinition = ""
                }
            }, enabled = dictionaryWord.isNotBlank() && dictionaryDefinition.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("AJOUTER AU DICTIONNAIRE ORION_DATA")
            }
            HorizontalDivider()
            Text("RECHERCHER DANS LA BIBLIOTHÈQUE", color = theme.accent, fontWeight = FontWeight.Bold)
            OutlinedTextField(query, onQuery, label = { Text("Sujet ou mots-clés") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedButton(onClick = {
                scope.launch {
                    val found = withContext(Dispatchers.IO) { core.dataVault.searchKnowledge(query) }
                    onResults(found)
                }
            }, enabled = query.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("RECHERCHER HORS LIGNE")
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results) { item ->
                    InfoPanel(theme, item.title, "${item.category} • ${item.content.take(420)}")
                }
            }
        }
    }
    if (confirmMigration) {
        AlertDialog(
            onDismissRequest = { confirmMigration = false },
            title = { Text("Copier la mémoire locale ?") },
            text = { Text("ORION va copier les souvenirs et l'historique de conversation dans ORION_DATA. Rien ne sera supprimé de la mémoire actuelle. Les fichiers exportés seront lisibles après déchiffrement de la sauvegarde. Continuer uniquement si le dossier choisi est privé.") },
            confirmButton = {
                TextButton(onClick = { confirmMigration = false; migrateLegacy() }) { Text("COPIER") }
            },
            dismissButton = {
                TextButton(onClick = { confirmMigration = false }) { Text("ANNULER") }
            }
        )
    }
}

@Composable
private fun InfoPanel(theme:OrionTheme, title:String, detail:String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(theme.panel).padding(14.dp)) {
        Text(title, color=theme.accent, fontWeight=FontWeight.Bold, fontSize=12.sp)
        Text(detail, color=Color.White, fontSize=12.sp)
    }
}
