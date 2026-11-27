package com.orion.assistant.core

import android.content.Context
import java.io.File

/**
 * Arborescence privée et stable des données ORION.
 *
 * Les données restent hors de l'APK mais dans l'espace privé de l'application.
 * Une future fonction d'export SAF pourra copier cette arborescence sans
 * modifier les moteurs qui l'utilisent.
 */
class OrionStorageLayout(context: Context) {
    val root: File = File(context.applicationContext.filesDir, "ORION_DATA")

    val memory: File = File(root, "memory")
    val knowledge: File = File(root, "knowledge")
    val documents: File = File(root, "documents")
    val dictionaries: File = File(root, "dictionaries")
    val models: File = File(root, "models")
    val exports: File = File(root, "exports")
    val logs: File = File(root, "logs")
    val security: File = File(root, "security")

    init {
        listOf(root, memory, knowledge, documents, dictionaries, models, exports, logs, security)
            .forEach { directory ->
                check(directory.exists() || directory.mkdirs()) {
                    "Impossible de créer le dossier ORION : ${directory.absolutePath}"
                }
            }
    }
}
