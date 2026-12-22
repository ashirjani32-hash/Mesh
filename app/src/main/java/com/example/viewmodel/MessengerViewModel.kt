package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2EEncryptionManager
import com.example.data.contacts.DeviceContactsReader
import com.example.data.local.AppPreferences
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MeshLinkDao
import com.example.data.local.MessageEntity
import com.example.data.local.StatusEntity
import com.example.data.remote.FirestoreChatRepository
import com.example.media.VoiceRecorderManager
import com.example.transport.OfflineTransportManager
import com.example.transport.SimSmsManager
import com.example.transport.SmsFallbackHelper
import com.example.transport.TransportChannel
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

class MessengerViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val initialDisplayName: String,
    private val initialEmail: String,
    private val dao: MeshLinkDao,
    private val prefs: AppPreferences,
    val encryption: E2EEncryptionManager,
    private val remoteRepo: FirestoreChatRepository
) : ViewModel() {

    private val _state = MutableStateFlow(
        MessengerUiState(
            currentUserId = currentUserId,
            displayName = initialDisplayName.ifBlank { "MeshLink User" },
            email = initialEmail,
            safetyNumber = encryption.getSafetyNumber(),
            publicKey = encryption.getPublicKeyBase64()
        )
    )
    val state: StateFlow<MessengerUiState> = _state.asStateFlow()

    val voiceManager = VoiceRecorderManager(appContext)

    val simSmsManager = SimSmsManager(appContext) { event ->
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateDeliveryStatus(event.messageId, event.status, TransportChannel.SMS.name, synced = false)
            showToast(event.detail)
        }
    }

    val transportManager = OfflineTransportManager(
        context = appContext,
        dao = dao,
        encryption = encryption,
        scope = viewModelScope,
        getCurrentUid = { currentUserId },
        getCurrentDisplayName = { _state.value.displayName },
        getRelayConsent = { _state.value.relayConsent },
        onOnlineRestored = { syncUnsyncedToCloud() }
    )

    private var activeCallTimerJob: Job? = null
    private var activeMessageSyncJob: Job? = null
    private val messageListeners = mutableSetOf<String>()

    init {
        observeLocalData()
        observePreferences()
        observeTransport()
        observeRemoteData()
        viewModelScope.launch(Dispatchers.IO) {
            syncProfileToCloud()
            if (transportManager.isOnline.value) {
                syncUnsyncedToCloud()
            }
        }
    }

    private fun observeLocalData() {
        viewModelScope.launch {
            dao.observeConversations().collect { list ->
                _state.update { it.copy(conversations = list) }
            }
        }
        viewModelScope.launch {
            dao.observeContacts().collect { list ->
                _state.update { it.copy(contacts = list) }
            }
        }
        viewModelScope.launch {
            dao.observeBlockedContacts().collect { list ->
                _state.update { it.copy(blockedContacts = list) }
            }
        }
        viewModelScope.launch {
            dao.observeCallLogs().collect { list ->
                _state.update { it.copy(callLogs = list) }
            }
        }
        viewModelScope.launch {
            dao.observeActiveStatuses().collect { list ->
                _state.update { it.copy(statuses = list) }
            }
        }
        viewModelScope.launch {
            dao.observeQueuedMessages().collect { list ->
                _state.update { it.copy(queuedMessages = list) }
            }
        }
        viewModelScope.launch {
            dao.observePendingRelayPackets().collect { list ->
                _state.update { it.copy(relayPackets = list) }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch { prefs.themeMode.collect { v -> _state.update { it.copy(themeMode = v) } } }
        viewModelScope.launch { prefs.relayConsent.collect { v -> _state.update { it.copy(relayConsent = v) } } }
        viewModelScope.launch { prefs.showLastSeen.collect { v -> _state.update { it.copy(showLastSeen = v) } } }
        viewModelScope.launch { prefs.readReceipts.collect { v -> _state.update { it.copy(readReceipts = v) } } }
        viewModelScope.launch { prefs.discoverable.collect { v -> _state.update { it.copy(discoverable = v) } } }
        viewModelScope.launch { prefs.encryptSmsFallback.collect { v -> _state.update { it.copy(encryptSmsFallback = v) } } }
        viewModelScope.launch { prefs.phoneNumber.collect { v -> _state.update { it.copy(phoneNumber = v) } } }
        viewModelScope.launch { prefs.localHandle.collect { v -> _state.update { it.copy(handle = v) } } }
        viewModelScope.launch { prefs.profileAbout.collect { v -> _state.update { it.copy(about = v) } } }
    }

    private fun observeTransport() {
        viewModelScope.launch {
            transportManager.isOnline.collect { online ->
                _state.update { it.copy(isOnline = online) }
                if (online) {
                    remoteRepo.updatePresence(true)
                }
            }
        }
        viewModelScope.launch {
            simSmsManager.carrierLabel.collect { label ->
                _state.update { it.copy(simCarrierLabel = label) }
            }
        }
        viewModelScope.launch {
            simSmsManager.hasSendPermission.collect { ok ->
                _state.update { it.copy(hasSendSmsPermission = ok) }
            }
        }
        viewModelScope.launch {
            simSmsManager.hasReceivePermission.collect { ok ->
                _state.update { it.copy(hasReceiveSmsPermission = ok) }
            }
        }
        viewModelScope.launch {
            simSmsManager.simCards.collect { list ->
                _state.update { it.copy(simCards = list) }
            }
        }
        viewModelScope.launch {
            simSmsManager.selectedSubscriptionId.collect { id ->
                _state.update { it.copy(selectedSimSubscriptionId = id) }
            }
        }
        viewModelScope.launch {
            transportManager.discoveredPeers.collect { peers ->
                _state.update { it.copy(discoveredPeers = peers) }
            }
        }
        viewModelScope.launch {
            transportManager.logs.collect { logs ->
                _state.update { it.copy(transportLogs = logs) }
            }
        }
        viewModelScope.launch {
            combine(
                transportManager.bluetoothService.isAvailable,
                transportManager.bluetoothService.isEnabled,
                transportManager.bluetoothService.isScanning,
                transportManager.bluetoothService.isListening
            ) { avail, enabled, scanning, listening ->
                listOf(avail, enabled, scanning, listening)
            }.collect { flags ->
                _state.update {
                    it.copy(
                        bluetoothAvailable = flags[0],
                        bluetoothEnabled = flags[1],
                        bluetoothScanning = flags[2],
                        bluetoothListening = flags[3]
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                transportManager.wifiDirectService.isAvailable,
                transportManager.wifiDirectService.isDiscovering,
                transportManager.wifiDirectService.groupOwnerHost
            ) { avail, disc, host ->
                Triple(avail, disc, host)
            }.collect { (avail, disc, host) ->
                _state.update {
                    it.copy(
                        wifiDirectAvailable = avail,
                        wifiDirectDiscovering = disc,
                        wifiDirectHost = host
                    )
                }
            }
        }
    }

    private fun observeRemoteData() {
        // Discoverable contacts from Firestore
        viewModelScope.launch {
            remoteRepo.observeDiscoverableProfiles()
                .catch { error ->
                    unwrapOrRethrow(error, "observeDiscoverableProfiles")
                }
                .collect { profiles ->
                    val entities = profiles.filter { it.userId != currentUserId }.map { doc ->
                        val existing = dao.getContactByUid(doc.userId)
                        ContactEntity(
                            uid = doc.userId,
                            displayName = doc.displayName.ifBlank { "MeshLink User" },
                            handle = doc.handle,
                            phoneNumber = existing?.phoneNumber ?: "",
                            about = doc.about,
                            publicKey = doc.publicKey,
                            safetyNumber = doc.safetyNumber,
                            source = "CLOUD",
                            onlineStatus = doc.onlineStatus,
                            lastSeenMs = doc.lastSeen?.toDate()?.time ?: 0L,
                            blocked = existing?.blocked ?: false
                        )
                    }
                    if (entities.isNotEmpty()) dao.upsertContacts(entities)
                }
        }

        // Conversations from Firestore
        viewModelScope.launch {
            remoteRepo.observeConversations()
                .catch { error -> unwrapOrRethrow(error, "observeConversations") }
                .collect { docs ->
                    docs.forEach { doc ->
                        val otherUid = doc.memberUids.firstOrNull { it != currentUserId }.orEmpty()
                        val contact = if (otherUid.isNotBlank()) dao.getContactByUid(otherUid) else null
                        val existing = dao.getConversationById(doc.id)
                        val title = if (doc.groupChat) doc.title else contact?.displayName ?: doc.title
                        dao.upsertConversation(
                            ConversationEntity(
                                id = doc.id,
                                title = title.ifBlank { "Chat" },
                                peerUid = otherUid,
                                peerPhone = existing?.peerPhone ?: contact?.phoneNumber.orEmpty(),
                                peerDeviceAddress = existing?.peerDeviceAddress.orEmpty(),
                                peerPublicKey = contact?.publicKey ?: existing?.peerPublicKey.orEmpty(),
                                groupChat = doc.groupChat,
                                memberUidsCsv = doc.memberUids.joinToString(","),
                                lastMessageText = doc.lastMessageText.ifBlank { existing?.lastMessageText.orEmpty() },
                                lastMessageSenderId = doc.lastMessageSenderId,
                                lastMessageTimeMs = doc.lastMessageAt?.toDate()?.time ?: existing?.lastMessageTimeMs ?: System.currentTimeMillis(),
                                unreadCount = existing?.unreadCount ?: 0,
                                typingIndicator = doc.typingUserIds.any { it != currentUserId },
                                onlineStatus = contact?.onlineStatus ?: false,
                                lastSeenMs = contact?.lastSeenMs ?: 0L,
                                lastTransport = existing?.lastTransport ?: "CLOUD",
                                pinned = existing?.pinned ?: false
                            )
                        )
                    }
                }
        }

        // Statuses from Firestore
        viewModelScope.launch {
            remoteRepo.observeStatuses()
                .catch { error -> unwrapOrRethrow(error, "observeStatuses") }
                .collect { docs ->
                    val entities = docs.map { doc ->
                        StatusEntity(
                            id = doc.id,
                            userId = doc.userId,
                            authorName = doc.authorName,
                            textContent = doc.textContent,
                            bgColorHex = doc.bgColorHex,
                            createdAtMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                            expiresAtMs = doc.expiresAt?.toDate()?.time ?: (System.currentTimeMillis() + 86_400_000L)
                        )
                    }
                    if (entities.isNotEmpty()) dao.upsertStatuses(entities)
                }
        }

        // Real-time call signaling from Firestore
        viewModelScope.launch {
            remoteRepo.observeCalls()
                .catch { error -> unwrapOrRethrow(error, "observeCalls") }
                .collect { calls ->
                    val incoming = calls.firstOrNull { it.calleeId == currentUserId && it.callState == "RINGING" }
                    _state.update { it.copy(incomingCallSignal = incoming) }
                    val active = _state.value.activeCall
                    if (active != null) {
                        val updated = calls.firstOrNull { it.id == active.callId }
                        if (updated != null) {
                            when (updated.callState) {
                                "ACCEPTED" -> {
                                    if (active.callState != "ACCEPTED") startCallTimer()
                                    _state.update {
                                        it.copy(
                                            activeCall = active.copy(
                                                callState = "ACCEPTED",
                                                statusNote = "Signaling accepted • WebRTC media channel ready"
                                            )
                                        )
                                    }
                                }
                                "DECLINED", "ENDED", "MISSED" -> {
                                    endLocalCallState(updated.callState)
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun unwrapOrRethrow(error: Throwable, source: String) {
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) throw error
        Log.w(TAG, "$source stream error", fsError ?: error)
    }

    fun observeMessagesForChat(conversationId: String): Flow<List<MessageEntity>> {
        if (!messageListeners.contains(conversationId) && !conversationId.startsWith("local_")) {
            messageListeners.add(conversationId)
            viewModelScope.launch {
                remoteRepo.observeMessages(conversationId)
                    .catch { error ->
                        messageListeners.remove(conversationId)
                        unwrapOrRethrow(error, "observeMessages($conversationId)")
                    }
                    .collect { docs ->
                        val conv = dao.getConversationById(conversationId)
                        val mapped = docs.map { doc ->
                            val decrypted = if (doc.encryptedPayload.startsWith(E2EEncryptionManager.ENVELOPE_PREFIX)) {
                                encryption.decryptEnvelope(doc.encryptedPayload, conv?.peerPublicKey)
                                    ?: doc.body
                            } else {
                                doc.body
                            }
                            MessageEntity(
                                id = doc.id,
                                conversationId = doc.conversationId,
                                senderId = doc.senderId,
                                body = decrypted,
                                encryptedPayload = doc.encryptedPayload,
                                messageType = doc.messageType,
                                transport = doc.transport,
                                deliveryStatus = doc.status,
                                replyToId = doc.replyToId,
                                replyToPreview = doc.replyToPreview,
                                forwarded = doc.forwarded,
                                edited = doc.edited,
                                deleted = doc.deleted,
                                reactionSummary = doc.reactionSummary,
                                attachmentName = doc.attachmentName,
                                attachmentSize = doc.attachmentSize,
                                durationSec = doc.durationSec.toInt(),
                                createdAtMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                                updatedAtMs = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                                syncedToCloud = true
                            )
                        }
                        if (mapped.isNotEmpty()) dao.upsertMessages(mapped)
                        // Mark incoming messages read if privacy toggle enabled
                        if (_state.value.readReceipts) {
                            docs.filter { it.senderId != currentUserId && it.status != "READ" }
                                .forEach { remoteRepo.markMessageRead(conversationId, it.id) }
                        }
                    }
            }
        }
        return dao.observeMessages(conversationId)
    }

    fun searchMessages(query: String): Flow<List<MessageEntity>> = dao.searchMessages(query.trim())

    fun markConversationRead(conversationId: String) {
        viewModelScope.launch { dao.markConversationRead(conversationId) }
    }

    // --- Sending & Managing Messages (Online Cloud + Offline Mesh + Honest Queue) ---

    fun sendMessage(
        conversationId: String,
        body: String,
        messageType: String = "TEXT",
        replyToId: String = "",
        replyToPreview: String = "",
        forwarded: Boolean = false,
        attachmentUri: String = "",
        attachmentName: String = "",
        attachmentSize: Long = 0L,
        durationSec: Int = 0,
        forceOfflineMesh: Boolean = false
    ) {
        val text = body.trim()
        if (text.isEmpty() && attachmentName.isEmpty() && attachmentUri.isEmpty()) return
        val messageId = "m_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        viewModelScope.launch(Dispatchers.IO) {
            val conv = dao.getConversationById(conversationId) ?: return@launch
            val members = conv.memberUidsCsv.split(",").filter { it.isNotBlank() }.ifEmpty { listOf(currentUserId) }
            val encrypted = encryption.encryptForPeer(text, conv.peerPublicKey.ifBlank { null })
            val entity = MessageEntity(
                id = messageId,
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = _state.value.displayName,
                recipientId = conv.peerUid,
                body = text.ifBlank { attachmentName },
                encryptedPayload = encrypted,
                messageType = messageType,
                transport = TransportChannel.QUEUED.name,
                deliveryStatus = "QUEUED",
                replyToId = replyToId,
                replyToPreview = replyToPreview.take(160),
                forwarded = forwarded,
                attachmentUri = attachmentUri,
                attachmentName = attachmentName,
                attachmentSize = attachmentSize,
                durationSec = durationSec,
                syncedToCloud = false
            )
            dao.upsertMessage(entity)
            dao.upsertConversation(
                conv.copy(
                    lastMessageText = entity.body.take(120),
                    lastMessageSenderId = currentUserId,
                    lastMessageTimeMs = entity.createdAtMs,
                    lastTransport = entity.transport
                )
            )

            val shouldUseCloud = !forceOfflineMesh &&
                _state.value.isOnline &&
                !conversationId.startsWith("local_") &&
                !conv.peerUid.startsWith("phone_")

            if (shouldUseCloud) {
                remoteRepo.createOrGetConversation(conversationId, conv.title, conv.groupChat, members)
                val res = remoteRepo.sendMessage(
                    conversationId = conversationId,
                    messageId = messageId,
                    memberUids = members,
                    body = entity.body,
                    encryptedPayload = encrypted,
                    messageType = messageType,
                    transport = TransportChannel.CLOUD.name,
                    replyToId = replyToId,
                    replyToPreview = replyToPreview,
                    forwarded = forwarded,
                    attachmentName = attachmentName,
                    attachmentSize = attachmentSize,
                    durationSec = durationSec
                )
                if (res.isSuccess) {
                    dao.updateDeliveryStatus(messageId, "SENT", TransportChannel.CLOUD.name, synced = true)
                    dao.upsertConversation(conv.copy(lastMessageText = entity.body.take(120), lastMessageSenderId = currentUserId, lastMessageTimeMs = entity.createdAtMs, lastTransport = TransportChannel.CLOUD.name))
                } else {
                    val (delivered, ch) = transportManager.attemptOfflineSend(entity, conv.peerDeviceAddress, conv.peerPublicKey)
                    if (!delivered) showToast("Queued offline — will retry when connected.")
                    else showToast("Delivered via ${ch.label}.")
                }
            } else if (!forceOfflineMesh && conv.peerPhone.isNotBlank() && simSmsManager.hasSendPermission.value) {
                val res = simSmsManager.sendDirectSms(
                    messageId = messageId,
                    phoneNumber = conv.peerPhone,
                    body = entity.body,
                    encryptForMeshLink = _state.value.encryptSmsFallback,
                    encryption = encryption,
                    peerPublicKey = conv.peerPublicKey
                )
                if (res.isSuccess) {
                    dao.updateDeliveryStatus(messageId, "PENDING", TransportChannel.SMS.name, synced = false)
                    dao.upsertConversation(conv.copy(lastMessageText = entity.body.take(120), lastMessageSenderId = currentUserId, lastMessageTimeMs = entity.createdAtMs, lastTransport = TransportChannel.SMS.name))
                    showToast("Sending via SIM SMS network… awaiting carrier confirmation.")
                } else {
                    dao.updateDeliveryStatus(messageId, "FAILED", TransportChannel.SMS.name, synced = false)
                    showToast(res.exceptionOrNull()?.message ?: "SIM SMS failed — check SIM balance or signal.")
                }
            } else {
                val (delivered, ch) = transportManager.attemptOfflineSend(entity, conv.peerDeviceAddress, conv.peerPublicKey)
                if (delivered) {
                    dao.upsertConversation(conv.copy(lastMessageText = entity.body.take(120), lastMessageSenderId = currentUserId, lastMessageTimeMs = entity.createdAtMs, lastTransport = ch.name))
                    showToast("Verified delivered via ${ch.label}.")
                } else {
                    showToast(
                        if (conv.peerPhone.isNotBlank()) "Grant SIM SMS permission or open Messages app to send offline."
                        else "Add contact's phone number to send long-distance SIM SMS."
                    )
                }
            }
        }
    }

    fun sendDirectSmsToNumber(phoneNumber: String, body: String, onConversationReady: ((String) -> Unit)? = null) {
        val cleanPhone = phoneNumber.filter { it.isDigit() || it == '+' }
        val text = body.trim()
        if (cleanPhone.length < 6 || text.isEmpty()) {
            showToast("Enter a valid mobile number and message.")
            return
        }
        val digitsKey = cleanPhone.filter { it.isDigit() }.takeLast(12)
        val convId = "local_phone_$digitsKey"
        val messageId = "sms_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        viewModelScope.launch(Dispatchers.IO) {
            val existing = dao.getConversationById(convId)
            val now = System.currentTimeMillis()
            val conv = existing?.copy(
                peerPhone = cleanPhone,
                lastMessageText = text.take(120),
                lastMessageSenderId = currentUserId,
                lastMessageTimeMs = now,
                lastTransport = TransportChannel.SMS.name
            ) ?: ConversationEntity(
                id = convId,
                title = cleanPhone,
                peerUid = "phone_$digitsKey",
                peerPhone = cleanPhone,
                groupChat = false,
                memberUidsCsv = "$currentUserId,phone_$digitsKey",
                lastMessageText = text.take(120),
                lastMessageSenderId = currentUserId,
                lastMessageTimeMs = now,
                lastTransport = TransportChannel.SMS.name
            )
            dao.upsertConversation(conv)
            dao.upsertMessage(
                MessageEntity(
                    id = messageId,
                    conversationId = convId,
                    senderId = currentUserId,
                    senderName = _state.value.displayName,
                    recipientId = "phone_$digitsKey",
                    body = text,
                    messageType = "TEXT",
                    transport = TransportChannel.SMS.name,
                    deliveryStatus = "PENDING",
                    createdAtMs = now,
                    updatedAtMs = now,
                    syncedToCloud = false
                )
            )
            val res = simSmsManager.sendDirectSms(
                messageId = messageId,
                phoneNumber = cleanPhone,
                body = text,
                encryptForMeshLink = _state.value.encryptSmsFallback,
                encryption = encryption,
                peerPublicKey = conv.peerPublicKey
            )
            if (res.isSuccess) {
                showToast("Sending via SIM SMS… awaiting carrier confirmation.")
            } else {
                dao.updateDeliveryStatus(messageId, "FAILED", TransportChannel.SMS.name, synced = false)
                showToast(res.exceptionOrNull()?.message ?: "SIM SMS failed.")
            }
            if (onConversationReady != null) {
                viewModelScope.launch(Dispatchers.Main) { onConversationReady(convId) }
            }
        }
    }

    fun refreshSimState() { simSmsManager.refreshSimState() }
    fun selectSimSubscription(subId: Int) { simSmsManager.selectSim(subId) }

    fun sendViaSimSms(conversation: ConversationEntity, body: String) {
        if (simSmsManager.hasSendPermission.value && conversation.peerPhone.isNotBlank() && body.isNotBlank()) {
            sendDirectSmsToNumber(conversation.peerPhone, body)
            return
        }
        val ok = SmsFallbackHelper.openSmsComposer(
            context = appContext,
            phoneNumber = conversation.peerPhone,
            messageBody = body,
            encryptForMeshLink = _state.value.encryptSmsFallback,
            encryption = encryption,
            peerPublicKey = conversation.peerPublicKey
        )
        if (!ok) showToast("No SMS app available on this device.")
    }

    fun editMessage(conversationId: String, messageId: String, newBody: String) {
        val trimmed = newBody.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.editMessageBody(messageId, trimmed)
            if (_state.value.isOnline && !conversationId.startsWith("local_")) {
                remoteRepo.editMessage(conversationId, messageId, trimmed)
            }
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.softDeleteMessage(messageId)
            if (_state.value.isOnline && !conversationId.startsWith("local_")) {
                remoteRepo.deleteMessage(conversationId, messageId)
            }
        }
    }

    fun reactToMessage(conversationId: String, messageId: String, emoji: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val msg = dao.getMessageById(messageId) ?: return@launch
            val current = msg.reactionSummary.split(",").filter { it.isNotBlank() }.toMutableList()
            val updated = if (current.contains(emoji)) current.filter { it != emoji } else current + emoji
            val summary = updated.joinToString(",")
            dao.updateReaction(messageId, summary)
            if (_state.value.isOnline && !conversationId.startsWith("local_")) {
                remoteRepo.reactToMessage(conversationId, messageId, summary)
            }
        }
    }

    fun setTyping(conversationId: String, typing: Boolean) {
        if (!_state.value.isOnline || conversationId.startsWith("local_")) return
        viewModelScope.launch(Dispatchers.IO) {
            remoteRepo.setTypingStatus(conversationId, typing)
        }
    }

    fun forwardMessage(targetConversationId: String, original: MessageEntity) {
        sendMessage(
            conversationId = targetConversationId,
            body = original.body,
            messageType = original.messageType,
            forwarded = true,
            attachmentUri = original.attachmentUri,
            attachmentName = original.attachmentName,
            attachmentSize = original.attachmentSize,
            durationSec = original.durationSec
        )
        showToast("Message forwarded.")
    }

    // --- Conversations, Contacts & Groups ---

    fun openOrCreateDirectChat(contact: ContactEntity, onReady: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val convId = if (contact.uid.startsWith("phone_") || contact.source == "NEARBY") {
                "local_${contact.uid.replace(":", "")}"
            } else {
                buildDirectConversationId(currentUserId, contact.uid)
            }
            val existing = dao.getConversationById(convId)
            if (existing == null) {
                val conv = ConversationEntity(
                    id = convId,
                    title = contact.displayName,
                    peerUid = contact.uid,
                    peerPhone = contact.phoneNumber,
                    peerPublicKey = contact.publicKey,
                    groupChat = false,
                    memberUidsCsv = "$currentUserId,${contact.uid}",
                    lastTransport = if (convId.startsWith("local_")) TransportChannel.QUEUED.name else TransportChannel.CLOUD.name
                )
                dao.upsertConversation(conv)
                if (_state.value.isOnline && !convId.startsWith("local_")) {
                    remoteRepo.createOrGetConversation(convId, contact.displayName, false, listOf(currentUserId, contact.uid))
                }
            }
            viewModelScope.launch(Dispatchers.Main) { onReady(convId) }
        }
    }

    fun openOrCreatePeerChat(address: String, name: String, onReady: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = address.replace(":", "").lowercase()
            val convId = "local_peer_$clean"
            val existing = dao.getConversationById(convId)
            if (existing == null) {
                dao.upsertConversation(
                    ConversationEntity(
                        id = convId,
                        title = name.ifBlank { "Nearby Device" },
                        peerUid = "peer_$clean",
                        peerDeviceAddress = address,
                        groupChat = false,
                        memberUidsCsv = "$currentUserId,peer_$clean",
                        lastTransport = TransportChannel.BLUETOOTH.name
                    )
                )
            }
            viewModelScope.launch(Dispatchers.Main) { onReady(convId) }
        }
    }

    fun createGroupChat(title: String, selectedMembers: List<ContactEntity>, onReady: (String) -> Unit) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val convId = "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val memberUids = (selectedMembers.map { it.uid } + currentUserId).distinct().take(20)
            dao.upsertConversation(
                ConversationEntity(
                    id = convId,
                    title = cleanTitle,
                    groupChat = true,
                    memberUidsCsv = memberUids.joinToString(","),
                    lastMessageText = "Group created",
                    lastTransport = if (_state.value.isOnline) TransportChannel.CLOUD.name else TransportChannel.QUEUED.name
                )
            )
            if (_state.value.isOnline) {
                remoteRepo.createOrGetConversation(convId, cleanTitle, true, memberUids)
            }
            viewModelScope.launch(Dispatchers.Main) { onReady(convId) }
        }
    }

    fun addManualContact(name: String, phone: String, about: String = "") {
        val cleanName = name.trim()
        val cleanPhone = phone.filter { it.isDigit() || it == '+' }
        if (cleanName.isBlank()) return
        val uid = "phone_${cleanPhone.filter { it.isDigit() }.ifBlank { UUID.randomUUID().toString().take(8) }}"
        viewModelScope.launch(Dispatchers.IO) {
            dao.upsertContact(
                ContactEntity(
                    uid = uid,
                    displayName = cleanName,
                    phoneNumber = cleanPhone,
                    about = about.ifBlank { "Manual contact • Supports offline SMS fallback" },
                    source = "MANUAL"
                )
            )
            showToast("Contact saved.")
        }
    }

    fun importDeviceContacts() {
        viewModelScope.launch(Dispatchers.IO) {
            val found = DeviceContactsReader.readPhoneContacts(appContext)
            if (found.isNotEmpty()) {
                dao.upsertContacts(found)
                showToast("Imported ${found.size} device contact(s).")
            } else {
                showToast("No phone contacts found.")
            }
        }
    }

    fun blockUser(uid: String, displayName: String, reason: String = "Blocked by user") {
        viewModelScope.launch(Dispatchers.IO) {
            dao.setContactBlocked(uid, true)
            if (_state.value.isOnline && !uid.startsWith("phone_") && !uid.startsWith("peer_")) {
                remoteRepo.blockUser(uid, displayName, reason)
            }
            showToast("$displayName blocked.")
        }
    }

    fun unblockUser(uid: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.setContactBlocked(uid, false)
            if (_state.value.isOnline && !uid.startsWith("phone_") && !uid.startsWith("peer_")) {
                remoteRepo.unblockUser(uid)
            }
            showToast("Contact unblocked.")
        }
    }

    fun reportUser(uid: String, reason: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val id = "rep_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            if (_state.value.isOnline && !uid.startsWith("phone_") && !uid.startsWith("peer_")) {
                remoteRepo.submitReport(id, uid, reason)
                showToast("Report submitted.")
            } else {
                showToast("Go online to submit abuse reports to the server.")
            }
        }
    }

    // --- Status Updates ---

    fun postStatus(text: String, bgColorHex: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val id = "st_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            dao.upsertStatus(
                StatusEntity(
                    id = id,
                    userId = currentUserId,
                    authorName = _state.value.displayName,
                    textContent = clean,
                    bgColorHex = bgColorHex
                )
            )
            if (_state.value.isOnline) {
                val viewers = (_state.value.contacts.filter { it.source == "CLOUD" }.map { it.uid } + currentUserId).distinct().take(50)
                remoteRepo.postStatus(id, _state.value.displayName, viewers, clean, bgColorHex)
            }
            showToast("Status published.")
        }
    }

    fun markStatusViewed(id: String) {
        viewModelScope.launch(Dispatchers.IO) { dao.markStatusViewed(id) }
    }

    // --- Honest Calling Signaling ---

    fun initiateCall(peerUid: String, peerName: String, callType: String) {
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        if (!_state.value.isOnline || peerUid.startsWith("phone_") || peerUid.startsWith("peer_")) {
            viewModelScope.launch(Dispatchers.IO) {
                dao.upsertCallLog(
                    CallLogEntity(
                        id = callId,
                        peerUid = peerUid,
                        peerName = peerName,
                        callType = callType,
                        direction = "OUTGOING",
                        callState = "NO_NETWORK"
                    )
                )
            }
            _state.update {
                it.copy(
                    activeCall = ActiveCallSession(
                        callId = callId,
                        peerUid = peerUid,
                        peerName = peerName,
                        callType = callType,
                        incoming = false,
                        callState = "NO_NETWORK",
                        statusNote = "No Internet channel available — cannot place online call."
                    )
                )
            }
            return
        }

        _state.update {
            it.copy(
                activeCall = ActiveCallSession(
                    callId = callId,
                    peerUid = peerUid,
                    peerName = peerName,
                    callType = callType,
                    incoming = false,
                    callState = "RINGING",
                    statusNote = "Ringing via signaling channel… waiting for answer"
                )
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            dao.upsertCallLog(
                CallLogEntity(
                    id = callId,
                    peerUid = peerUid,
                    peerName = peerName,
                    callType = callType,
                    direction = "OUTGOING",
                    callState = "RINGING"
                )
            )
            val res = remoteRepo.startCallSignal(callId, peerUid, _state.value.displayName, callType)
            if (res.isFailure) {
                _state.update {
                    it.copy(
                        activeCall = it.activeCall?.copy(
                            callState = "NO_NETWORK",
                            statusNote = "Failed to reach signaling server."
                        )
                    )
                }
            }
        }
    }

    fun answerIncomingCall() {
        val signal = _state.value.incomingCallSignal ?: return
        _state.update {
            it.copy(
                incomingCallSignal = null,
                activeCall = ActiveCallSession(
                    callId = signal.id,
                    peerUid = signal.callerId,
                    peerName = signal.callerName,
                    callType = signal.callType,
                    incoming = true,
                    callState = "ACCEPTED",
                    statusNote = "Call accepted • Audio/video signaling active"
                )
            )
        }
        startCallTimer()
        viewModelScope.launch(Dispatchers.IO) {
            remoteRepo.updateCallSignal(signal.id, "ACCEPTED", 0)
            dao.upsertCallLog(
                CallLogEntity(
                    id = signal.id,
                    peerUid = signal.callerId,
                    peerName = signal.callerName,
                    callType = signal.callType,
                    direction = "INCOMING",
                    callState = "ACCEPTED"
                )
            )
        }
    }

    fun declineIncomingCall() {
        val signal = _state.value.incomingCallSignal ?: return
        _state.update { it.copy(incomingCallSignal = null) }
        viewModelScope.launch(Dispatchers.IO) {
            remoteRepo.updateCallSignal(signal.id, "DECLINED", 0)
            dao.upsertCallLog(
                CallLogEntity(
                    id = signal.id,
                    peerUid = signal.callerId,
                    peerName = signal.callerName,
                    callType = signal.callType,
                    direction = "MISSED",
                    callState = "DECLINED"
                )
            )
        }
    }

    fun hangUpCall() {
        val session = _state.value.activeCall ?: return
        endLocalCallState("ENDED")
        if (session.callState != "NO_NETWORK" && _state.value.isOnline) {
            viewModelScope.launch(Dispatchers.IO) {
                remoteRepo.updateCallSignal(session.callId, "ENDED", session.durationSec)
                dao.upsertCallLog(
                    CallLogEntity(
                        id = session.callId,
                        peerUid = session.peerUid,
                        peerName = session.peerName,
                        callType = session.callType,
                        direction = if (session.incoming) "INCOMING" else "OUTGOING",
                        callState = "ENDED",
                        durationSec = session.durationSec
                    )
                )
            }
        }
    }

    fun toggleCallMute() { _state.update { it.copy(activeCall = it.activeCall?.copy(muted = !(it.activeCall.muted))) } }
    fun toggleCallSpeaker() { _state.update { it.copy(activeCall = it.activeCall?.copy(speakerOn = !(it.activeCall.speakerOn))) } }
    fun toggleCallCamera() { _state.update { it.copy(activeCall = it.activeCall?.copy(cameraEnabled = !(it.activeCall.cameraEnabled))) } }

    private fun startCallTimer() {
        activeCallTimerJob?.cancel()
        activeCallTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                _state.update { s ->
                    s.copy(activeCall = s.activeCall?.copy(durationSec = s.activeCall.durationSec + 1))
                }
            }
        }
    }

    private fun endLocalCallState(reason: String) {
        activeCallTimerJob?.cancel()
        _state.update { it.copy(activeCall = null) }
        if (reason != "ENDED") showToast("Call $reason.")
    }

    // --- Offline Queue & Sync ---

    fun retryOfflineQueue() {
        viewModelScope.launch(Dispatchers.IO) {
            val delivered = transportManager.retryQueuedMessages()
            if (_state.value.isOnline) syncUnsyncedToCloud()
            showToast(if (delivered > 0) "Delivered $delivered queued message(s)." else "No nearby peer ACK received yet.")
        }
    }

    private suspend fun syncUnsyncedToCloud() {
        val unsynced = dao.getUnsyncedCloudMessages()
        for (msg in unsynced) {
            if (msg.conversationId.startsWith("local_")) continue
            val conv = dao.getConversationById(msg.conversationId) ?: continue
            val members = conv.memberUidsCsv.split(",").filter { it.isNotBlank() }.ifEmpty { listOf(currentUserId) }
            remoteRepo.createOrGetConversation(conv.id, conv.title, conv.groupChat, members)
            val res = remoteRepo.sendMessage(
                conversationId = conv.id,
                messageId = msg.id,
                memberUids = members,
                body = msg.body,
                encryptedPayload = msg.encryptedPayload,
                messageType = msg.messageType,
                transport = if (msg.transport == "QUEUED") "CLOUD" else msg.transport,
                replyToId = msg.replyToId,
                replyToPreview = msg.replyToPreview,
                forwarded = msg.forwarded,
                attachmentName = msg.attachmentName,
                attachmentSize = msg.attachmentSize,
                durationSec = msg.durationSec
            )
            if (res.isSuccess) {
                dao.updateDeliveryStatus(msg.id, "SENT", TransportChannel.CLOUD.name, synced = true)
            }
        }
    }

    // --- Preferences & Profile ---

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    fun setRelayConsent(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setRelayConsent(enabled)
            syncProfileToCloud()
        }
    }
    fun setShowLastSeen(enabled: Boolean) { viewModelScope.launch { prefs.setShowLastSeen(enabled); syncProfileToCloud() } }
    fun setReadReceipts(enabled: Boolean) { viewModelScope.launch { prefs.setReadReceipts(enabled); syncProfileToCloud() } }
    fun setDiscoverable(enabled: Boolean) { viewModelScope.launch { prefs.setDiscoverable(enabled); syncProfileToCloud() } }
    fun setEncryptSmsFallback(enabled: Boolean) { viewModelScope.launch { prefs.setEncryptSmsFallback(enabled) } }

    fun saveProfile(displayName: String, phone: String, handle: String, about: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val safeName = displayName.trim().ifBlank { _state.value.displayName }
            prefs.setPhoneNumber(phone)
            prefs.setLocalHandle(handle)
            prefs.setProfileAbout(about)
            _state.update { it.copy(displayName = safeName, phoneNumber = phone.trim(), handle = handle.trim(), about = about.trim()) }
            syncProfileToCloud()
            showToast("Profile updated.")
        }
    }

    private suspend fun syncProfileToCloud() {
        val phone = prefs.phoneNumber.first()
        val handle = prefs.localHandle.first()
        val about = prefs.profileAbout.first()
        val relay = prefs.relayConsent.first()
        val lastSeen = prefs.showLastSeen.first()
        val receipts = prefs.readReceipts.first()
        val disc = prefs.discoverable.first()
        remoteRepo.upsertUserProfiles(
            displayName = _state.value.displayName,
            email = _state.value.email,
            phoneNumber = phone,
            about = about,
            handle = handle,
            publicKey = encryption.getPublicKeyBase64(),
            safetyNumber = encryption.getSafetyNumber(),
            relayConsent = relay,
            showLastSeen = lastSeen,
            readReceiptsEnabled = receipts,
            discoverable = disc
        )
    }

    fun showToast(message: String) {
        _state.update { it.copy(feedbackMessage = message) }
    }

    fun clearFeedback() {
        _state.update { it.copy(feedbackMessage = null) }
    }

    suspend fun prepareSignOut() {
        runCatching { remoteRepo.updatePresence(false) }
        transportManager.stopDiscovery()
    }

    override fun onCleared() {
        super.onCleared()
        activeCallTimerJob?.cancel()
        activeMessageSyncJob?.cancel()
        transportManager.release()
        simSmsManager.release()
        voiceManager.release()
    }

    companion object {
        private const val TAG = "MessengerVM"
    }
}
