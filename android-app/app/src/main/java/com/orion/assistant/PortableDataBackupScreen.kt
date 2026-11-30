package com.orion.assistant

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orion.assistant.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Base64
import java.time.ZoneId

private data class BackupScreenRefresh(
    val schedule: PortableDataBackupSchedule?,
    val runState: PortableDataBackupRunState,
    val dataDirectoryExists: Boolean,
    val snapshotRows: List<String>,
    val retentionSummary: String
)

@Composable
fun PortableDataBackupScreen(context: Context, accent: Color, panel: Color, background: Color) {
    val scheduler = remember(context) { PortableDataBackupWorkScheduler.get(context) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(scheduler.currentSchedule()) }
    var runState by remember { mutableStateOf(scheduler.currentState()) }
    var enabled by remember { mutableStateOf(saved?.enabled ?: false) }
    var cadence by remember { mutableStateOf(saved?.cadence ?: PortableDataBackupCadence.DAILY) }
    var cadenceMenu by remember { mutableStateOf(false) }
    var interval by remember { mutableStateOf((saved?.intervalMinutes ?: 1440L).toString()) }
    var day by remember { mutableStateOf((saved?.dayOfWeekIso ?: 1).toString()) }
    var localTime by remember { mutableStateOf(saved?.localTime ?: "03:00") }
    var zone by remember { mutableStateOf(saved?.zoneId ?: ZoneId.systemDefault().id) }
    var wifiOnly by remember { mutableStateOf(saved?.wifiOnly ?: true) }
    var chargingOnly by remember { mutableStateOf(saved?.chargingOnly ?: false) }
    var minimumBattery by remember { mutableStateOf((saved?.minimumBatteryPercent ?: 25).toString()) }
    var pauseLowMemory by remember { mutableStateOf(saved?.pauseWhenLowMemory ?: true) }
    var maxThermal by remember { mutableStateOf((saved?.maximumThermalSeverity ?: 2).toString()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val textColor = Color(0xFFEAF5FF)
    val muted = Color(0xFF9EB0C2)
    var archivePassphrase by remember { mutableStateOf("") }
    var archiveBusy by remember { mutableStateOf(false) }
    var localSigningIdentity by remember { mutableStateOf("Clé locale indisponible.") }
    var peerPublicKeyBase64 by remember { mutableStateOf("") }
    var peerFingerprint by remember { mutableStateOf("") }
    LaunchedEffect(context) {
        localSigningIdentity = withContext(Dispatchers.IO) {
            runCatching {
                val identity = AndroidPortableDataKeyManager(context).getOrCreateSigningKey()
                "Empreinte SHA-256 : ${identity.keyId}\nClé publique X.509 Base64 :\n${Base64.getEncoder().encodeToString(identity.publicKey.encoded)}"
            }.getOrElse { "Identité de signature indisponible : ${it.message ?: it.javaClass.simpleName}" }
        }
    }
    val exportArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            val secret = archivePassphrase.toCharArray()
            archiveBusy = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val root = context.filesDir.toPath().resolve("data")
                        val keys = AndroidPortableDataKeyManager(context)
                        PortableDataSafBundleAccess(context).exportEncryptedToDocument(
                            root, uri, keys, secret
                        )
                    }
                }
                secret.fill(0.toChar())
                archivePassphrase = ""
                archiveBusy = false
                message = outcome.fold(
                    { "Archive chiffrée exportée : ${it.files} fichier(s)." },
                    { "Export refusé : ${it.message ?: it.javaClass.simpleName}" }
                )
            }
        }
    }
    val importArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val secret = archivePassphrase.toCharArray()
            archiveBusy = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val keys = AndroidPortableDataKeyManager(context)
                        val saf = PortableDataSafBundleAccess(context)
                        val peerId = peerFingerprint.trim().lowercase(Locale.ROOT)
                        if (peerId.isNotEmpty()) {
                            saf.importEncryptedFromDocument(uri, keys, peerId, secret)
                        } else {
                            val localSigning = keys.getOrCreateSigningKey()
                            saf.importEncryptedFromDocument(uri, keys, localSigning.version, secret)
                        }
                    }
                }
                secret.fill(0.toChar())
                archivePassphrase = ""
                archiveBusy = false
                message = outcome.fold(
                    { result -> when (result) {
                        is PortableDataImportResult.Imported -> "Import terminé : ${result.filesPublished} fichier(s)."
                        is PortableDataImportResult.Rejected -> "Import refusé : ${result.reason}."
                    } },
                    { "Import refusé : ${it.message ?: it.javaClass.simpleName}" }
                )
            }
        }
    }

    fun refresh() { saved = scheduler.currentSchedule(); runState = scheduler.currentState() }
    var snapshotRows by remember { mutableStateOf<List<String>>(emptyList()) }
    var retentionSummary by remember { mutableStateOf("Aperçu de rétention indisponible.") }
    var gcPreview by remember { mutableStateOf<PortableDataSnapshotGcPreview?>(null) }
    var gcPreviewNow by remember { mutableStateOf(0L) }
    var gcConfirmOpen by remember { mutableStateOf(false) }
    var dataDirectoryExists by remember {
        mutableStateOf(java.nio.file.Files.isDirectory(context.filesDir.toPath().resolve("data")))
    }

    LaunchedEffect(scheduler) {
        while (true) {
            delay(10_000L)
            val current = withContext(Dispatchers.IO) {
                val root = context.filesDir.toPath()
                val dataExists = java.nio.file.Files.isDirectory(root.resolve("data"),
                    java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                    !java.nio.file.Files.isSymbolicLink(root.resolve("data"))
                val config = scheduler.currentSchedule()
                val summaries = if (java.nio.file.Files.isDirectory(root.resolve(".orion-snapshots"))) {
                    runCatching {
                        val store = PortableDataSnapshotStore(root)
                        store.listSnapshots()?.takeLast(5)?.asReversed()?.map { manifest ->
                            "${manifest.snapshotId.take(8)} • ${manifest.files.size} fichier(s) • ${formatBackupTime(manifest.createdAtEpochMillis)} • MANIFESTE"
                        }.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
                val retention = if (java.nio.file.Files.isDirectory(root.resolve(".orion-snapshots"))) {
                    runCatching {
                        val plan = PortableDataSnapshotPinStore(root).planRetention(
                            maxSnapshots = config?.retentionMaxSnapshots ?: 20,
                            maxRetainedBytes = config?.retentionMaxBytes ?: PortableDataPathPolicy.MAX_BUNDLE_BYTES,
                            keepLatest = config?.retentionKeepLatest ?: 5
                        )
                        "${plan.status} • ${plan.pruneCandidates.size} candidat(s) • ${AdaptiveResourcePolicy.formatBytes(plan.retainedBytes)} retenus • aucune suppression"
                    }.getOrElse { "APERÇU BLOQUÉ : ${it.javaClass.simpleName}" }
                } else "Aucun historique à planifier."
                BackupScreenRefresh(config, scheduler.currentState(), dataExists, summaries, retention)
            }
            saved = current.schedule
            runState = current.runState
            dataDirectoryExists = current.dataDirectoryExists
            snapshotRows = current.snapshotRows
            retentionSummary = current.retentionSummary
        }
    }

    Column(
        Modifier.fillMaxSize().background(background).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("CENTRE DE SAUVEGARDE", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent)
        Text("Planification locale des snapshots de data/. Aucun transfert réseau n'est effectué par cette fonction.",
            color = muted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sauvegarde automatique", color = textColor, fontWeight = FontWeight.SemiBold)
                        Text(if (enabled) "Activée après enregistrement" else "Désactivée", color = muted, fontSize = 11.sp)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                HorizontalDivider(color = accent.copy(alpha = .25f))
                Text("Fréquence", color = accent, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { cadenceMenu = true }) { Text(cadence.name, color = textColor) }
                DropdownMenu(expanded = cadenceMenu, onDismissRequest = { cadenceMenu = false }) {
                    PortableDataBackupCadence.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(when(option) {
                            PortableDataBackupCadence.INTERVAL -> "Intervalle"
                            PortableDataBackupCadence.DAILY -> "Quotidienne"
                            PortableDataBackupCadence.WEEKLY -> "Hebdomadaire"
                        }) }, onClick = { cadence = option; cadenceMenu = false })
                    }
                }
                if (cadence == PortableDataBackupCadence.INTERVAL) {
                    OutlinedTextField(interval, { interval = it }, label = { Text("Intervalle (minutes)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Text("Minimum 15 minutes, maximum 525 600 minutes.", color = muted, fontSize = 10.sp)
                } else {
                    OutlinedTextField(localTime, { localTime = it }, label = { Text("Heure locale (HH:mm)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(zone, { zone = it }, label = { Text("Fuseau IANA (ex. Africa/Kinshasa)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (cadence == PortableDataBackupCadence.WEEKLY) {
                        OutlinedTextField(day, { day = it }, label = { Text("Jour ISO (1=lundi … 7=dimanche)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Import / export portable chiffré", color = accent, fontWeight = FontWeight.SemiBold)
                Text("Le ZIP est signé et protégé par AES-256-GCM. La phrase secrète n'est pas conservée. L'import utilise la clé locale si aucune empreinte de pair n'est fournie; sinon il exige que la clé correspondant à cette empreinte ait été épinglée.",
                    color = muted, fontSize = 11.sp)
                Text("Identité publique de cet appareil (à partager par un canal indépendant) :", color = muted, fontSize = 10.sp)
                SelectionContainer {
                    Text(localSigningIdentity, color = textColor, fontSize = 9.sp)
                }
                HorizontalDivider(color = accent.copy(alpha = .2f))
                Text("Épingler une clé publique de pair", color = accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("Vérifie l'empreinte SHA-256 auprès de l'autre appareil par un canal indépendant avant de l'épingler. Ne fais jamais confiance à une clé reçue uniquement avec l'archive.",
                    color = muted, fontSize = 10.sp)
                OutlinedTextField(
                    value = peerPublicKeyBase64,
                    onValueChange = { peerPublicKeyBase64 = it.take(4096) },
                    label = { Text("Clé publique X.509 encodée en Base64") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = peerFingerprint,
                    onValueChange = { peerFingerprint = it.trim().take(64) },
                    label = { Text("Empreinte SHA-256 (64 caractères hexadécimaux)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    enabled = !archiveBusy && peerPublicKeyBase64.isNotBlank() && peerFingerprint.length == 64,
                    onClick = {
                        archiveBusy = true
                        scope.launch {
                            val pinned = withContext(Dispatchers.IO) {
                                runCatching {
                                    val encoded = Base64.getDecoder().decode(peerPublicKeyBase64.trim())
                                    AndroidPortableDataKeyManager(context).pinTrustedSigningPublicKey(
                                        encoded, peerFingerprint.trim().lowercase(Locale.ROOT)
                                    )
                                }.getOrDefault(false)
                            }
                            archiveBusy = false
                            message = if (pinned) "Clé de pair épinglée après vérification de son empreinte."
                                else "Épinglage refusé : clé, format ou empreinte invalide."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Vérifier et épingler la clé publique") }
                OutlinedTextField(
                    value = archivePassphrase,
                    onValueChange = { archivePassphrase = it.take(1024) },
                    label = { Text("Phrase secrète (12 caractères minimum)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !archiveBusy && archivePassphrase.length >= 12,
                        onClick = { exportArchiveLauncher.launch("ORION-data-encrypted.orionzip") },
                        modifier = Modifier.weight(1f)
                    ) { Text("Exporter chiffré") }
                    OutlinedButton(
                        enabled = !archiveBusy && archivePassphrase.length >= 12,
                        onClick = { importArchiveLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Importer chiffré") }
                }
                if (archiveBusy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent)
                if (message.isNotBlank()) Text(message, color = muted, fontSize = 11.sp)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Conditions d'exécution", color = accent, fontWeight = FontWeight.SemiBold)
                SettingSwitch("Wi-Fi non facturé uniquement", "WorkManager attend un réseau non mesuré; le CORE vérifie ensuite que le transport est bien Wi-Fi.", wifiOnly) { wifiOnly = it }
                SettingSwitch("Téléphone en charge", "Attend que l'état de charge soit confirmé.", chargingOnly) { chargingOnly = it }
                OutlinedTextField(minimumBattery, { minimumBattery = it }, label = { Text("Batterie minimale (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                SettingSwitch("Pause en faible mémoire", "Suspend les captures lorsque la RAM disponible devient trop basse.", pauseLowMemory) { pauseLowMemory = it }
                OutlinedTextField(maxThermal, { maxThermal = it }, label = { Text("Seuil thermique maximal (0 à 6)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    modifier = Modifier.fillMaxWidth())
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Limites et sécurité", color = accent, fontWeight = FontWeight.SemiBold)
                Text("Maximum : 4 096 fichiers et quota du moteur de snapshots. Les sauvegardes créent des objets immuables. Cette interface ne lance aucune suppression automatique.",
                    color = muted, fontSize = 11.sp)
                Text("Source attendue : ${context.filesDir.absolutePath}/data/", color = muted, fontSize = 10.sp)
                Text(if (dataDirectoryExists) "Dossier data/ : DISPONIBLE" else "Dossier data/ : ABSENT — les captures seront refusées.",
                    color = if (dataDirectoryExists) accent else Color(0xFFFFB36B), fontSize = 11.sp)
                Text("Le stockage courant est privé à l'application. L'import/export vers un emplacement choisi est maintenant disponible via SAF sous forme de ZIP signé et chiffré; l'import inter-appareils nécessite une clé publique de pair préalablement épinglée.",
                    color = muted, fontSize = 10.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(enabled = !busy, onClick = {
                busy = true; message = ""
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val now = System.currentTimeMillis()
                            val candidate = PortableDataBackupSchedule(
                                enabled = enabled, cadence = cadence,
                                createdAtEpochMillis = saved?.createdAtEpochMillis ?: now,
                                intervalMinutes = interval.toLongOrNull() ?: -1L,
                                dayOfWeekIso = day.toIntOrNull() ?: -1,
                                localTime = localTime.trim(), zoneId = zone.trim(),
                                wifiOnly = wifiOnly, chargingOnly = chargingOnly,
                                minimumBatteryPercent = minimumBattery.toIntOrNull() ?: -1,
                                pauseWhenLowMemory = pauseLowMemory,
                                maximumThermalSeverity = maxThermal.toIntOrNull() ?: -1,
                                maxEntries = saved?.maxEntries ?: 4096,
                                maxSnapshotBytes = saved?.maxSnapshotBytes ?: PortableDataPathPolicy.MAX_BUNDLE_BYTES,
                                retentionMaxSnapshots = saved?.retentionMaxSnapshots ?: 20,
                                retentionMaxBytes = saved?.retentionMaxBytes ?: PortableDataPathPolicy.MAX_BUNDLE_BYTES,
                                retentionKeepLatest = saved?.retentionKeepLatest ?: 5
                            )
                            // A material schedule edit starts a new cadence window.
                            // Merely reopening and saving an unchanged configuration
                            // keeps its original anchor.
                            val config = if (saved != null &&
                                candidate.copy(createdAtEpochMillis = saved.createdAtEpochMillis) != saved) {
                                candidate.copy(createdAtEpochMillis = now)
                            } else candidate
                            val errors = PortableDataBackupSchedulePlanner.validate(config)
                            if (errors.isNotEmpty()) error(errors.joinToString("\n"))
                            if (!scheduler.configure(config)) error("Impossible d'enregistrer le planning.")
                            config
                        }
                    }
                    result.onSuccess {
                        message = if (it.enabled) "Planning enregistré. WorkManager prendra en charge les exécutions." else "Planning désactivé."
                        refresh()
                    }.onFailure { message = "Configuration refusée : ${it.message}" }
                    busy = false
                }
            }, modifier = Modifier.weight(1f)) { Text("Enregistrer") }
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { scheduler.disable() }
                    message = if (ok) "Sauvegardes automatiques désactivées." else "Impossible de désactiver le planning."
                    enabled = false; refresh(); busy = false
                }
            }) { Text("Désactiver", color = accent) }
        }
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) { scheduler.requestBackupNow() }
                message = if (ok) "Demande de snapshot local envoyée. Les contraintes de sécurité restent actives." else "La demande de sauvegarde n'a pas pu être mise en file."
                busy = false
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Lancer une sauvegarde maintenant") }
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("État du moteur", color = accent, fontWeight = FontWeight.SemiBold)
                Text("Automatique : ${if (saved?.enabled == true) "ACTIVÉ" else "DÉSACTIVÉ"}", color = textColor)
                Text("Dernière tentative : ${formatBackupTime(runState.lastAttemptEpochMillis)}", color = muted, fontSize = 11.sp)
                Text("Dernière réussite : ${formatBackupTime(runState.lastSuccessEpochMillis)}", color = muted, fontSize = 11.sp)
                Text("Échecs consécutifs : ${runState.consecutiveFailures}", color = muted, fontSize = 11.sp)
                Text("Dernier résultat : ${runState.lastResultCode ?: "AUCUN"}", color = muted, fontSize = 11.sp)
                Text("Snapshot : ${runState.lastSnapshotId ?: "AUCUN"}", color = muted, fontSize = 10.sp)
                Text("Aperçu de rétention (sans suppression)", color = accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text(retentionSummary, color = muted, fontSize = 10.sp)
                Text("Nettoyage sécurisé des objets orphelins", color = accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("Le nettoyage ne supprime jamais les manifestes de snapshots. Il exige une chaîne signée, une ancre anti-retour arrière et une confirmation explicite.",
                    color = muted, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val preview = withContext(Dispatchers.IO) {
                                runCatching {
                                    val root = context.filesDir.toPath()
                                    val keys = AndroidPortableDataKeyManager(context)
                                    val trust = keys.createSnapshotSignatureStore(root)
                                    PortableDataSnapshotGcService(root, trust).preview(
                                        nowEpochMillis = now,
                                        maxSnapshots = saved?.retentionMaxSnapshots ?: 20,
                                        maxRetainedSnapshotBytes = saved?.retentionMaxBytes ?: PortableDataPathPolicy.MAX_BUNDLE_BYTES,
                                        keepLatest = saved?.retentionKeepLatest ?: 5
                                    )
                                }
                            }
                            preview.onSuccess {
                                gcPreview = it
                                gcPreviewNow = now
                                message = "${it.status} • ${it.eligibleObjectIds.size} objet(s) candidat(s) • ${AdaptiveResourcePolicy.formatBytes(it.eligibleBytes)}"
                            }.onFailure { message = "Aperçu GC refusé : ${it.message ?: it.javaClass.simpleName}" }
                            busy = false
                        }
                    }) { Text("Prévisualiser le nettoyage", color = accent) }
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val root = context.filesDir.toPath()
                                    val trust = AndroidPortableDataKeyManager(context).createSnapshotSignatureStore(root)
                                    PortableDataSnapshotGcService(root, trust).recoverPendingTransactions()
                                }
                            }
                            message = result.fold({ it.status.name + " • " + it.detail }, { "Récupération bloquée : ${it.message}" })
                            busy = false
                        }
                    }) { Text("Récupérer", color = accent) }
                }
                gcPreview?.let { preview ->
                    Text(preview.detail, color = muted, fontSize = 10.sp)
                    if (preview.status == PortableDataSnapshotGcStatus.READY) {
                        Button(enabled = !busy, onClick = { gcConfirmOpen = true }) {
                            Text("Confirmer le nettoyage…")
                        }
                    }
                }
                Text("Historique récent", color = accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                if (snapshotRows.isEmpty()) Text("Aucun snapshot local détecté.", color = muted, fontSize = 10.sp)
                else snapshotRows.forEach { row -> Text(row, color = muted, fontSize = 10.sp) }
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val verification = withContext(Dispatchers.IO) {
                            runCatching {
                                val store = PortableDataSnapshotStore(context.filesDir.toPath())
                                val recent = store.listSnapshots()?.takeLast(5).orEmpty()
                                recent.map { manifest ->
                                    val valid = store.verifySnapshot(manifest.snapshotId)
                                    "${manifest.snapshotId.take(8)} • ${if (valid) "INTÉGRITÉ OK" else "INTÉGRITÉ EN ÉCHEC"}"
                                }
                            }
                        }
                        verification.onSuccess { rows ->
                            snapshotRows = rows
                            message = if (rows.isEmpty()) "Aucun snapshot à vérifier." else "Vérification terminée pour les ${rows.size} derniers snapshots."
                        }.onFailure { message = "Vérification impossible : ${it.message}" }
                        busy = false
                    }
                }) { Text("Vérifier les 5 derniers", color = accent) }
                TextButton(onClick = { refresh(); message = "État actualisé." }) { Text("Actualiser", color = accent) }
            }
        }
        if (message.isNotBlank()) Text(message, color = if (message.contains("refusée") || message.contains("impossible")) Color(0xFFFFB36B) else accent, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
    }
    val readyPreview = gcPreview?.takeIf {
        gcConfirmOpen && it.status == PortableDataSnapshotGcStatus.READY && !it.confirmationToken.isNullOrBlank()
    }
    if (readyPreview != null) {
        AlertDialog(
            onDismissRequest = { gcConfirmOpen = false },
            title = { Text("Confirmer le nettoyage ORION ?") },
            text = { Text("Cette opération supprimera uniquement ${readyPreview.eligibleObjectIds.size} objet(s) orphelin(s), soit ${AdaptiveResourcePolicy.formatBytes(readyPreview.eligibleBytes)}. Les manifestes et snapshots conservés ne seront pas supprimés. La confirmation est liée à cet aperçu précis.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val selected = readyPreview
                    busy = true
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            runCatching {
                                val root = context.filesDir.toPath()
                                val trust = AndroidPortableDataKeyManager(context).createSnapshotSignatureStore(root)
                                PortableDataSnapshotGcService(root, trust).execute(
                                    selected, selected.confirmationToken!!, gcPreviewNow
                                )
                            }
                        }
                        message = outcome.fold({ "${it.status} • ${it.detail}" }, { "Nettoyage refusé : ${it.message}" })
                        gcConfirmOpen = false
                        gcPreview = null
                        refresh()
                        busy = false
                    }
                }) { Text("Supprimer les objets validés") }
            },
            dismissButton = { TextButton(onClick = { gcConfirmOpen = false }) { Text("Annuler") } }
        )
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color(0xFFEAF5FF), fontSize = 13.sp)
            Text(description, color = Color(0xFF9EB0C2), fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun formatBackupTime(epochMillis: Long?): String = epochMillis?.let {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
} ?: "Jamais"
