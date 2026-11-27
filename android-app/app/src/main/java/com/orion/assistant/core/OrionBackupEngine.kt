package com.orion.assistant.core

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde portable des données ORION.
 * Exclut volontairement les secrets d'authentification et les journaux techniques.
 */
class OrionBackupEngine(context: Context) {
    private val app = context.applicationContext
    private val layout = OrionStorageLayout(app)

    fun exportTo(destination: Uri): Result<Int> = runCatching {
        val output = app.contentResolver.openOutputStream(destination)
            ?: error("Impossible d'ouvrir la destination de sauvegarde.")
        var count = 0
        output.use { raw ->
            ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                val included = listOf(layout.memory, layout.knowledge, layout.documents,
                    layout.dictionaries, layout.models)
                included.forEach { folder ->
                    if (folder.exists()) folder.walkTopDown()
                        .filter { it.isFile }
                        .forEach { file ->
                            val relative = file.relativeTo(layout.root).invariantSeparatorsPath
                            zip.putNextEntry(ZipEntry("ORION_DATA/$relative"))
                            file.inputStream().use { input -> input.copyTo(zip) }
                            zip.closeEntry()
                            count++
                        }
                }
                zip.finish()
            }
        }
        count
    }
}
