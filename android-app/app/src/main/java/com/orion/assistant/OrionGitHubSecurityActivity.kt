package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.core.OrionGitHubOperation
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

    private fun refreshStatus() {
        val configured = !app.githubCredentials.accessToken().isNullOrBlank()
        status.text = buildString {
            append("Dépôt : lukebaemmanuel7-jpg/ORION-ULTIMATE\n")
            append("Jeton local : ").append(if (configured) "provisionné" else "absent").append("\n")
            append("Passerelle : DÉSACTIVÉE POUR LES AGENTS\n")
            append("Journal : ").append(if (app.githubAuditFile.exists()) "présent" else "vide").append("\n")
            append("Dernière vérification : ").append(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
        }
    }
}
