package com.example.ui.offline

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.transport.TransportChannel
import com.example.ui.components.formatShortTime
import com.example.ui.theme.MeshAmber
import com.example.ui.theme.OnlineGreen
import com.example.viewmodel.MessengerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMeshScreen(
    uiState: MessengerUiState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectWifiDirect: (String) -> Unit,
    onOpenPeerChat: (address: String, name: String) -> Unit,
    onRetryQueue: () -> Unit,
    onSetRelayConsent: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grantedMap ->
        if (grantedMap.values.any { it }) {
            onStartScan()
        }
    }

    val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.NEARBY_WIFI_DEVICES
        )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("nearby_mesh_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to SIM SMS")
                        }
                    }
                },
                title = { Text("Nearby Mesh (Optional)", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Radar & Controls
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_offline_radar_1797963565695),
                            contentDescription = "Nearby Bluetooth and Wi-Fi Direct mesh radar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(140.dp)
                                .clip(RoundedCornerShape(70.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (uiState.bluetoothScanning || uiState.wifiDirectDiscovering)
                                "Scanning nearby phones…"
                            else "Direct Offline Communication Engine",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Connect directly over Bluetooth RFCOMM or Wi-Fi Direct TCP with zero internet, mobile data, or SMS balance.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { permissionsLauncher.launch(requiredPermissions) },
                                modifier = Modifier.weight(1f).testTag("start_mesh_scan_button")
                            ) {
                                Text("Scan Nearby")
                            }
                            OutlinedButton(
                                onClick = onStopScan,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            // Hardware status chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusTile(
                        icon = Icons.Outlined.Bluetooth,
                        title = "Bluetooth",
                        value = when {
                            !uiState.bluetoothAvailable -> "Unavailable"
                            !uiState.bluetoothEnabled -> "Turned off"
                            uiState.bluetoothListening -> "Listening"
                            else -> "Ready"
                        },
                        active = uiState.bluetoothEnabled,
                        modifier = Modifier.weight(1f)
                    )
                    StatusTile(
                        icon = Icons.Outlined.Wifi,
                        title = "Wi-Fi Direct",
                        value = when {
                            !uiState.wifiDirectAvailable -> "Unavailable"
                            !uiState.wifiDirectHost.isNullOrBlank() -> "Linked"
                            uiState.wifiDirectDiscovering -> "Scanning"
                            else -> "Ready"
                        },
                        active = !uiState.wifiDirectHost.isNullOrBlank() || uiState.wifiDirectDiscovering,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Honest SIM vs Mesh vs Internet Range Explainer (answers the user's Hinglish question!)
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("How far can offline messages reach?", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            text = "• Bluetooth & Wi-Fi Direct (0–100m): Completely free, no SIM balance or internet needed.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "• Relay Mesh (multi-hop): Passes encrypted packets between consenting MeshLink phones nearby until delivered.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.Sms, contentDescription = null, tint = MeshAmber, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "SIM Network (Any Distance Offline): No Android app can send free long-distance data over SIM towers without mobile data or an SMS plan. Use 'Send via SIM SMS' inside any chat to send via your carrier SMS pack.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Store-and-Forward Relay consent toggle
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Hub, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Store-and-forward relay", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Carry encrypted packets for nearby MeshLink users (you can never read their plaintext). Pending: ${uiState.relayPackets.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.relayConsent,
                            onCheckedChange = onSetRelayConsent,
                            modifier = Modifier.testTag("relay_consent_switch")
                        )
                    }
                }
            }

            // Discovered Nearby Peers
            item {
                Text(
                    text = "Discovered nearby devices (${uiState.discoveredPeers.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (uiState.discoveredPeers.isEmpty()) {
                item {
                    Text(
                        text = "No nearby devices found yet. Enable Bluetooth & Wi-Fi on both Android phones and tap Scan Nearby.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.discoveredPeers, key = { "${it.channel.name}_${it.address}" }) { peer ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (peer.channel == TransportChannel.WIFI_DIRECT && !peer.bonded) {
                                    onConnectWifiDirect(peer.address)
                                }
                                onOpenPeerChat(peer.address, peer.name)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (peer.channel == TransportChannel.BLUETOOTH) Icons.Outlined.Bluetooth else Icons.Outlined.Wifi,
                                contentDescription = peer.channel.label,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${peer.channel.label} • ${peer.address}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (peer.bonded) "Paired" else "Connect",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Pending Outgoing Queue
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pending offline queue (${uiState.queuedMessages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onRetryQueue) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
            }
            if (uiState.queuedMessages.isEmpty()) {
                item {
                    Text(
                        text = "Queue is clear — no unconfirmed messages waiting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uiState.queuedMessages, key = { it.id }) { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MeshAmber.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(msg.body, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Queued • ${formatShortTime(msg.createdAtMs)} • Awaiting real ACK",
                                style = MaterialTheme.typography.labelSmall,
                                color = MeshAmber
                            )
                        }
                    }
                }
            }

            // Real Diagnostic Log
            if (uiState.transportLogs.isNotEmpty()) {
                item {
                    Text("Radio diagnostic log", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                }
                items(uiState.transportLogs.take(10)) { log ->
                    Text(
                        text = "[${formatShortTime(log.timestampMs)}] ${log.channel.label}: ${log.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (log.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StatusTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = title, tint = if (active) OnlineGreen else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
