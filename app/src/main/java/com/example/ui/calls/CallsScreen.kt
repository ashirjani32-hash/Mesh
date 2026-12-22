package com.example.ui.calls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.components.AvatarBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatShortTime
import com.example.ui.theme.MeshAmber
import com.example.viewmodel.MessengerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    uiState: MessengerUiState,
    onStartCall: (peerUid: String, peerName: String, callType: String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calls", style = MaterialTheme.typography.titleLarge) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!uiState.isOnline) {
                item {
                    Surface(
                        color = MeshAmber.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Offline right now — internet audio & video calls require an active network connection. Offline calls will never show as connected.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (uiState.callLogs.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Outlined.Call,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No call history yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Start an audio or video call from any online conversation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(uiState.callLogs, key = { it.id }) { log ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarBadge(name = log.peerName, size = 46.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.peerName,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (log.direction == "MISSED" || log.callState == "NO_NETWORK") {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (log.direction) {
                                        "INCOMING" -> Icons.AutoMirrored.Outlined.CallReceived
                                        "MISSED" -> Icons.AutoMirrored.Outlined.CallMissed
                                        else -> Icons.AutoMirrored.Outlined.CallMade
                                    },
                                    contentDescription = log.direction,
                                    tint = if (log.direction == "MISSED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                Text(
                                    text = buildString {
                                        append(formatShortTime(log.timestampMs))
                                        if (log.durationSec > 0) append(" • ${formatDuration(log.durationSec)}")
                                        else if (log.callState == "NO_NETWORK") append(" • No Internet")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = { onStartCall(log.peerUid, log.peerName, "AUDIO") }) {
                            Icon(Icons.Outlined.Call, contentDescription = "Audio call")
                        }
                        IconButton(onClick = { onStartCall(log.peerUid, log.peerName, "VIDEO") }) {
                            Icon(Icons.Outlined.Videocam, contentDescription = "Video call")
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 74.dp))
                }
            }
        }
    }
}
