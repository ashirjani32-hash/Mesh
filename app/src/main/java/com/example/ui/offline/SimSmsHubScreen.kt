package com.example.ui.offline

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.formatShortTime
import com.example.ui.theme.MeshAmber
import com.example.ui.theme.OnlineGreen
import com.example.viewmodel.MessengerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimSmsHubScreen(
    uiState: MessengerUiState,
    onRefreshSim: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onSendDirectSms: (phone: String, body: String) -> Unit,
    onOpenNativeSmsFallback: (phone: String, body: String) -> Unit,
    onSetEncryptSms: (Boolean) -> Unit,
    onRetryQueue: () -> Unit,
    onOpenNearbyOptional: () -> Unit
) {
    var phoneInput by remember { mutableStateOf("") }
    var messageInput by remember { mutableStateOf("") }
    var showAdvancedNearby by remember { mutableStateOf(false) }

    val smsPermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshSim()
    }

    val smsPermissions = remember {
        arrayOf(
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_PHONE_STATE
        )
    }

    val quickContacts = remember(uiState.contacts) {
        uiState.contacts.filter { it.phoneNumber.isNotBlank() && !it.blocked }.take(6)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SIM SMS (Offline)", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    OutlinedButton(
                        onClick = onRefreshSim,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh")
                    }
                }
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
            // SIM Hardware Status Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.SimCard,
                                contentDescription = "SIM card status",
                                tint = if (uiState.hasSendSmsPermission) OnlineGreen else MeshAmber,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(uiState.simCarrierLabel, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Long-distance offline SMS • Works at any distance with cellular signal",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!uiState.hasSendSmsPermission || !uiState.hasReceiveSmsPermission) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MeshAmber.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        "Enable direct SIM SMS",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        "Allow SMS permissions so MeshLink can send & receive offline messages directly over your SIM card without Bluetooth.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        onClick = { smsPermissionsLauncher.launch(smsPermissions) },
                                        modifier = Modifier.fillMaxWidth().testTag("grant_sms_permission_button")
                                    ) {
                                        Text("Allow SIM SMS Send & Receive")
                                    }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = OnlineGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Direct SIM SMS Send & Receive active",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OnlineGreen
                                )
                            }
                        }

                        if (uiState.simCards.size > 1) {
                            Text("Choose SIM slot:", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                uiState.simCards.forEach { sim ->
                                    FilterChip(
                                        selected = uiState.selectedSimSubscriptionId == sim.subscriptionId,
                                        onClick = { onSelectSim(sim.subscriptionId) },
                                        label = { Text("SIM ${sim.slotIndex + 1}: ${sim.carrierName}") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Direct SIM SMS Composer
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Sms, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Send Long-Distance SIM SMS", style = MaterialTheme.typography.titleMedium)
                        }

                        if (quickContacts.isNotEmpty()) {
                            Text("Quick pick contact:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                quickContacts.take(3).forEach { contact ->
                                    FilterChip(
                                        selected = phoneInput == contact.phoneNumber,
                                        onClick = { phoneInput = contact.phoneNumber },
                                        label = { Text(contact.displayName.take(12)) }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            label = { Text("Recipient mobile number") },
                            placeholder = { Text("+91 98765 43210") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("sim_sms_phone_input")
                        )
                        OutlinedTextField(
                            value = messageInput,
                            onValueChange = { messageInput = it },
                            label = { Text("SMS message") },
                            placeholder = { Text("Type message to deliver via SIM network…") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("sim_sms_body_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Text("Encrypt for MeshLink (ML1)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Switch(checked = uiState.encryptSmsFallback, onCheckedChange = onSetEncryptSms)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    if (uiState.hasSendSmsPermission) {
                                        if (phoneInput.filter { it.isDigit() }.length >= 6 && messageInput.isNotBlank()) {
                                            onSendDirectSms(phoneInput, messageInput)
                                            messageInput = ""
                                        } else {
                                            onSendDirectSms(phoneInput, messageInput)
                                        }
                                    } else {
                                        smsPermissionsLauncher.launch(smsPermissions)
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("send_sim_sms_button")
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send via SIM")
                            }
                            OutlinedButton(
                                onClick = { onOpenNativeSmsFallback(phoneInput, messageInput) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Messages App")
                            }
                        }
                    }
                }
            }

            // Honest carrier plan notice
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MeshAmber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "No Internet & no Bluetooth required — SMS travels through cellular towers to any distance. Standard SIM carrier SMS charges/pack apply. Status ticks update only from real carrier Sent/Delivered confirmations.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Pending queue if any
            if (uiState.queuedMessages.isNotEmpty()) {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Pending queue (${uiState.queuedMessages.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = onRetryQueue) { Text("Retry") }
                    }
                }
                items(uiState.queuedMessages.take(5), key = { it.id }) { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MeshAmber.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(msg.body, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                            Text("${msg.deliveryStatus} • ${formatShortTime(msg.createdAtMs)}", style = MaterialTheme.typography.labelSmall, color = MeshAmber)
                        }
                    }
                }
            }

            // Optional Collapsed Nearby Bluetooth/Wi-Fi Direct Drawer (never forced)
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvancedNearby = !showAdvancedNearby }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Optional: Short-range Bluetooth / Wi-Fi Direct",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                if (showAdvancedNearby) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null
                            )
                        }
                        AnimatedVisibility(visible = showAdvancedNearby) {
                            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Only useful when both phones are physically close (~10–100m) with zero SIM signal. For far-away phones, always use SIM SMS above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = onOpenNearbyOptional, modifier = Modifier.fillMaxWidth()) {
                                    Text("Open Nearby Mesh Diagnostics")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
