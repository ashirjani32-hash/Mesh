package com.example.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.crypto.E2EEncryptionManager
import com.example.data.local.ConversationEntity
import com.example.data.local.MeshLinkDao
import com.example.data.local.MessageEntity
import com.example.data.local.RelayPacketEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Coordinates real internet connectivity monitoring, Bluetooth Classic RFCOMM,
 * Wi-Fi Direct P2P sockets, queued retry, and user-consented store-and-forward relaying.
 *
 * Honesty invariant: Never reports an offline message as DELIVERED unless a genuine
 * ACK packet is returned by the target peer or the cloud backend confirms the write.
 */
class OfflineTransportManager(
    context: Context,
    private val dao: MeshLinkDao,
    private val encryption: E2EEncryptionManager,
    private val scope: CoroutineScope,
    private val getCurrentUid: () -> String,
    private val getCurrentDisplayName: () -> String,
    private val getRelayConsent: () -> Boolean,
    private val onOnlineRestored: suspend () -> Unit
) {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _logs = MutableStateFlow<List<TransportLogEntry>>(emptyList())
    val logs: StateFlow<List<TransportLogEntry>> = _logs.asStateFlow()

    val bluetoothService = BluetoothMeshService(
        context = context,
        scope = scope,
        onPacketReceived = { packet, address -> handleIncomingPacket(packet, address, TransportChannel.BLUETOOTH) },
        onLog = ::appendLog
    )

    val wifiDirectService = WifiDirectMeshService(
        context = context,
        scope = scope,
        onPacketReceived = { packet, address -> handleIncomingPacket(packet, address, TransportChannel.WIFI_DIRECT) },
        onLog = ::appendLog
    )

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = _discoveredPeers.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOffline = !_isOnline.value
            _isOnline.value = checkCurrentlyOnline()
            if (wasOffline && _isOnline.value) {
                appendLog(TransportChannel.CLOUD, "Internet restored — syncing queued messages.", false)
                scope.launch(Dispatchers.IO) { onOnlineRestored() }
            }
        }

        override fun onLost(network: Network) {
            _isOnline.value = checkCurrentlyOnline()
            if (!_isOnline.value) {
                appendLog(TransportChannel.QUEUED, "Internet lost — switching to local offline queue & mesh.", false)
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            _isOnline.value = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    init {
        registerConnectivityCallback()
        scope.launch {
            combine(bluetoothService.peers, wifiDirectService.peers) { bt, wifi ->
                (bt + wifi).distinctBy { "${it.channel.name}:${it.address}" }
            }.collect { _discoveredPeers.value = it }
        }
    }

    fun startDiscoveryAndListeners() {
        bluetoothService.refreshState()
        bluetoothService.startServer()
        bluetoothService.startDiscovery()
        wifiDirectService.initialize()
        wifiDirectService.startDiscovery()
        wifiDirectService.startTcpServer()
    }

    fun stopDiscovery() {
        bluetoothService.stopDiscovery()
        wifiDirectService.stopDiscovery()
    }

    /**
     * Attempts genuine direct delivery of an outgoing message via Wi-Fi Direct or Bluetooth.
     * Never claims delivery without an actual peer ACK confirmation.
     */
    suspend fun attemptOfflineSend(
        message: MessageEntity,
        peerDeviceAddress: String = "",
        peerPublicKey: String = ""
    ): Pair<Boolean, TransportChannel> {
        val ciphertext = encryption.encryptForPeer(
            plaintext = message.body,
            peerPublicKeyBase64 = peerPublicKey.ifBlank { null }
        ).ifBlank {
            encryption.encryptWithChannelKey(message.body, message.conversationId)
        }

        val packet = MeshPacket(
            packetId = message.id,
            type = "MSG",
            conversationId = message.conversationId,
            senderUid = getCurrentUid(),
            senderName = getCurrentDisplayName(),
            recipientUid = message.recipientId,
            encryptedPayload = ciphertext,
            senderPublicKey = encryption.getPublicKeyBase64(),
            messageType = message.messageType,
            hopCount = message.hopCount
        )

        // 1. Try Wi-Fi Direct if a group owner host is connected
        val host = wifiDirectService.groupOwnerHost.value
        if (!host.isNullOrBlank()) {
            val result = wifiDirectService.sendPacketToHost(host, packet)
            if (result.getOrDefault(false)) {
                dao.updateDeliveryStatus(message.id, "DELIVERED", TransportChannel.WIFI_DIRECT.name, synced = false)
                return true to TransportChannel.WIFI_DIRECT
            }
        }

        // 2. Try Bluetooth RFCOMM to target address or first discovered/bonded device
        val btAddress = peerDeviceAddress.ifBlank {
            bluetoothService.peers.value.firstOrNull { it.bonded }?.address
                ?: bluetoothService.peers.value.firstOrNull()?.address
                ?: ""
        }
        if (btAddress.isNotBlank()) {
            val result = bluetoothService.sendPacket(btAddress, packet)
            if (result.getOrDefault(false)) {
                dao.updateDeliveryStatus(message.id, "DELIVERED", TransportChannel.BLUETOOTH.name, synced = false)
                return true to TransportChannel.BLUETOOTH
            }
        }

        // 3. No confirmed peer ACK — keep honestly in QUEUED state
        dao.updateDeliveryStatus(message.id, "QUEUED", TransportChannel.QUEUED.name, synced = false)
        return false to TransportChannel.QUEUED
    }

    suspend fun retryQueuedMessages(): Int {
        val queued = dao.getQueuedMessagesOnce()
        var confirmedCount = 0
        for (msg in queued) {
            val (confirmed, _) = attemptOfflineSend(msg)
            if (confirmed) confirmedCount++
        }
        if (getRelayConsent()) {
            forwardPendingRelayPackets()
        }
        return confirmedCount
    }

    private suspend fun forwardPendingRelayPackets() {
        val relays = dao.getRelayPacketsToForward()
        val host = wifiDirectService.groupOwnerHost.value
        val btPeer = bluetoothService.peers.value.firstOrNull()?.address
        for (relay in relays) {
            val base = MeshPacket.fromJsonLine(relay.encryptedEnvelopeJson) ?: continue
            val next = base.copy(hopCount = relay.hopCount + 1)
            val sent = if (!host.isNullOrBlank()) {
                wifiDirectService.sendPacketToHost(host, next).getOrDefault(false)
            } else if (!btPeer.isNullOrBlank()) {
                bluetoothService.sendPacket(btPeer, next).getOrDefault(false)
            } else {
                false
            }
            if (sent) {
                dao.markRelayDelivered(relay.packetId)
                appendLog(TransportChannel.RELAY, "Relayed encrypted packet ${relay.packetId.take(8)} (hop ${next.hopCount}).", false)
            }
        }
    }

    private suspend fun handleIncomingPacket(
        packet: MeshPacket,
        remoteAddress: String,
        channel: TransportChannel
    ) {
        val myUid = getCurrentUid()
        if (packet.type == "ACK") {
            dao.updateDeliveryStatus(packet.packetId, "DELIVERED", channel.name, synced = false)
            return
        }

        if (packet.type == "MSG") {
            val isForMe = packet.recipientUid.isBlank() || packet.recipientUid == myUid || packet.conversationId.startsWith("local_")
            if (!isForMe) {
                // Store-and-forward relay only when user explicitly consented
                if (getRelayConsent() && packet.hopCount < packet.maxHops) {
                    dao.insertRelayPacket(
                        RelayPacketEntity(
                            packetId = packet.packetId,
                            targetUid = packet.recipientUid,
                            originUid = packet.senderUid,
                            encryptedEnvelopeJson = packet.toJsonLine(),
                            hopCount = packet.hopCount,
                            maxHops = packet.maxHops
                        )
                    )
                    appendLog(TransportChannel.RELAY, "Stored encrypted relay packet ${packet.packetId.take(8)} for later forward.", false)
                }
                return
            }

            val decrypted = encryption.decryptEnvelope(packet.encryptedPayload, packet.senderPublicKey.ifBlank { null })
                ?: encryption.decryptWithChannelKey(packet.encryptedPayload, packet.conversationId)
                ?: "[Encrypted message — verify safety number]"

            val convId = packet.conversationId.ifBlank { "local_${packet.senderUid.ifBlank { remoteAddress.replace(":", "") }}" }
            val existingConv = dao.getConversationById(convId)
            if (existingConv == null) {
                dao.upsertConversation(
                    ConversationEntity(
                        id = convId,
                        title = packet.senderName.ifBlank { "Nearby Peer" },
                        peerUid = packet.senderUid,
                        peerDeviceAddress = remoteAddress,
                        peerPublicKey = packet.senderPublicKey,
                        groupChat = false,
                        memberUidsCsv = "$myUid,${packet.senderUid}",
                        lastMessageText = decrypted,
                        lastMessageSenderId = packet.senderUid,
                        lastMessageTimeMs = packet.timestampMs,
                        unreadCount = 1,
                        onlineStatus = true,
                        lastSeenMs = packet.timestampMs,
                        lastTransport = channel.name
                    )
                )
            } else {
                dao.upsertConversation(
                    existingConv.copy(
                        peerDeviceAddress = remoteAddress,
                        peerPublicKey = packet.senderPublicKey.ifBlank { existingConv.peerPublicKey },
                        lastMessageText = decrypted,
                        lastMessageSenderId = packet.senderUid,
                        lastMessageTimeMs = packet.timestampMs,
                        unreadCount = existingConv.unreadCount + 1,
                        lastTransport = channel.name
                    )
                )
            }

            dao.upsertMessage(
                MessageEntity(
                    id = packet.packetId,
                    conversationId = convId,
                    senderId = packet.senderUid.ifBlank { remoteAddress },
                    senderName = packet.senderName,
                    recipientId = myUid,
                    body = decrypted,
                    encryptedPayload = packet.encryptedPayload,
                    messageType = packet.messageType,
                    transport = channel.name,
                    deliveryStatus = "DELIVERED",
                    hopCount = packet.hopCount,
                    createdAtMs = packet.timestampMs,
                    updatedAtMs = System.currentTimeMillis(),
                    syncedToCloud = false
                )
            )
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        val network = connectivityManager?.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun registerConnectivityCallback() {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { connectivityManager?.registerNetworkCallback(request, networkCallback) }
    }

    private fun appendLog(channel: TransportChannel, message: String, error: Boolean) {
        val entry = TransportLogEntry(channel = channel, message = message, error = error)
        _logs.value = (listOf(entry) + _logs.value).take(40)
    }

    fun release() {
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        bluetoothService.release()
        wifiDirectService.release()
    }
}
