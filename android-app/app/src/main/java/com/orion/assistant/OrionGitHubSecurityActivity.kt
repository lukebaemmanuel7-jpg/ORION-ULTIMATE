package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local security console for GitHub credential lifecycle and audit inspection.
 * This screen does not execute repository operations or activate agent access.
 */
class OrionGitHubSecurityActivity : Activity() {
    private lateinit var app: OrionApplication
    private lateinit var status: TextView
    private val auditExportRequestCode = 707

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as OrionApplication
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            setBackgroundColor(0xFF050C19.toInt())
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            text = "ORION  /  SÉCURITÉ GITHUB"
            textSize = 22f
            setTextColor(0xFF00BEFF.toInt())
        }
        status = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFE0EAF2.toInt())
            setPadding(0, dp(16), 0, dp(16))
        }
        body.addView(title)
        body.addView(status)
        body.addView(makeButton("Enregistrer un jeton GitHub") { requestTokenProvisioning() })
        body.addView(makeButton("Révoquer le jeton local") { confirmRevocation() })
        body.addView(makeButton("Consulter le journal de sécurité") { showAudit() })
        body.addView(makeButton("Exporter une copie du journal (JSONL)") { exportAudit() })
        body.addView(makeButton("Pourquoi l'accès agent est désactivé ?") {
            AlertDialog.Builder(this)
                .setTitle("Accès GitHub non activé")
                .setMessage("Le backend, les composants de sécurité, le journal et l'écran de confirmation humaine sont présents. Aucune opération GitHub n'est exposée aux agents. Il reste à compiler et tester le flux, vérifier les permissions du jeton et faire une validation indépendante avant toute activation.")
                .setPositiveButton("Compris", null).show()
        })
        body.addView(makeButton("Retour") { finish() })
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refreshStatus()
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = (8 * resources.displayMetrics.density).toInt()
            }
        }

    private fun requestTokenProvisioning() {
        val input = EditText(this).apply {
            hint = "Jeton à privilèges minimaux"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
        }
        AlertDialog.Builder(this)
            .setTitle("Provisionner le jeton GitHub")
            .setMessage("Utilisez un jeton limité au dépôt ORION-ULTIMATE et aux permissions strictement nécessaires. Ne partagez jamais ce jeton dans une conversation, un ticket ou une mission d'agent.")
            .setView(input)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Chiffrer et enregistrer") { _, _ ->
                val token = input.text?.toString().orEmpty()
                val result = runCatching { app.githubCredentials.storeAccessToken(token) }
                input.text?.clear()
                result.onSuccess {
                    status.text = "Jeton enregistré chiffré dans Android Keystore. L'accès agent reste désactivé."
                }.onFailure {
                    status.text = "Échec du stockage sécurisé. Aucun accès agent n'a été activé."
                }
            }.show()
    }

    private fun confirmRevocation() {
        AlertDialog.Builder(this)
            .setTitle("Révoquer le jeton local ?")
            .setMessage("Le jeton chiffré sera supprimé de cet appareil. Pensez également à révoquer le jeton dans les paramètres GitHub pour l'invalider côté serveur.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Révoquer") { _, _ ->
                val result = runCatching { app.githubCredentials.revoke() }
                status.text = if (result.isSuccess) "Jeton local révoqué. Révoquez-le également côté GitHub." else "Échec de révocation locale."
            }.show()
    }

    private fun showAudit() {
        val lines = runCatching { app.githubAuditFile.readLines().takeLast(100) }
            .getOrElse { emptyList() }
        val message = if (lines.isEmpty()) "Aucun événement enregistré." else lines.joinToString("\n\n")
        AlertDialog.Builder(this)
            .setTitle("Journal local — 100 derniers événements")
            .setMessage(message)
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun exportAudit() {
        if (!app.githubAuditFile.exists()) {
            status.text = "Aucun journal à exporter."
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/x-ndjson"
            putExtra(Intent.EXTRA_TITLE, "orion-github-audit.jsonl")
        }
        startActivityForResult(intent, auditExportRequestCode)
    }

    @Deprecated("Uses the platform document picker for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != auditExportRequestCode || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val result = runCatching {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val output = contentResolver.openOutputStream(uri, "w")
                ?: throw IllegalStateException("destination_unavailable")
            output.use { target ->
                app.githubAuditFile.inputStream().use { source ->
                    val buffer = ByteArray(8_192)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        target.write(buffer, 0, count)
                    }
                    target.flush()
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        result.onSuccess { checksum ->
            status.text = "Copie exportée. SHA-256 : $checksum. Le journal source reste intact."
        }.onFailure {
            status.text = "Échec de l'export. Le journal source reste intact."
        }
    }

    private fun refreshStatus() {
        val configured = !app.githubCredentials.accessToken().isNullOrBlank()
        status.text = buildString {
            append("Dépôt : lukebaemmanuel7-jpg/ORION-ULTIMATE\n")
            append("Jeton local : ").append(if (configured) "provisionné" else "absent").append("\n")
            append("Passerelle : DÉSACTIVÉE POUR LES AGENTS\n")
            append("Journal : ").append(if (app.githubAuditFile.exists()) "${app.githubAuditFile.length()} octets / 1 Mio" else "vide").append("\n")
            append("À capacité atteinte : nouvelles entrées bloquées, aucune suppression automatique.\n")
            append("Dernière vérification : ").append(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
        }
    }
}
