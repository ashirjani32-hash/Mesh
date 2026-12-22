package com.example.transport

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.MeshLinkApp
import com.example.crypto.E2EEncryptionManager
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Receives genuine incoming SMS messages from the cellular SIM network and stores them
 * into the matching MeshLink Room conversation. Auto-decrypts `ML1:` encrypted envelopes
 * when the sender's MeshLink public key is available.
 */
class IncomingSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val smsParts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (smsParts.isNullOrEmpty()) return

        val pendingResult = goAsync()
        val app = context.applicationContext as? MeshLinkApp ?: run {
            pendingResult.finish()
            return
        }

        // Merge multipart SMS segments per sender
        val grouped = smsParts.groupBy { it.originatingAddress.orEmpty() }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = app.database.meshLinkDao()
                for ((rawSender, parts) in grouped) {
                    val senderPhone = rawSender.filter { it.isDigit() || it == '+' }.ifBlank { continue }
                    val digitsKey = senderPhone.filter { it.isDigit() }.takeLast(12)
                    val fullBody = parts.joinToString("") { it.messageBody.orEmpty() }
                    if (fullBody.isBlank()) continue

                    val convId = "local_phone_$digitsKey"
                    val existingConv = dao.getConversationById(convId)
                    val decrypted = if (fullBody.startsWith(E2EEncryptionManager.ENVELOPE_PREFIX)) {
                        app.encryption.decryptEnvelope(fullBody, existingConv?.peerPublicKey?.ifBlank { null })
                            ?: fullBody
                    } else {
                        fullBody
                    }

                    val now = System.currentTimeMillis()
                    if (existingConv == null) {
                        dao.upsertConversation(
                            ConversationEntity(
                                id = convId,
                                title = senderPhone,
                                peerUid = "phone_$digitsKey",
                                peerPhone = senderPhone,
                                groupChat = false,
                                memberUidsCsv = "phone_$digitsKey",
                                lastMessageText = decrypted.take(120),
                                lastMessageSenderId = "phone_$digitsKey",
                                lastMessageTimeMs = now,
                                unreadCount = 1,
                                lastTransport = TransportChannel.SMS.name
                            )
                        )
                    } else {
                        dao.upsertConversation(
                            existingConv.copy(
                                lastMessageText = decrypted.take(120),
                                lastMessageSenderId = "phone_$digitsKey",
                                lastMessageTimeMs = now,
                                unreadCount = existingConv.unreadCount + 1,
                                lastTransport = TransportChannel.SMS.name
                            )
                        )
                    }

                    dao.upsertMessage(
                        MessageEntity(
                            id = "sms_in_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                            conversationId = convId,
                            senderId = "phone_$digitsKey",
                            senderName = existingConv?.title ?: senderPhone,
                            recipientId = "",
                            body = decrypted,
                            encryptedPayload = if (fullBody.startsWith(E2EEncryptionManager.ENVELOPE_PREFIX)) fullBody else "",
                            messageType = "TEXT",
                            transport = TransportChannel.SMS.name,
                            deliveryStatus = "DELIVERED",
                            createdAtMs = now,
                            updatedAtMs = now,
                            syncedToCloud = false
                        )
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
