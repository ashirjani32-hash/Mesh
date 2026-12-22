package com.example.data.remote

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date

class FirestoreChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun <T> safeSnapshotFlow(
        uid: String,
        op: OperationType,
        path: String,
        source: Flow<T>
    ): Flow<T> = source.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }

    // --- User Profile & Public Discovery ---

    suspend fun upsertUserProfiles(
        displayName: String,
        email: String,
        phoneNumber: String,
        about: String,
        handle: String,
        publicKey: String,
        safetyNumber: String,
        relayConsent: Boolean,
        showLastSeen: Boolean,
        readReceiptsEnabled: Boolean,
        discoverable: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val privatePath = "users/$uid"
        val publicPath = "public_profiles/$uid"
        return try {
            val safeName = displayName.trim().ifBlank { "MeshLink User" }.take(80)
            val safeAbout = about.trim().take(200)
            val safePhone = phoneNumber.trim().take(32)
            val safeHandle = handle.trim().lowercase().take(40)
            val privateRef = db.collection("users").document(uid)
            val publicRef = db.collection("public_profiles").document(uid)

            val privateExists = privateRef.get().await().exists()
            if (!privateExists) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to email.take(200),
                    "phoneNumber" to safePhone,
                    "about" to safeAbout,
                    "handle" to safeHandle,
                    "publicKey" to publicKey.take(512),
                    "safetyNumber" to safetyNumber.take(120),
                    "relayConsent" to relayConsent,
                    "showLastSeen" to showLastSeen,
                    "readReceiptsEnabled" to readReceiptsEnabled,
                    "discoverable" to discoverable,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                privateRef.set(payload).await()
            } else {
                privateRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to email.take(200),
                        "phoneNumber" to safePhone,
                        "about" to safeAbout,
                        "handle" to safeHandle,
                        "publicKey" to publicKey.take(512),
                        "safetyNumber" to safetyNumber.take(120),
                        "relayConsent" to relayConsent,
                        "showLastSeen" to showLastSeen,
                        "readReceiptsEnabled" to readReceiptsEnabled,
                        "discoverable" to discoverable,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val publicExists = publicRef.get().await().exists()
            if (!publicExists) {
                val publicPayload = mapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "about" to safeAbout,
                    "handle" to safeHandle,
                    "publicKey" to publicKey.take(512),
                    "safetyNumber" to safetyNumber.take(120),
                    "discoverable" to discoverable,
                    "onlineStatus" to true,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                publicRef.set(publicPayload).await()
            } else {
                publicRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "about" to safeAbout,
                        "handle" to safeHandle,
                        "publicKey" to publicKey.take(512),
                        "safetyNumber" to safetyNumber.take(120),
                        "discoverable" to discoverable,
                        "onlineStatus" to true,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "$privatePath | $publicPath")
            Result.failure(e)
        }
    }

    suspend fun updatePresence(online: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "public_profiles/$uid"
        return try {
            val docRef = db.collection("public_profiles").document(uid)
            docRef.update(
                mapOf(
                    "onlineStatus" to online,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeDiscoverableProfiles(): Flow<List<PublicProfileDoc>> = flow {
        val uid = requireUserId()
        val path = "public_profiles"
        emitAll(
            safeSnapshotFlow(
                uid = uid,
                op = OperationType.LIST,
                path = path,
                source = db.collection("public_profiles")
                    .whereEqualTo("discoverable", true)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            PublicProfileDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
            )
        )
    }

    // --- Conversations ---

    fun observeConversations(): Flow<List<ConversationDoc>> = flow {
        val uid = requireUserId()
        val path = "conversations"
        emitAll(
            safeSnapshotFlow(
                uid = uid,
                op = OperationType.LIST,
                path = path,
                source = db.collection("conversations")
                    .whereArrayContains("memberUids", uid)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            ConversationDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
            )
        )
    }

    suspend fun createOrGetConversation(
        conversationId: String,
        title: String,
        groupChat: Boolean,
        memberUids: List<String>
    ): Result<Unit> {
        val path = "conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val cleanedMembers = (memberUids + uid).distinct().take(20)
            val docRef = db.collection("conversations").document(conversationId)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "title" to title.trim().ifBlank { "Chat" }.take(100),
                    "groupChat" to groupChat,
                    "memberUids" to cleanedMembers,
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "typingUserIds" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun setTypingStatus(conversationId: String, isTyping: Boolean): Result<Unit> {
        val path = "conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("conversations").document(conversationId)
            val update = if (isTyping) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)
            docRef.update(
                mapOf(
                    "typingUserIds" to update,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Messages ---

    fun observeMessages(conversationId: String): Flow<List<MessageDoc>> = flow {
        val uid = requireUserId()
        val path = "conversations/$conversationId/messages"
        emitAll(
            safeSnapshotFlow(
                uid = uid,
                op = OperationType.LIST,
                path = path,
                source = db.collection("conversations").document(conversationId)
                    .collection("messages")
                    .whereArrayContains("memberUids", uid)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            MessageDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                    }
            )
        )
    }

    suspend fun sendMessage(
        conversationId: String,
        messageId: String,
        memberUids: List<String>,
        body: String,
        encryptedPayload: String,
        messageType: String,
        transport: String,
        replyToId: String = "",
        replyToPreview: String = "",
        forwarded: Boolean = false,
        attachmentName: String = "",
        attachmentSize: Long = 0L,
        durationSec: Int = 0
    ): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val cleanedMembers = (memberUids + uid).distinct().take(20)
            val safeBody = body.take(4000)
            val msgRef = db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)

            val payload = mutableMapOf<String, Any?>(
                "conversationId" to conversationId,
                "senderId" to uid,
                "memberUids" to cleanedMembers,
                "body" to safeBody,
                "encryptedPayload" to encryptedPayload.take(8000).ifBlank { null },
                "messageType" to messageType,
                "transport" to transport,
                "status" to "SENT",
                "replyToId" to replyToId.take(128).ifBlank { null },
                "replyToPreview" to replyToPreview.take(200).ifBlank { null },
                "forwarded" to forwarded,
                "edited" to false,
                "deleted" to false,
                "attachmentName" to attachmentName.take(200).ifBlank { null },
                "attachmentSize" to if (attachmentSize > 0L) attachmentSize else null,
                "durationSec" to if (durationSec > 0) durationSec.toLong() else null,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            msgRef.set(payload).await()

            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "lastMessageText" to safeBody.take(500),
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun editMessage(conversationId: String, messageId: String, newBody: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "body" to newBody.take(4000),
                        "edited" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "body" to "This message was deleted",
                        "encryptedPayload" to "",
                        "deleted" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun reactToMessage(conversationId: String, messageId: String, reactionSummary: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "reactionSummary" to reactionSummary.take(200),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markMessageRead(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "status" to "READ",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Status Updates ---

    fun observeStatuses(): Flow<List<StatusDoc>> = flow {
        val uid = requireUserId()
        val path = "statuses"
        emitAll(
            safeSnapshotFlow(
                uid = uid,
                op = OperationType.LIST,
                path = path,
                source = db.collection("statuses")
                    .whereArrayContains("viewerUids", uid)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            StatusDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
            )
        )
    }

    suspend fun postStatus(
        statusId: String,
        authorName: String,
        viewerUids: List<String>,
        textContent: String,
        bgColorHex: String
    ): Result<Unit> {
        val path = "statuses/$statusId"
        return try {
            val uid = requireUserId()
            val cleanedViewers = (viewerUids + uid).distinct().take(50)
            val expiresAt = Timestamp(Date(System.currentTimeMillis() + 86_400_000L))
            db.collection("statuses").document(statusId).set(
                mapOf(
                    "userId" to uid,
                    "authorName" to authorName.trim().ifBlank { "MeshLink User" }.take(80),
                    "viewerUids" to cleanedViewers,
                    "textContent" to textContent.trim().take(500),
                    "bgColorHex" to bgColorHex.take(16),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "expiresAt" to expiresAt
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- Calls Signaling ---

    fun observeCalls(): Flow<List<CallSignalDoc>> = flow {
        val uid = requireUserId()
        val path = "calls"
        emitAll(
            safeSnapshotFlow(
                uid = uid,
                op = OperationType.LIST,
                path = path,
                source = db.collection("calls")
                    .whereArrayContains("memberUids", uid)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            CallSignalDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
            )
        )
    }

    suspend fun startCallSignal(
        callId: String,
        calleeId: String,
        callerName: String,
        callType: String,
        sdpOffer: String = ""
    ): Result<Unit> {
        val path = "calls/$callId"
        return try {
            val uid = requireUserId()
            val payload = mapOf<String, Any?>(
                "callerId" to uid,
                "calleeId" to calleeId,
                "memberUids" to listOf(uid, calleeId),
                "callerName" to callerName.trim().ifBlank { "MeshLink User" }.take(80),
                "callType" to callType,
                "callState" to "RINGING",
                "sdpOffer" to sdpOffer.ifBlank { null },
                "durationSec" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("calls").document(callId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCallSignal(
        callId: String,
        callState: String,
        durationSec: Int = 0,
        sdpAnswer: String = ""
    ): Result<Unit> {
        val path = "calls/$callId"
        return try {
            requireUserId()
            val payload = mutableMapOf<String, Any>(
                "callState" to callState,
                "durationSec" to durationSec.toLong(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (sdpAnswer.isNotBlank()) payload["sdpAnswer"] = sdpAnswer.take(12000)
            db.collection("calls").document(callId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Block & Report ---

    suspend fun blockUser(blockedUid: String, displayName: String, reason: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/blocked/$blockedUid"
        return try {
            db.collection("users").document(uid)
                .collection("blocked").document(blockedUid)
                .set(
                    mapOf(
                        "blockedUid" to blockedUid,
                        "displayName" to displayName.take(80),
                        "reason" to reason.take(300),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(blockedUid: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/blocked/$blockedUid"
        return try {
            db.collection("users").document(uid)
                .collection("blocked").document(blockedUid)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun submitReport(reportId: String, reportedUserId: String, reason: String): Result<Unit> {
        val path = "reports/$reportId"
        return try {
            val uid = requireUserId()
            db.collection("reports").document(reportId).set(
                mapOf(
                    "reporterId" to uid,
                    "reportedUserId" to reportedUserId,
                    "reason" to reason.trim().ifBlank { "Reported by user" }.take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
