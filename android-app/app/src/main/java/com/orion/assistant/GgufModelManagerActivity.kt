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

/** SAF importer for GGUF files; model weights are not embedded in the APK. */
class GgufModelManagerActivity : Activity() {
    private lateinit var status: TextView
    private val pickerRequest = 7412
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 48, 36, 36) }
        status = TextView(this).apply { textSize = 16f; text = currentStatus() }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Importer un modèle GGUF"
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }, pickerRequest)
            }
        })
        root.addView(Button(this).apply { text = "Fermer"; setOnClickListener { finish() } })
        setContentView(root)
    }
    private fun currentStatus(): String {
        val file = File(File(filesDir, "models"), "active.gguf")
        return if (file.isFile) "Modèle actif : " + file.name + " (" +
            (file.length() / (1024 * 1024)) + " Mo)" else "Aucun modèle local importé. Choisis un fichier GGUF compatible."
    }
    @Deprecated("Deprecated API retained for minSdk 26")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickerRequest || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        status.text = "Importation en cours…"
        Thread {
            val result = runCatching {
                val directory = File(filesDir, "models").apply { mkdirs() }
                val target = File(directory, "active.gguf")
                val temporary = File(directory, "active.gguf.part")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Impossible d'ouvrir le fichier sélectionné." }
                    FileOutputStream(temporary).use { output -> input.copyTo(output, 1024 * 1024) }
                }
                require(temporary.length() >= NativeGgufModelGateway.MIN_MODEL_BYTES) { "Fichier trop petit." }
                val header = ByteArray(4)
                temporary.inputStream().use { require(it.read(header) == 4) }
                require(header.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) { "Signature GGUF invalide." }
                if (target.exists()) target.delete()
                check(temporary.renameTo(target)) { "Impossible d'activer le modèle." }
                target.length()
            }
            runOnUiThread {
                status.text = result.fold(
                    { "Modèle GGUF importé : " + (it / (1024 * 1024)) + " Mo. Chargement à la première réponse." },
                    { "Échec de l'import : " + (it.message ?: "erreur inconnue") }
                )
            }
        }.start()
    }
}
