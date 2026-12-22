package com.example.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Real Android Wi-Fi Direct (WifiP2pManager) peer-to-peer offline messaging engine.
 * Establishes direct local Wi-Fi socket links without any router or internet connection.
 */
class WifiDirectMeshService(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPacketReceived: suspend (MeshPacket, String) -> Unit,
    private val onLog: (TransportChannel, String, Boolean) -> Unit
) {
    private val manager: WifiP2pManager? = context.getSystemService(WifiP2pManager::class.java)
    private var channel: WifiP2pManager.Channel? = null

    private val _isAvailable = MutableStateFlow(manager != null)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _groupOwnerHost = MutableStateFlow<String?>(null)
    val groupOwnerHost: StateFlow<String?> = _groupOwnerHost.asStateFlow()

    private val _isGroupOwner = MutableStateFlow(false)
    val isGroupOwner: StateFlow<Boolean> = _isGroupOwner.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val mgr = manager ?: return
            val ch = channel ?: return
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    _isEnabled.value = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    if (!hasRequiredPermissions()) return
                    mgr.requestPeers(ch) { peerList ->
                        _peers.value = peerList.deviceList.map { device: WifiP2pDevice ->
                            DiscoveredPeer(
                                address = device.deviceAddress,
                                name = device.deviceName.ifBlank { "Wi-Fi Direct Device" },
                                channel = TransportChannel.WIFI_DIRECT,
                                bonded = device.status == WifiP2pDevice.CONNECTED
                            )
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    mgr.requestConnectionInfo(ch) { info ->
                        if (info.groupFormed) {
                            _groupOwnerHost.value = info.groupOwnerAddress?.hostAddress
                            _isGroupOwner.value = info.isGroupOwner
                            onLog(
                                TransportChannel.WIFI_DIRECT,
                                if (info.isGroupOwner) "Wi-Fi Direct group formed (Host ready on port $TCP_PORT)."
                                else "Connected to Wi-Fi Direct group owner ${info.groupOwnerAddress?.hostAddress}.",
                                false
                            )
                            startTcpServer()
                        } else {
                            _groupOwnerHost.value = null
                            _isGroupOwner.value = false
                        }
                    }
                }
            }
        }
    }

    fun hasRequiredPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun initialize() {
        val mgr = manager ?: return
        if (channel == null) {
            channel = mgr.initialize(context, Looper.getMainLooper(), null)
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val mgr = manager ?: run {
            onLog(TransportChannel.WIFI_DIRECT, "Wi-Fi Direct hardware unavailable on this device.", true)
            return false
        }
        if (!hasRequiredPermissions()) {
            onLog(TransportChannel.WIFI_DIRECT, "Grant Nearby Wi-Fi Devices permission to discover peers.", true)
            return false
        }
        initialize()
        val ch = channel ?: return false
        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _isDiscovering.value = true
                onLog(TransportChannel.WIFI_DIRECT, "Wi-Fi Direct discovery active…", false)
            }

            override fun onFailure(reason: Int) {
                _isDiscovering.value = false
                onLog(TransportChannel.WIFI_DIRECT, "Wi-Fi Direct discovery failed (code $reason). Ensure Wi-Fi is enabled.", true)
            }
        })
        return true
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching { mgr.stopPeerDiscovery(ch, null) }
        _isDiscovering.value = false
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String) {
        val mgr = manager ?: return
        val ch = channel ?: return
        if (!hasRequiredPermissions()) {
            onLog(TransportChannel.WIFI_DIRECT, "Nearby Wi-Fi permission required to connect.", true)
            return
        }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onLog(TransportChannel.WIFI_DIRECT, "Connection request sent to $deviceAddress.", false)
            }

            override fun onFailure(reason: Int) {
                onLog(TransportChannel.WIFI_DIRECT, "Wi-Fi Direct connect failed (code $reason).", true)
            }
        })
    }

    fun startTcpServer() {
        if (serverJob?.isActive == true) return
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val server = ServerSocket(TCP_PORT)
                serverSocket = server
                while (isActive) {
                    val client = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleIncomingSocket(client) }
                }
            } catch (e: Exception) {
                onLog(TransportChannel.WIFI_DIRECT, "TCP server error: ${e.message ?: "port unavailable"}", true)
            } finally {
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }
    }

    suspend fun sendPacketToHost(host: String, packet: MeshPacket): Result<Boolean> = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, TCP_PORT), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            writer.write(packet.toJsonLine())
            writer.newLine()
            writer.flush()

            val ackLine = runCatching { reader.readLine() }.getOrNull()
            val ack = ackLine?.let { MeshPacket.fromJsonLine(it) }
            val confirmed = ack?.type == "ACK" && ack.packetId == packet.packetId
            if (confirmed) {
                onLog(TransportChannel.WIFI_DIRECT, "Delivered & ACK verified by $host.", false)
            }
            Result.success(confirmed)
        } catch (e: Exception) {
            onLog(TransportChannel.WIFI_DIRECT, "Wi-Fi Direct send failed: ${e.message ?: "unreachable"}", true)
            Result.failure(e)
        } finally {
            runCatching { socket?.close() }
        }
    }

    private suspend fun handleIncomingSocket(socket: Socket) {
        try {
            val remote = socket.inetAddress?.hostAddress ?: "wifi-peer"
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
            val line = reader.readLine() ?: return
            val packet = MeshPacket.fromJsonLine(line) ?: return
            onPacketReceived(packet, remote)
            val ack = MeshPacket(
                packetId = packet.packetId,
                type = "ACK",
                conversationId = packet.conversationId,
                senderUid = packet.recipientUid,
                senderName = "ACK",
                recipientUid = packet.senderUid,
                encryptedPayload = ""
            )
            writer.write(ack.toJsonLine())
            writer.newLine()
            writer.flush()
            onLog(TransportChannel.WIFI_DIRECT, "Received encrypted ${packet.type} from $remote.", false)
        } catch (e: Exception) {
            onLog(TransportChannel.WIFI_DIRECT, "Incoming TCP error: ${e.message ?: "closed"}", true)
        } finally {
            runCatching { socket.close() }
        }
    }

    fun release() {
        stopDiscovery()
        runCatching { serverSocket?.close() }
        serverJob?.cancel()
        serverJob = null
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
    }

    companion object {
        const val TCP_PORT = 8988
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val READ_TIMEOUT_MS = 5000
    }
}
