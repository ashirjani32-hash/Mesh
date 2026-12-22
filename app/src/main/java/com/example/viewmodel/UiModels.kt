package com.example.viewmodel

import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.RelayPacketEntity
import com.example.data.local.StatusEntity
import com.example.data.remote.CallSignalDoc
import com.example.transport.DiscoveredPeer
import com.example.transport.TransportLogEntry
import com.example.ui.theme.ThemeMode

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class ActiveCallSession(
    val callId: String,
    val peerUid: String,
    val peerName: String,
    val callType: String, // AUDIO, VIDEO
    val incoming: Boolean,
    val callState: String, // CONNECTING, RINGING, ACCEPTED, NO_NETWORK, ENDED, DECLINED
    val durationSec: Int = 0,
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    val cameraEnabled: Boolean = true,
    val statusNote: String = ""
)

data class MessengerUiState(
    val currentUserId: String = "",
    val displayName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val handle: String = "",
    val about: String = "Available on MeshLink",
    val safetyNumber: String = "",
    val publicKey: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val relayConsent: Boolean = false,
    val showLastSeen: Boolean = true,
    val readReceipts: Boolean = true,
    val discoverable: Boolean = true,
    val encryptSmsFallback: Boolean = false,
    val isOnline: Boolean = false,
    val simCarrierLabel: String = "Checking SIM…",
    val hasSendSmsPermission: Boolean = false,
    val hasReceiveSmsPermission: Boolean = false,
    val simCards: List<com.example.transport.SimCardInfo> = emptyList(),
    val selectedSimSubscriptionId: Int = -1,
    val bluetoothAvailable: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val bluetoothScanning: Boolean = false,
    val bluetoothListening: Boolean = false,
    val wifiDirectAvailable: Boolean = false,
    val wifiDirectDiscovering: Boolean = false,
    val wifiDirectHost: String? = null,
    val conversations: List<ConversationEntity> = emptyList(),
    val contacts: List<ContactEntity> = emptyList(),
    val blockedContacts: List<ContactEntity> = emptyList(),
    val callLogs: List<CallLogEntity> = emptyList(),
    val statuses: List<StatusEntity> = emptyList(),
    val queuedMessages: List<MessageEntity> = emptyList(),
    val relayPackets: List<RelayPacketEntity> = emptyList(),
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val transportLogs: List<TransportLogEntry> = emptyList(),
    val activeCall: ActiveCallSession? = null,
    val incomingCallSignal: CallSignalDoc? = null,
    val feedbackMessage: String? = null
)

fun buildDirectConversationId(uidA: String, uidB: String): String {
    val pair = listOf(uidA.filter { it.isLetterOrDigit() || it == '_' || it == '-' }, uidB.filter { it.isLetterOrDigit() || it == '_' || it == '-' }).sorted()
    return "dm_${pair[0].take(32)}_${pair[1].take(32)}"
}
