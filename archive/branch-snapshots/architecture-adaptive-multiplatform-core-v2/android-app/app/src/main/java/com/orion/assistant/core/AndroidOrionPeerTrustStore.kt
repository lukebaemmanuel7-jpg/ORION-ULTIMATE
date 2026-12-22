package com.orion.assistant.core

import android.content.Context
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Android adapter for the shared federation trust contract.
 *
 * Peer public keys are pinned by AndroidPortableDataKeyManager; this class
 * maintains the device-id -> key-id binding in app-private preferences.
 * No private key or portable credential is written to data/.
 */
class AndroidOrionPeerTrustStore(
    context: Context,
    private val keyManager: AndroidPortableDataKeyManager
) : OrionPeerTrustStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        "orion_federation_peer_bindings_v1", Context.MODE_PRIVATE
    )
    private val lock = Any()

    override fun isTrusted(deviceId: String, keyId: String): Boolean {
        if (!validDeviceId(deviceId) || !keyId.matches(Regex("[a-f0-9]{64}"))) return false
        return synchronized(lock) {
            runCatching {
                val bound = readBindings()[deviceId] ?: return@runCatching false
                if (bound != keyId) return@runCatching false
                keyManager.getPinnedTrustedSigningPublicKey(keyId) != null
            }.getOrDefault(false)
        }
    }

    override fun pin(device: OrionFederatedDevice): Boolean {
        if (!device.isValid()) return false
        return synchronized(lock) {
            runCatching {
                val bindings = readBindings()
                val existing = bindings[device.deviceId]
                if (existing != null) return@runCatching existing == device.signingKeyId &&
                    keyManager.getPinnedTrustedSigningPublicKey(existing) != null
                if (bindings.size >= MAX_PEERS) return@runCatching false
                if (!keyManager.pinTrustedSigningPublicKey(device.signingPublicKey, device.signingKeyId))
                    return@runCatching false
                writeBindings(bindings + (device.deviceId to device.signingKeyId))
            }.getOrDefault(false)
        }
    }

    override fun revoke(deviceId: String, explicitlyApproved: Boolean): Boolean {
        if (!explicitlyApproved || !validDeviceId(deviceId)) return false
        return synchronized(lock) {
            runCatching {
                val bindings = readBindings()
                val keyId = bindings[deviceId] ?: return@runCatching false
                val updated = bindings - deviceId
                if (!writeBindings(updated)) return@runCatching false
                if (updated.values.none { it == keyId }) {
                    keyManager.revokePinnedTrustedSigningPublicKey(keyId, true)
                }
                true
            }.getOrDefault(false)
        }
    }

    private fun readBindings(): Map<String, String> {
        val raw = prefs.getString(KEY_BINDINGS, null) ?: return emptyMap()
        if (raw.length > MAX_BYTES || !raw.endsWith("\n")) throw IllegalStateException("Trust map size/format invalid")
        val lines = raw.split('\n')
        if (lines.size < 3 || lines[0] != HEADER || lines[1] != VERSION || lines.last().isNotEmpty())
            throw IllegalStateException("Trust map header invalid")
        val count = lines[2].toIntOrNull()?.takeIf { it in 0..MAX_PEERS } ?: throw IllegalStateException("Trust map count invalid")
        if (lines.size != count + 6 || lines[count + 3] != END) throw IllegalStateException("Trust map length invalid")
        val unsigned = lines.take(count + 4).joinToString("\n", postfix = "\n")
            .toByteArray(StandardCharsets.UTF_8)
        val suppliedMac = runCatching { Base64.getDecoder().decode(lines[count + 4]) }.getOrNull()
            ?: throw IllegalStateException("Trust map MAC encoding invalid")
        if (!keyManager.verifyLocalMetadataMac(unsigned, suppliedMac))
            throw IllegalStateException("Trust map authentication failed")
        val result = linkedMapOf<String, String>()
        var previous: String? = null
        for (line in lines.subList(3, 3 + count)) {
            val fields = line.split('\t')
            if (fields.size != 2 || !validDeviceId(fields[0]) ||
                !fields[1].matches(Regex("[a-f0-9]{64}")) ||
                (previous != null && previous >= fields[0]) ||
                result.put(fields[0], fields[1]) != null) {
                throw IllegalStateException("Trust map entry invalid")
            }
            previous = fields[0]
        }
        return result
    }

    private fun writeBindings(bindings: Map<String, String>): Boolean {
        if (bindings.size > MAX_PEERS || bindings.any { !validDeviceId(it.key) ||
                !it.value.matches(Regex("[a-f0-9]{64}")) }) return false
        val rows = bindings.toSortedMap().map { (device, key) -> "$device\t$key" }
        val unsigned = buildString {
            append(HEADER).append('\n')
            append(VERSION).append('\n')
            append(bindings.size).append('\n')
            rows.forEach { append(it).append('\n') }
            append(END).append('\n')
        }.toByteArray(StandardCharsets.UTF_8)
        val mac = keyManager.computeLocalMetadataMac(unsigned) ?: return false
        val raw = String(unsigned, StandardCharsets.UTF_8) + Base64.getEncoder().encodeToString(mac) + "\n"
        if (raw.toByteArray(StandardCharsets.UTF_8).size > MAX_BYTES) return false
        return prefs.edit().putString(KEY_BINDINGS, raw).commit()
    }

    private fun validDeviceId(value: String) =
        value.matches(Regex("[a-zA-Z0-9._-]{8,80}"))

    companion object {
        private const val KEY_BINDINGS = "bindings"
        private const val HEADER = "ORION-PEER-BINDINGS"
        private const val VERSION = "1"
        private const val END = "END"
        private const val MAX_PEERS = 64
        private const val MAX_BYTES = 16 * 1024
    }
}
