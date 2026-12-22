package com.example.transport

import org.json.JSONObject

enum class TransportChannel(val label: String) {
    CLOUD("Cloud"),
    BLUETOOTH("Bluetooth"),
    WIFI_DIRECT("Wi-Fi Direct"),
    RELAY("Mesh Relay"),
    SMS("SIM SMS"),
    QUEUED("Queued")
}

data class DiscoveredPeer(
    val address: String,
    val name: String,
    val channel: TransportChannel,
    val bonded: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val peerUid: String = "",
    val publicKey: String = ""
)

data class TransportLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val channel: TransportChannel,
    val message: String,
    val error: Boolean = false
)

/**
 * Framed wire packet sent across Bluetooth RFCOMM and Wi-Fi Direct TCP sockets.
 *
 * Types:
 * - MSG: encrypted peer-to-peer message (or relay envelope)
 * - ACK: genuine receipt confirmation sent back only after recipient stores the message
 * - HELLO: lightweight identity + ECDH public key exchange on connection establishment
 */
data class MeshPacket(
    val packetId: String,
    val type: String, // MSG, ACK, HELLO
    val conversationId: String,
    val senderUid: String,
    val senderName: String,
    val recipientUid: String,
    val encryptedPayload: String,
    val senderPublicKey: String = "",
    val messageType: String = "TEXT",
    val hopCount: Int = 0,
    val maxHops: Int = 4,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJsonLine(): String = JSONObject().apply {
        put("packetId", packetId)
        put("type", type)
        put("conversationId", conversationId)
        put("senderUid", senderUid)
        put("senderName", senderName)
        put("recipientUid", recipientUid)
        put("encryptedPayload", encryptedPayload)
        put("senderPublicKey", senderPublicKey)
        put("messageType", messageType)
        put("hopCount", hopCount)
        put("maxHops", maxHops)
        put("timestampMs", timestampMs)
    }.toString()

    companion object {
        fun fromJsonLine(line: String): MeshPacket? = runCatching {
            val obj = JSONObject(line)
            MeshPacket(
                packetId = obj.getString("packetId"),
                type = obj.getString("type"),
                conversationId = obj.optString("conversationId", ""),
                senderUid = obj.optString("senderUid", ""),
                senderName = obj.optString("senderName", "Nearby Peer"),
                recipientUid = obj.optString("recipientUid", ""),
                encryptedPayload = obj.optString("encryptedPayload", ""),
                senderPublicKey = obj.optString("senderPublicKey", ""),
                messageType = obj.optString("messageType", "TEXT"),
                hopCount = obj.optInt("hopCount", 0),
                maxHops = obj.optInt("maxHops", 4),
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}
