package com.orion.assistant.core

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Calcule une empreinte SHA-256 en flux, sans charger le fichier complet en mémoire. */
object FileSha256 {
    fun of(file: File): String {
        require(file.isFile) { "Fichier introuvable pour le calcul SHA-256." }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
