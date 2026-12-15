package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.content.res.ColorStateList
import com.orion.assistant.core.OrionGitHubAuthorizationPolicy
import com.orion.assistant.core.OrionGitHubOperation
import com.orion.assistant.core.OrionGitHubRequest
import java.util.UUID
import java.util.concurrent.Executors

/** User-operated review gate; not exported and never callable as a model tool. */
class OrionGitHubOperationReviewActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var app: OrionApplication
    private lateinit var operation: Spinner
    private lateinit var branch: EditText
    private lateinit var path: EditText
    private lateinit var patch: EditText
    private lateinit var title: EditText
    private lateinit var body: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as OrionApplication
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val scroll = ScrollView(this)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(0xFF050C19.toInt())
        }
        form.addView(TextView(this).apply {
            text = "ORION / EXAMEN D'OPÉRATION GITHUB"
            textSize = 20f
            setTextColor(0xFF00BEFF.toInt())
        })
        form.addView(TextView(this).apply {
            text = "Chaque action est affichée avant exécution. Les agents ne peuvent ni ouvrir cet écran ni confirmer à ta place."
            textSize = 14f
            setTextColor(0xFFE0EAF2.toInt())
            setPadding(0, dp(10), 0, dp(12))
        })
        operation = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@OrionGitHubOperationReviewActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Lire un fichier", "Lire les exécutions CI", "Créer une branche", "Remplacer un fichier + créer un commit", "Ouvrir une Pull Request brouillon")
            )
        }
        form.addView(label("Type d'opération"))
        form.addView(operation)
        branch = field("Branche feature/... ou agent/...", "feature/orion-controlled-github-gateway-20261215")
        path = field("Chemin du fichier", "docs/architecture/ORION_CONTROLLED_GITHUB_GATEWAY.md")
        patch = field("JSON ORION_FILE_REPLACEMENT_V1 (remplacement immédiat + commit)", "")
        patch.minLines = 4
        title = field("Titre de Pull Request", "")
        body = field("Description de Pull Request", "")
        body.minLines = 3
        listOf(branch, path, patch, title, body).forEach { form.addView(it) }
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFE0EAF2.toInt())
            setPadding(0, dp(12), 0, dp(12))
        }
        form.addView(status)
        form.addView(button("Examiner l'opération") { review() })
        form.addView(button("Retour") { finish() })
        scroll.addView(form)
        setContentView(scroll)
        refreshStatus()
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFF8DEBFA.toInt())
        setPadding(0, 12, 0, 4)
    }

    private fun field(hintValue: String, initial: String) = EditText(this).apply {
        hint = hintValue
        setText(initial)
        setTextColor(0xFFFFFFFF.toInt())
        setHintTextColor(0xFF9AAAB8.toInt())
        textSize = 14f
        setSingleLine(false)
        backgroundTintList = ColorStateList.valueOf(0xFF00BEFF.toInt())
    }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun review() {
        if (app.githubCredentials.accessToken().isNullOrBlank()) {
            status.text = "Jeton absent : provisionne-le dans Paramètres > Sécurité GitHub."
            return
        }
        val selected = when (operation.selectedItemPosition) {
            0 -> OrionGitHubOperation.READ_FILE
            1 -> OrionGitHubOperation.READ_CI
            2 -> OrionGitHubOperation.CREATE_BRANCH
            3 -> OrionGitHubOperation.PROPOSE_PATCH
            else -> OrionGitHubOperation.OPEN_PULL_REQUEST
        }
        val targetBranch = branch.text.toString().trim()
        val targetPath = path.text.toString().trim().takeIf { it.isNotEmpty() }
        val request = OrionGitHubRequest(
            runId = "human-" + UUID.randomUUID().toString(),
            agentId = "connect-01",
            operation = selected,
            branch = targetBranch,
            path = if (selected == OrionGitHubOperation.READ_FILE || selected == OrionGitHubOperation.PROPOSE_PATCH) targetPath else null,
            patch = if (selected == OrionGitHubOperation.PROPOSE_PATCH) patch.text.toString().trim() else null,
            title = if (selected == OrionGitHubOperation.OPEN_PULL_REQUEST) title.text.toString().trim() else null,
            body = if (selected == OrionGitHubOperation.OPEN_PULL_REQUEST) body.text.toString().trim() else null
        )
        val checkRequest = if (selected in setOf(
                OrionGitHubOperation.PROPOSE_PATCH,
                OrionGitHubOperation.CREATE_BRANCH,
                OrionGitHubOperation.OPEN_PULL_REQUEST
            )) request.copy(approvalId = "pending-human-confirmation") else request
        val validation = OrionGitHubAuthorizationPolicy().validate(checkRequest)
        if (validation != null) {
            status.text = "Refus avant confirmation : " + validation
            return
        }
        val summary = buildString {
            append("Dépôt : lukebaemmanuel7-jpg/ORION-ULTIMATE\n")
            append("Action : ").append(request.operation.name).append("\n")
            append("Branche : ").append(request.branch).append("\n")
            request.path?.let { append("Fichier : ").append(it).append("\n") }
            request.patch?.let {
                append("ÉCRITURE IMMÉDIATE : le fichier sera remplacé et un commit sera créé sur la branche indiquée.\n")
                append("Remplacement intégral (").append(it.length).append(" caractères) :\n").append(it).append("\n")
            }
            request.title?.let { append("Titre PR : ").append(it).append("\n") }
            request.body?.let { append("Description PR : ").append(it).append("\n") }
            append("\nLa PR sera toujours créée en brouillon. La branche de base reste fixée dans le CORE.")
        }
        AlertDialog.Builder(this)
            .setTitle("Vérification obligatoire")
            .setMessage(summary)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Confirmer et exécuter") { _, _ -> executeConfirmed(request) }
            .show()
    }

    private fun executeConfirmed(original: OrionGitHubRequest) {
        val needsApproval = original.operation in setOf(
            OrionGitHubOperation.PROPOSE_PATCH,
            OrionGitHubOperation.CREATE_BRANCH,
            OrionGitHubOperation.OPEN_PULL_REQUEST
        )
        val approvalId = if (needsApproval) {
            runCatching { app.githubApprovals.issueAfterHumanConfirmation(original, confirmedByUser = true) }
                .getOrElse {
                    status.text = "Approbation non enregistrée. Aucune opération lancée."
                    return
                }
        } else null
        val request = original.copy(approvalId = approvalId)
        status.text = "Confirmation enregistrée. Exécution en cours…"
        executor.execute {
            val result = app.githubGateway.execute(request)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                status.text = buildString {
                    append(if (result.success) "Succès : " else "Refus / échec : ")
                    append(result.resultCode)
                    result.reference?.let { append("\nRéférence : ").append(it) }
                    result.content?.let { append("\n\nRésultat : ").append(it.take(12_000)) }
                }
            }
        }
    }

    private fun refreshStatus() {
        status.text = if (app.githubCredentials.accessToken().isNullOrBlank())
            "Jeton absent : aucune connexion GitHub possible."
        else "Jeton présent. Aucune action ne part sans confirmation explicite."
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
