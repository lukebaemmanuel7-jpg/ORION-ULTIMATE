package com.orion.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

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
        "/data/data/com.termux/files/home/.orion/bin/orion-android-stop.sh",
    private val bridgeTokenProvider: () -> String? = { null },
    private val pinnedRuntimeIdProvider: () -> String? = { null },
    private val pinRuntimeId: (String) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val termuxHome = "/data/data/com.termux/files/home"

    data class Snapshot(
        val bridgeReachable: Boolean,
        val bridgeOperational: Boolean,
        val modelReachable: Boolean,
        val detail: String
    ) {
        // Readiness requires both a verified HMAC runtime identity and the
        // versioned status contract. A JSON "ready" flag alone is not trusted.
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

        internal fun verifyIdentityProof(
            protocol: String, runtimeId: String, responseNonce: String,
            timestamp: Long, proof: String, token: String,
            expectedNonce: String, pinnedRuntimeId: String?
        ): Boolean = runCatching {
            if (protocol != "ORION-BRIDGE-IDENTITY-V1" ||
                !runtimeId.matches(Regex("[a-f0-9]{32}")) ||
                responseNonce != expectedNonce ||
                (!pinnedRuntimeId.isNullOrBlank() && pinnedRuntimeId != runtimeId) ||
                proof.length != 64 || !proof.matches(Regex("[a-f0-9]{64}"))) return false
            val now = System.currentTimeMillis() / 1000L
            if (kotlin.math.abs(now - timestamp) > 60L) return false
            if (!token.matches(Regex("[A-Za-z0-9_-]{43}"))) return false
            val key = Base64.getUrlDecoder().decode(token)
            if (key.size != 32 ||
                Base64.getUrlEncoder().withoutPadding().encodeToString(key) != token) return false
            val message = "ORION-BRIDGE-IDENTITY-V1\n$expectedNonce\n$runtimeId\n$timestamp"
                .toByteArray(Charsets.UTF_8)
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            val expected = mac.doFinal(message)
            val supplied = proof.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            java.security.MessageDigest.isEqual(expected, supplied)
        }.getOrDefault(false)
    }

    fun inspect(): Snapshot {
        val token = bridgeTokenProvider()?.takeIf { it.isNotBlank() }
            ?: return Snapshot(false, false, false, "Bridge non appairé : jeton privé absent.")
        val authenticatedRuntimeId = authenticateBridge(token)
            ?: return Snapshot(false, false, false, "Identité cryptographique du runtime Termux non vérifiée.")
        val bridge = getJson(bridgeUrl, 1_200, token)
        val model = getJson(modelUrl, 1_200, token)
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
                "Bridge Termux authentifié (runtime " + authenticatedRuntimeId.take(8) + ") et modèle détecté."
            bridgeOk && modelOk ->
                "Bridge authentifié mais contrat d'état non validé ; modèle détecté. CORE Android autonome."
            bridgeOperational ->
                "Bridge authentifié et opérationnel ; modèle non détecté."
            bridgeOk ->
                "Bridge authentifié mais état opérationnel non confirmé ; CORE Android autonome."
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

    private fun authenticateBridge(token: String): String? = runCatching {
        val nonceBytes = ByteArray(24).also(SecureRandom()::nextBytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
        val base = URL(bridgeUrl)
        val challengeUrl = URL(base.protocol, base.host, base.port, "/api/auth/challenge?nonce=" + nonce)
        val challenge = getJson(challengeUrl.toString(), 1_200) ?: return null
        val runtimeId = challenge.optString("runtime_id", "")
        val pinned = pinnedRuntimeIdProvider()
        if (!Companion.verifyIdentityProof(
                challenge.optString("protocol", ""),
                runtimeId,
                challenge.optString("nonce", ""),
                challenge.optLong("timestamp", Long.MIN_VALUE),
                challenge.optString("proof", ""),
                token, nonce, pinned
            )) return null
        if (pinned.isNullOrBlank()) pinRuntimeId(runtimeId)
        runtimeId
    }.getOrNull()

    private fun getJson(address: String, timeoutMs: Int, bearerToken: String? = null): JSONObject? {
        val connection = runCatching {
            (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/json")
                bearerToken?.let { setRequestProperty("Authorization", "Bearer " + it) }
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
