package com.orion.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional same-device lifecycle bridge to Termux.
 * Inspection is read-only; start/stop are explicit RUN_COMMAND requests.
 */
class TermuxRuntimeCoordinator(
    context: Context,
    private val bridgeUrl: String = "http://localhost:8002/api/status",
    private val modelUrl: String = "http://localhost:8080/v1/models",
    private val startupScript: String =
        "/data/data/com.termux/files/home/.orion/bin/orion-android-start.sh",
    private val shutdownScript: String =
        "/data/data/com.termux/files/home/.orion/bin/orion-android-stop.sh"
) {
    private val appContext = context.applicationContext
    private val termuxHome = "/data/data/com.termux/files/home"

    data class Snapshot(
        val bridgeReachable: Boolean,
        val bridgeOperational: Boolean,
        val modelReachable: Boolean,
        val detail: String
    ) {
        // A syntactically valid HTTP response is not sufficient to mark the
        // runtime ready. The bridge must expose the expected status contract.
        // This is still a self-reported health check, NOT cryptographic identity.
        val ready: Boolean get() = bridgeOperational && modelReachable
    }

    companion object {
        internal fun isOperationalBridgePayload(
            apiVersion: String?,
            service: String?,
            runtimeState: String?,
            ready: Boolean,
            memoryHealth: String?,
            modelAvailable: Boolean,
            memoryAvailable: Boolean,
            historyStatePresent: Boolean
        ): Boolean =
            apiVersion == "1" &&
                service == "ORION" &&
                runtimeState == "ready" &&
                ready &&
                memoryHealth == "ok" &&
                modelAvailable &&
                memoryAvailable &&
                historyStatePresent
    }

    fun inspect(): Snapshot {
        val bridge = getJson(bridgeUrl, 1_200)
        val model = getJson(modelUrl, 1_200)
        val bridgeOk = bridge != null
        val bridgeOperational = bridge?.let { payload ->
            val modelStatus = payload.optJSONObject("model_status")
            val memory = payload.optJSONObject("memory")
            val conversation = payload.optJSONObject("conversation")
            isOperationalBridgePayload(
                apiVersion = payload.optString("api_version", null),
                service = payload.optString("service", null),
                runtimeState = payload.optString("runtime_state", null),
                ready = payload.optBoolean("ready", false),
                memoryHealth = memory?.optString("health", null),
                modelAvailable = modelStatus?.optBoolean("available", false) == true,
                memoryAvailable = memory?.optBoolean("available", false) == true,
                historyStatePresent = conversation != null &&
                    conversation.has("history_enabled") &&
                    !conversation.isNull("history_enabled") &&
                    conversation.opt("history_enabled") is Boolean
            )
        } ?: false
        val modelOk = model?.optJSONArray("data") != null
        val detail = when {
            bridgeOperational && modelOk ->
                "Bridge Termux et modèle opérationnels selon leur état déclaré (identité du bridge non authentifiée)."
            bridgeOk && modelOk ->
                "Bridge joignable mais contrat d'état non validé ; modèle détecté. CORE Android autonome."
            bridgeOperational ->
                "Bridge Termux opérationnel selon son état déclaré ; modèle non détecté. Identité non authentifiée."
            bridgeOk ->
                "Bridge joignable mais état opérationnel non confirmé ; CORE Android autonome."
            else -> "Bridge Termux indisponible ; CORE Android autonome."
        }
        return Snapshot(bridgeOk, bridgeOperational, modelOk, detail)
    }

    /** Termux must be installed, allow-external-apps enabled, and RUN_COMMAND granted. */
    fun requestStart(): Result<Unit> = requestScript(startupScript)

    /** Graceful stop is delegated to a separately configured user-owned script. */
    fun requestStop(): Result<Unit> = requestScript(shutdownScript)

    private fun requestScript(path: String): Result<Unit> = runCatching {
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", path)
            putExtra("com.termux.RUN_COMMAND_WORKDIR", termuxHome)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        appContext.startService(intent)
            ?: throw IllegalStateException("Termux n'a pas accepté la demande.")
        Unit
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
