package com.orion.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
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
    private val bridgeUrl: String = DEFAULT_BRIDGE_URL,
    private val modelUrl: String = DEFAULT_MODEL_URL,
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

    init {
        require(isSafeLoopbackEndpoint(bridgeUrl)) { "Le bridge ORION doit rester sur 127.0.0.1." }
        require(isSafeLoopbackEndpoint(modelUrl)) { "Le serveur modèle ORION doit rester sur 127.0.0.1." }
    }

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
        internal const val DEFAULT_BRIDGE_URL = "http://127.0.0.1:8002/api/status"
        internal const val DEFAULT_MODEL_URL = "http://127.0.0.1:8080/v1/models"
        private const val MAX_AUTHORITY_BUNDLE_BYTES = 144 * 1024
        private const val MAX_AUTHORITY_ROOT_BYTES = 16 * 1024
        private const val MAX_AUTHORITY_MANIFEST_BYTES = 80 * 1024
        private const val MAX_STATUS_RESPONSE_BYTES = 256 * 1024

        internal fun isSafeLoopbackEndpoint(address: String): Boolean = runCatching {
            val parsed = URL(address)
            parsed.protocol == "http" &&
                parsed.host == "127.0.0.1" &&
                parsed.userInfo == null &&
                (parsed.port == -1 || parsed.port in 1..65535) &&
                parsed.path.startsWith("/") &&
                parsed.query == null &&
                parsed.ref == null
        }.getOrDefault(false)

        internal fun hasUsableModelPayload(data: JSONArray?): Boolean =
            data != null && (0 until data.length()).any { index ->
                data.optJSONObject(index)?.optString("id")?.isNotBlank() == true
            }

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
                apiVersion = payload.optString("api_version"),
                service = payload.optString("service"),
                runtimeState = payload.optString("runtime_state"),
                ready = payload.optBoolean("ready", false),
                memoryHealth = memory?.optString("health"),
                modelAvailable = modelStatus?.optBoolean("available", false) == true,
                memoryAvailable = memory?.optBoolean("available", false) == true,
                historyStatePresent = conversation != null &&
                    conversation.has("history_enabled") &&
                    !conversation.isNull("history_enabled") &&
                    conversation.opt("history_enabled") is Boolean
            )
        } ?: false
        val modelOk = hasUsableModelPayload(model?.optJSONArray("data"))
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

    /**
     * Fetch the signed Termux authority envelope and advance the Android Keystore
     * high-water mark. The expected root fingerprint must come from an independent
     * trusted channel; every manifest advance requires an explicit approval signal.
     */
    fun synchronizeAuthorityManifestAnchor(
        anchor: com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor,
        expectedRootFingerprintSha256: String,
        explicitlyApproved: Boolean
    ): Result<com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor.Snapshot> = runCatching {
        check(explicitlyApproved) { "Approbation explicite requise pour accepter le manifeste d'autorité." }
        require(expectedRootFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        val token = bridgeTokenProvider()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{43}")) }
            ?: error("Jeton bridge absent ou invalide.")
        check(authenticateBridge(token) != null) { "Identité cryptographique Termux non vérifiée." }
        val base = URL(bridgeUrl)
        require(base.protocol == "http" && base.host in setOf("127.0.0.1", "localhost", "::1")) {
            "Le bridge de manifeste doit rester sur localhost."
        }
        val endpoint = URL(base.protocol, base.host, base.port, "/api/federation/authority-manifest")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 2_500
            readTimeout = 2_500
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
        }
        val body = try {
            check(connection.responseCode == 200) { "Le bridge n'a pas fourni de manifeste d'autorité." }
            check(connection.contentType?.startsWith("application/json", ignoreCase = true) == true) {
                "Type de contenu du manifeste inattendu."
            }
            check(connection.contentLengthLong <= MAX_AUTHORITY_BUNDLE_BYTES) {
                "Réponse du manifeste trop volumineuse."
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(output.size() + count <= MAX_AUTHORITY_BUNDLE_BYTES) {
                        "Réponse du manifeste trop volumineuse."
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
        val bundle = JSONObject(body.toString(Charsets.UTF_8))
        require(bundle.optString("protocol") == "ORION-AUTHORITY-MANIFEST-BUNDLE-V1")
        require(bundle.keys().asSequence().toSet() == setOf(
            "protocol", "root_public_key_x509_base64",
            "root_fingerprint_sha256", "signed_manifest_base64"
        ))
        require(bundle.getString("root_fingerprint_sha256") == expectedRootFingerprintSha256)
        val rootEncoded = bundle.getString("root_public_key_x509_base64")
        val manifestEncoded = bundle.getString("signed_manifest_base64")
        val rootKey = java.util.Base64.getDecoder().decode(rootEncoded)
        val signedManifest = java.util.Base64.getDecoder().decode(manifestEncoded)
        require(java.util.Base64.getEncoder().encodeToString(rootKey) == rootEncoded)
        require(java.util.Base64.getEncoder().encodeToString(signedManifest) == manifestEncoded)
        require(rootKey.size in 1..MAX_AUTHORITY_ROOT_BYTES)
        require(signedManifest.size in 1..MAX_AUTHORITY_MANIFEST_BYTES)
        val anchorResult = anchor.acceptSignedEnvelope(
            rootKey, expectedRootFingerprintSha256, signedManifest,
            explicitlyApproved = true
        )
        check(anchorResult == com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor.Result.ACCEPTED ||
            anchorResult == com.orion.assistant.core.AndroidKeystoreAuthorityManifestAnchor.Result.ALREADY_CURRENT) {
            "Ancrage du manifeste refusé : $anchorResult"
        }
        anchor.snapshot() ?: error("Ancre Android absente après acceptation.")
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
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                bearerToken?.let { setRequestProperty("Authorization", "Bearer " + it) }
            }
        }.getOrNull() ?: return null
        return try {
            if (connection.responseCode !in 200..299) null
            else {
                val body = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(4 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_STATUS_RESPONSE_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                JSONObject(body.toString(Charsets.UTF_8))
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
