package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val about: String = "",
    val handle: String = "",
    val publicKey: String = "",
    val safetyNumber: String = "",
    val relayConsent: Boolean = false,
    val showLastSeen: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    val discoverable: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val about: String = "",
    val handle: String = "",
    val publicKey: String = "",
    val safetyNumber: String = "",
    val discoverable: Boolean = true,
    val onlineStatus: Boolean = false,
    @ServerTimestamp val lastSeen: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ConversationDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val title: String = "",
    val groupChat: Boolean = false,
    val memberUids: List<String> = emptyList(),
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    val typingUserIds: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MessageDoc(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val memberUids: List<String> = emptyList(),
    val body: String = "",
    val encryptedPayload: String = "",
    val messageType: String = "TEXT",
    val transport: String = "CLOUD",
    val status: String = "SENT",
    val replyToId: String = "",
    val replyToPreview: String = "",
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val reactionSummary: String = "",
    val attachmentName: String = "",
    val attachmentSize: Long = 0L,
    val durationSec: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StatusDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val authorName: String = "",
    val viewerUids: List<String> = emptyList(),
    val textContent: String = "",
    val bgColorHex: String = "#0B6B5A",
    @ServerTimestamp val createdAt: Timestamp? = null,
    val expiresAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSignalDoc(
    @DocumentId val id: String = "",
    val callerId: String = "",
    val calleeId: String = "",
    val memberUids: List<String> = emptyList(),
    val callerName: String = "",
    val callType: String = "AUDIO",
    val callState: String = "RINGING",
    val sdpOffer: String = "",
    val sdpAnswer: String = "",
    val durationSec: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BlockedUserDoc(
    @DocumentId val id: String = "",
    val blockedUid: String = "",
    val displayName: String = "",
    val reason: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
