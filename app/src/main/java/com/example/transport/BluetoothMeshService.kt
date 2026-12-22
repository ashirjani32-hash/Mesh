package com.example.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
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
import java.util.UUID

/**
 * Real Android Bluetooth Classic RFCOMM peer-to-peer messaging engine.
 * Works completely without internet, mobile data, or SMS balance.
 */
class BluetoothMeshService(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPacketReceived: suspend (MeshPacket, String) -> Unit,
    private val onLog: (TransportChannel, String, Boolean) -> Unit
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _isAvailable = MutableStateFlow(adapter != null)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _isEnabled = MutableStateFlow(adapter?.isEnabled == true)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private var serverSocket: BluetoothServerSocket? = null
    private var serverJob: Job? = null
    private var receiverRegistered = false

    private val discoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    if (!hasConnectPermission()) return
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let { dev ->
                        val address = dev.address ?: return
                        val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Bluetooth Device" }
                        val bonded = runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                        addOrUpdatePeer(
                            DiscoveredPeer(
                                address = address,
                                name = name,
                                channel = TransportChannel.BLUETOOTH,
                                bonded = bonded
                            )
                        )
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                    onLog(TransportChannel.BLUETOOTH, "Discovery finished (${_peers.value.size} device(s) listed).", false)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    _isEnabled.value = state == BluetoothAdapter.STATE_ON
                }
            }
        }
    }

    fun hasRequiredPermissions(): Boolean = hasConnectPermission() && hasScanPermission()

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun refreshState() {
        _isAvailable.value = adapter != null
        _isEnabled.value = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        if (hasConnectPermission()) {
            loadBondedDevices()
        }
    }

    @SuppressLint("MissingPermission")
    fun loadBondedDevices() {
        val btAdapter = adapter ?: return
        if (!hasConnectPermission() || !runCatching { btAdapter.isEnabled }.getOrDefault(false)) return
        val bonded = runCatching { btAdapter.bondedDevices }.getOrNull().orEmpty()
        bonded.forEach { dev ->
            addOrUpdatePeer(
                DiscoveredPeer(
                    address = dev.address,
                    name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Paired Device" },
                    channel = TransportChannel.BLUETOOTH,
                    bonded = true
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val btAdapter = adapter ?: run {
            onLog(TransportChannel.BLUETOOTH, "Bluetooth hardware unavailable on this device.", true)
            return false
        }
        if (!hasRequiredPermissions()) {
            onLog(TransportChannel.BLUETOOTH, "Grant Bluetooth Scan & Connect permissions to discover nearby phones.", true)
            return false
        }
        if (!runCatching { btAdapter.isEnabled }.getOrDefault(false)) {
            onLog(TransportChannel.BLUETOOTH, "Turn on Bluetooth to discover nearby phones.", true)
            return false
        }
        registerReceiverIfNeeded()
        loadBondedDevices()
        if (btAdapter.isDiscovering) {
            btAdapter.cancelDiscovery()
        }
        val started = runCatching { btAdapter.startDiscovery() }.getOrDefault(false)
        _isScanning.value = started
        onLog(
            TransportChannel.BLUETOOTH,
            if (started) "Scanning for nearby Bluetooth devices…" else "Unable to start Bluetooth discovery.",
            !started
        )
        return started
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        if (hasScanPermission()) {
            runCatching { adapter?.cancelDiscovery() }
        }
        _isScanning.value = false
    }

    @SuppressLint("MissingPermission")
    fun startServer() {
        val btAdapter = adapter ?: return
        if (!hasConnectPermission() || !runCatching { btAdapter.isEnabled }.getOrDefault(false)) return
        if (serverJob?.isActive == true) return
        registerReceiverIfNeeded()
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val socket = btAdapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                serverSocket = socket
                _isListening.value = true
                onLog(TransportChannel.BLUETOOTH, "RFCOMM listener active for incoming offline messages.", false)
                while (isActive) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleIncomingSocket(client) }
                }
            } catch (e: Exception) {
                onLog(TransportChannel.BLUETOOTH, "Listener stopped: ${e.message ?: "unavailable"}", true)
            } finally {
                _isListening.value = false
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }
    }

    fun stopServer() {
        runCatching { serverSocket?.close() }
        serverJob?.cancel()
        serverJob = null
        _isListening.value = false
    }

    @SuppressLint("MissingPermission")
    suspend fun sendPacket(deviceAddress: String, packet: MeshPacket): Result<Boolean> = withContext(Dispatchers.IO) {
        val btAdapter = adapter ?: return@withContext Result.failure(IllegalStateException("Bluetooth unavailable"))
        if (!hasConnectPermission()) return@withContext Result.failure(SecurityException("Bluetooth Connect permission required"))
        if (!runCatching { btAdapter.isEnabled }.getOrDefault(false)) {
            return@withContext Result.failure(IllegalStateException("Bluetooth is turned off"))
        }

        var socket: BluetoothSocket? = null
        try {
            if (hasScanPermission()) {
                runCatching { btAdapter.cancelDiscovery() }
            }
            val device = btAdapter.getRemoteDevice(deviceAddress)
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
            socket.connect()
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            writer.write(packet.toJsonLine())
            writer.newLine()
            writer.flush()

            // Wait for genuine ACK packet from peer before claiming delivery
            val ackLine = runCatching { reader.readLine() }.getOrNull()
            val ackPacket = ackLine?.let { MeshPacket.fromJsonLine(it) }
            val confirmed = ackPacket?.type == "ACK" && ackPacket.packetId == packet.packetId
            if (confirmed) {
                onLog(TransportChannel.BLUETOOTH, "Delivered & ACK verified by ${deviceAddress}.", false)
            } else {
                onLog(TransportChannel.BLUETOOTH, "Packet sent to socket, awaiting peer ACK confirmation.", false)
            }
            Result.success(confirmed)
        } catch (e: Exception) {
            onLog(TransportChannel.BLUETOOTH, "Send failed to $deviceAddress: ${e.message ?: "unreachable"}", true)
            Result.failure(e)
        } finally {
            runCatching { socket?.close() }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleIncomingSocket(socket: BluetoothSocket) {
        try {
            val remoteAddress = socket.remoteDevice?.address ?: "unknown"
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            val line = reader.readLine() ?: return
            val packet = MeshPacket.fromJsonLine(line) ?: return
            onPacketReceived(packet, remoteAddress)
            // Send real ACK only after local handler completes storage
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
            onLog(TransportChannel.BLUETOOTH, "Received encrypted ${packet.type} from $remoteAddress.", false)
        } catch (e: Exception) {
            onLog(TransportChannel.BLUETOOTH, "Incoming socket error: ${e.message ?: "closed"}", true)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun addOrUpdatePeer(peer: DiscoveredPeer) {
        val current = _peers.value.toMutableList()
        val idx = current.indexOfFirst { it.address == peer.address }
        if (idx >= 0) current[idx] = peer else current.add(peer)
        _peers.value = current
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, discoveryReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    fun release() {
        stopDiscovery()
        stopServer()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(discoveryReceiver) }
            receiverRegistered = false
        }
    }

    companion object {
        private const val SERVICE_NAME = "MeshLinkOfflineRFCOMM"
        val SERVICE_UUID: UUID = UUID.fromString("8f9b4c12-6a1e-4b33-9b8d-41e77d0e9901")
    }
}
