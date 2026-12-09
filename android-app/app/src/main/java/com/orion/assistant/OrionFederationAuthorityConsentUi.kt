package com.orion.assistant

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor
import java.util.concurrent.Executor

/**
 * Human approval gate for first pinning and every authority-manifest advance.
 *
 * The fingerprint must be obtained independently (for example, from an
 * administrator-controlled channel), never copied from the Termux response.
 * Network and cryptographic work is delegated to the supplied background
 * executor; this class never blocks the UI thread.
 */
class OrionFederationAuthorityConsentUi(
    private val activity: Activity,
    private val coordinator: TermuxRuntimeCoordinator,
    private val anchor: AndroidKeystoreAuthorityManifestAnchor,
    private val backgroundExecutor: Executor,
    private val onFinished: (Result<AndroidKeystoreAuthorityManifestAnchor.Snapshot>) -> Unit
) {
    fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        val storageStatus = anchor.storageStatus()
        if (storageStatus == AndroidKeystoreAuthorityManifestAnchor.StorageStatus.INVALID) {
            showFailure("Une ancre existe déjà, mais elle est illisible ou incohérente. Par sécurité, ORION refuse de la remplacer.")
            return
        }
        val current = anchor.snapshot()
        val explanation = TextView(activity).apply {
            text = buildString {
                append("Cette opération établit ou actualise la racine de confiance fédérée ORION.\n\n")
                append("Obtenez l’empreinte SHA-256 complète par un canal indépendant de Termux. ")
                append("Ne validez pas une empreinte simplement affichée par le runtime.\n\n")
                if (current == null) {
                    append("Aucune racine n’est encore provisionnée sur cet appareil.")
                } else {
                    append("Racine actuellement épinglée :\n")
                    append(current.rootFingerprintSha256)
                    append("\nManifeste : version ")
                    append(current.manifestVersion)
                    append(" — digest ")
                    append(current.manifestDigestSha256)
                }
            }
            setPadding(32, 24, 32, 12)
        }
        val fingerprintInput = EditText(activity).apply {
            hint = "Empreinte SHA-256 indépendante (64 caractères hexadécimaux)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            setTextIsSelectable(true)
        }
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(explanation)
            addView(fingerprintInput, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(24, 8, 24, 20) })
        }
        AlertDialog.Builder(activity)
            .setTitle("Vérifier la racine ORION")
            .setView(layout)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val expected = fingerprintInput.text.toString().trim().lowercase()
                if (!expected.matches(Regex("[0-9a-f]{64}"))) {
                    showFailure("L’empreinte doit contenir exactement 64 caractères hexadécimaux.")
                } else {
                    confirm(expected)
                }
            }
            .show()
    }

    private fun confirm(expectedFingerprint: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        AlertDialog.Builder(activity)
            .setTitle("Approbation de confiance")
            .setMessage(
                "Vous allez autoriser ORION à vérifier la signature du manifeste Termux " +
                    "contre cette empreinte obtenue hors bande :\n\n$expectedFingerprint\n\n" +
                    "Une version plus récente ne sera acceptée qu’après cette confirmation. " +
                    "Une empreinte incorrecte doit être refusée."
            )
            .setNegativeButton("Refuser", null)
            .setPositiveButton("Approuver et vérifier") { _, _ ->
                backgroundExecutor.execute {
                    val result = coordinator.synchronizeAuthorityManifestAnchor(
                        anchor = anchor,
                        expectedRootFingerprintSha256 = expectedFingerprint,
                        explicitlyApproved = true
                    )
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        onFinished(result)
                        result.onFailure { showFailure(it.message ?: "Échec de la vérification.") }
                    }
                }
            }
            .show()
    }

    private fun showFailure(message: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        AlertDialog.Builder(activity)
            .setTitle("Confiance fédérée non activée")
            .setMessage("$message\n\nAucune approbation n’a été enregistrée par cette interface.")
            .setPositiveButton("OK", null)
            .show()
    }
}
