package com.orion.assistant

import android.content.Context
import android.util.Base64
import org.json.JSONObject

/** Stores only explicitly approved peer public keys, encrypted and context-bound in ORION DATA. */
class OrionSyncPeerStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("orion_sync_peers", Context.MODE_PRIVATE)
    private val cipher = AndroidKeystoreOrionDataCipher()

    @Synchronized
    fun trust(peer: OrionSyncPeerIdentity, userApproved: Boolean) {
        require(userApproved) { "L'approbation explicite du pair est obligatoire." }
        require(peer.deviceId.matches(Regex("[A-Za-z0-9_.-]{1,128}")) && peer.keyId.matches(Regex("[A-Za-z0-9_.-]{1,128}")))
        val actualFingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest(peer.signingPublicKey + peer.agreementPublicKey)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(actualFingerprint.equals(peer.fingerprint, ignoreCase = true)) {
            "Empreinte du pair incohérente ; aucun enregistrement effectué."
        }
        val json = JSONObject()
            .put("device_id", peer.deviceId)
            .put("display_name", peer.displayName)
            .put("key_id", peer.keyId)
            .put("signing_public_key", Base64.encodeToString(peer.signingPublicKey, Base64.NO_WRAP))
            .put("agreement_public_key", Base64.encodeToString(peer.agreementPublicKey, Base64.NO_WRAP))
            .put("fingerprint", peer.fingerprint)
        val context = contextKey(peer.deviceId, peer.keyId)
        val encrypted = cipher.encrypt(json.toString().toByteArray(Charsets.UTF_8), context)
        prefs.edit().putString(storageKey(peer.deviceId, peer.keyId),
            Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }

    @Synchronized
    fun get(deviceId: String, keyId: String): OrionSyncPeerIdentity? {
        val encoded = prefs.getString(storageKey(deviceId, keyId), null) ?: return null
        return runCatching {
            val clear = cipher.decrypt(Base64.decode(encoded, Base64.NO_WRAP), contextKey(deviceId, keyId))
            try {
                val json = JSONObject(String(clear, Charsets.UTF_8))
                OrionSyncPeerIdentity(
                    json.getString("device_id"), json.getString("display_name"), json.getString("key_id"),
                    Base64.decode(json.getString("signing_public_key"), Base64.NO_WRAP),
                    Base64.decode(json.getString("agreement_public_key"), Base64.NO_WRAP),
                    json.getString("fingerprint")
                ).also { peer ->
                    require(peer.deviceId == deviceId && peer.keyId == keyId)
                    require(peer.displayName.length in 1..120)
                    val actual = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(peer.signingPublicKey + peer.agreementPublicKey)
                        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    require(actual.equals(peer.fingerprint, ignoreCase = true))
                }
            } finally { clear.fill(0) }
        }.getOrNull()
    }

    @Synchronized
    fun list(): List<OrionSyncPeerIdentity> =
        prefs.all.keys.filter { it.startsWith("peer_") }.mapNotNull { storedKey ->
            runCatching {
                val encoded = storedKey.removePrefix("peer_")
                val decoded = String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
                val split = decoded.indexOf('|')
                require(split in 1 until decoded.lastIndex)
                get(decoded.substring(0, split), decoded.substring(split + 1))
            }.getOrNull()
        }.filterNotNull().distinctBy { it.deviceId to it.keyId }

    @Synchronized
    fun revoke(deviceId: String, keyId: String): Boolean {
        val key = storageKey(deviceId, keyId)
        if (!prefs.contains(key)) return false
        prefs.edit().remove(key).apply()
        return true
    }

    private fun storageKey(deviceId: String, keyId: String) =
        "peer_" + android.util.Base64.encodeToString(
            (deviceId + "|" + keyId).toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP
        )

    private fun contextKey(deviceId: String, keyId: String) = "sync/peer/$deviceId/$keyId"
}
