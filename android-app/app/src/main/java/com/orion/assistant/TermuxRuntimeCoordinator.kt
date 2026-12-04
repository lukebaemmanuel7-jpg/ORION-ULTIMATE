package com.orion.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional same-device lifecycle bridge to the user's Termux installation.
 *
 * Inspection is read-only. Starting Termux is an explicit, user-authorized
 * operation through Termux's RUN_COMMAND service; this class never launches
 * a terminal activity and never starts a microphone/background listener.
 */
class TermuxRuntimeCoordinator(
    context: Context,
    private val bridgeUrl: String = "http://localhost:8002/api/status",
    private val modelUrl: String = "http://localhost:8080/v1/models",
    private val startupScript: String = "${'$'}HOME/.orion/bin/orion-android-start.sh"
) {
    private val appContext = context.applicationContext

    data class Snapshot(
        val bridgeReachable: Boolean,
        val modelReachable: Boolean,
        val detail: String
    ) {
        val ready: Boolean get() = bridgeReachable
    }

    fun inspect(): Snapshot {
        val bridge = getJson(bridgeUrl, 1_200)
        val model = getJson(modelUrl, 1_200)
        val bridgeOk = bridge != null
        val modelOk = model?.optJSONArray("data") != null
        val detail = when {
            bridgeOk && modelOk -> "Bridge Termux et serveur de modèle disponibles."
            bridgeOk -> "Bridge Termux disponible ; serveur de modèle non détecté."
            else -> "Bridge Termux indisponible ; CORE Android autonome."
        }
        return Snapshot(bridgeOk, modelOk, detail)
    }

    /**
     * Requests execution of one fixed script path. Termux must have enabled
     * external command execution and granted this app RUN_COMMAND permission.
     */
    fun requestStart(): Result<Unit> = runCatching {
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", startupScript)
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "${'$'}HOME")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        appContext.startService(intent)
            ?: throw IllegalStateException("Termux n'a pas accepté la demande de démarrage.")
    }

    /** Requests a graceful stop through a separately configured user script. */
    fun requestStop(): Result<Unit> = runCatching {
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", shutdownScript)
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "${'
        val connection = runCatching {
            (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
        }.getOrNull() ?: return null
        return try {
            if (connection.responseCode !in 200..299) null
            else JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
}HOME")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        appContext.startService(intent)
            ?: throw IllegalStateException("Termux n'a pas accepté la demande d'arrêt.")
    }

    private fun getJson(address: String, timeoutMs: Int): JSONObject? {
        val connection = runCatching {
            (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
        }.getOrNull() ?: return null
        return try {
            if (connection.responseCode !in 200..299) null
            else JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
