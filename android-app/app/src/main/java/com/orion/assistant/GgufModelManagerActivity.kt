package com.orion.assistant

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** SAF importer for GGUF files. Keeps the previous active model until a complete replacement is ready. */
class GgufModelManagerActivity : Activity() {
    private lateinit var status: TextView
    private val pickerRequest = 7412
    private val importInProgress = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 36)
        }
        status = TextView(this).apply { textSize = 16f; text = currentStatus() }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Importer un modèle GGUF"
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                }, pickerRequest)
            }
        })
        root.addView(Button(this).apply { text = "Fermer"; setOnClickListener { finish() } })
        setContentView(root)
    }

    private fun currentStatus(): String {
        val file = activeModel()
        return if (file.isFile) "Modèle actif : ${file.name} (${file.length() / (1024 * 1024)} Mo)"
        else "Aucun modèle local importé. Choisis un fichier GGUF compatible."
    }

    private fun activeModel() = File(File(filesDir, "models"), "active.gguf")

    @Deprecated("Deprecated API retained for minSdk 26")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickerRequest || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        if (!importInProgress.compareAndSet(false, true)) {
            status.text = "Un import GGUF est déjà en cours. Patiente avant d'en lancer un autre."
            return
        }
        status.text = "Importation en cours…"
        try {
            Thread {
                val result = runCatching { importModel(uri) }
                importInProgress.set(false)
                runOnUiThread {
                    status.text = result.fold(
                        { "Modèle GGUF importé : ${it.first / (1024 * 1024)} Mo. SHA-256 : ${it.second}" },
                        { "Échec de l'import : ${it.message ?: "erreur inconnue"}" }
                    )
                }
            }.start()
        } catch (error: RuntimeException) {
            importInProgress.set(false)
            status.text = "Impossible de démarrer l'import GGUF : ${error.message ?: "erreur inconnue"}"
        }
    }

    private fun importModel(uri: Uri): Pair<Long, String> {
        val directory = File(filesDir, "models")
        check(directory.exists() || directory.mkdirs()) { "Impossible de créer le dossier des modèles." }
        val temporary = File(directory, "active.gguf.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Impossible d'ouvrir le fichier sélectionné.")
            input.use { source ->
                FileOutputStream(temporary, false).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        total += count
                        require(total <= NativeGgufModelGateway.MAX_MODEL_BYTES) {
                            "Modèle trop volumineux (maximum : 2 Gio)."
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            require(total >= NativeGgufModelGateway.MIN_MODEL_BYTES) { "Fichier trop petit pour être un modèle GGUF." }
            val header = ByteArray(4)
            temporary.inputStream().use { stream ->
                require(stream.read(header) == 4 && header.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                    "Signature GGUF invalide."
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
            // Same-directory atomic replacement: if it is unsupported or fails, keep the old model.
            Files.move(
                temporary.toPath(),
                activeModel().toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return total to hash
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }
}
