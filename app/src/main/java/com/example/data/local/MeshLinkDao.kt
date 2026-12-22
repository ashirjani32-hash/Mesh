package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MeshLinkDao {

    // Conversations
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, lastMessageTimeMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(conversations: List<ConversationEntity>)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun markConversationRead(id: String)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    // Messages
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtMs ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE body LIKE '%' || :query || '%' AND deleted = 0 ORDER BY createdAtMs DESC LIMIT 100")
    fun searchMessages(query: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE deliveryStatus IN ('PENDING', 'QUEUED') ORDER BY createdAtMs ASC")
    fun observeQueuedMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE deliveryStatus IN ('PENDING', 'QUEUED') ORDER BY createdAtMs ASC")
    suspend fun getQueuedMessagesOnce(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE syncedToCloud = 0 AND deleted = 0 ORDER BY createdAtMs ASC")
    suspend fun getUnsyncedCloudMessages(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("UPDATE messages SET deliveryStatus = :status, transport = :transport, syncedToCloud = :synced, updatedAtMs = :nowMs WHERE id = :messageId")
    suspend fun updateDeliveryStatus(messageId: String, status: String, transport: String, synced: Boolean, nowMs: Long = System.currentTimeMillis())

    @Query("UPDATE messages SET body = :newBody, edited = 1, updatedAtMs = :nowMs WHERE id = :messageId")
    suspend fun editMessageBody(messageId: String, newBody: String, nowMs: Long = System.currentTimeMillis())

    @Query("UPDATE messages SET body = 'This message was deleted', encryptedPayload = '', deleted = 1, updatedAtMs = :nowMs WHERE id = :messageId")
    suspend fun softDeleteMessage(messageId: String, nowMs: Long = System.currentTimeMillis())

    @Query("UPDATE messages SET reactionSummary = :reactionSummary, updatedAtMs = :nowMs WHERE id = :messageId")
    suspend fun updateReaction(messageId: String, reactionSummary: String, nowMs: Long = System.currentTimeMillis())

    // Contacts
    @Query("SELECT * FROM contacts ORDER BY blocked ASC, displayName ASC")
    fun observeContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE blocked = 1 ORDER BY displayName ASC")
    fun observeBlockedContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE uid = :uid LIMIT 1")
    suspend fun getContactByUid(uid: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContact(contact: ContactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContacts(contacts: List<ContactEntity>)

    @Query("UPDATE contacts SET blocked = :blocked WHERE uid = :uid")
    suspend fun setContactBlocked(uid: String, blocked: Boolean)

    // Call Logs
    @Query("SELECT * FROM call_logs ORDER BY timestampMs DESC")
    fun observeCallLogs(): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCallLog(log: CallLogEntity)

    // Statuses
    @Query("SELECT * FROM statuses WHERE expiresAtMs > :nowMs ORDER BY createdAtMs DESC")
    fun observeActiveStatuses(nowMs: Long = System.currentTimeMillis()): Flow<List<StatusEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStatus(status: StatusEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStatuses(statuses: List<StatusEntity>)

    @Query("UPDATE statuses SET viewed = 1 WHERE id = :id")
    suspend fun markStatusViewed(id: String)

    // Store-and-Forward Relay Packets
    @Query("SELECT * FROM relay_packets WHERE delivered = 0 ORDER BY receivedAtMs ASC")
    fun observePendingRelayPackets(): Flow<List<RelayPacketEntity>>

    @Query("SELECT * FROM relay_packets WHERE delivered = 0 AND hopCount < maxHops ORDER BY receivedAtMs ASC")
    suspend fun getRelayPacketsToForward(): List<RelayPacketEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelayPacket(packet: RelayPacketEntity)

    @Query("UPDATE relay_packets SET delivered = 1 WHERE packetId = :packetId")
    suspend fun markRelayDelivered(packetId: String)

    @Query("DELETE FROM conversations")
    suspend fun clearConversations()

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    @Query("DELETE FROM contacts")
    suspend fun clearContacts()

    @Query("DELETE FROM call_logs")
    suspend fun clearCallLogs()

    @Query("DELETE FROM statuses")
    suspend fun clearStatuses()

    @Query("DELETE FROM relay_packets")
    suspend fun clearRelayPackets()
}
