package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val peerUid: String = "",
    val peerPhone: String = "",
    val peerDeviceAddress: String = "",
    val peerPublicKey: String = "",
    val groupChat: Boolean = false,
    val memberUidsCsv: String = "",
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageTimeMs: Long = System.currentTimeMillis(),
    val unreadCount: Int = 0,
    val typingIndicator: Boolean = false,
    val onlineStatus: Boolean = false,
    val lastSeenMs: Long = 0L,
    val lastTransport: String = "CLOUD",
    val pinned: Boolean = false
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["deliveryStatus"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String = "",
    val recipientId: String = "",
    val body: String,
    val encryptedPayload: String = "",
    val messageType: String = "TEXT", // TEXT, VOICE, IMAGE, VIDEO, DOCUMENT, LOCATION
    val transport: String = "QUEUED", // CLOUD, BLUETOOTH, WIFI_DIRECT, RELAY, SMS, QUEUED
    val deliveryStatus: String = "PENDING", // PENDING, QUEUED, SENT, DELIVERED, READ, FAILED
    val replyToId: String = "",
    val replyToPreview: String = "",
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val reactionSummary: String = "",
    val attachmentUri: String = "",
    val attachmentName: String = "",
    val attachmentSize: Long = 0L,
    val durationSec: Int = 0,
    val hopCount: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val syncedToCloud: Boolean = false
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val uid: String,
    val displayName: String,
    val handle: String = "",
    val phoneNumber: String = "",
    val about: String = "",
    val publicKey: String = "",
    val safetyNumber: String = "",
    val source: String = "CLOUD", // CLOUD, DEVICE, MANUAL, NEARBY
    val onlineStatus: Boolean = false,
    val lastSeenMs: Long = 0L,
    val blocked: Boolean = false
)

@Entity(tableName = "call_logs")
data class CallLogEntity(
    @PrimaryKey val id: String,
    val peerUid: String,
    val peerName: String,
    val callType: String = "AUDIO", // AUDIO, VIDEO
    val direction: String = "OUTGOING", // INCOMING, OUTGOING, MISSED
    val callState: String = "ENDED",
    val durationSec: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "statuses")
data class StatusEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val authorName: String,
    val textContent: String,
    val bgColorHex: String = "#0B6B5A",
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 86_400_000L,
    val viewed: Boolean = false
)

@Entity(tableName = "relay_packets")
data class RelayPacketEntity(
    @PrimaryKey val packetId: String,
    val targetUid: String,
    val originUid: String,
    val encryptedEnvelopeJson: String,
    val hopCount: Int = 0,
    val maxHops: Int = 4,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val delivered: Boolean = false
)
