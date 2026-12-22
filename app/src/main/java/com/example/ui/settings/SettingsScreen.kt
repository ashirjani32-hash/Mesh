package com.example.ui.settings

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.components.AvatarBadge
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.ThemeMode
import com.example.viewmodel.MessengerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: MessengerUiState,
    onSaveProfile: (displayName: String, phone: String, handle: String, about: String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetShowLastSeen: (Boolean) -> Unit,
    onSetReadReceipts: (Boolean) -> Unit,
    onSetDiscoverable: (Boolean) -> Unit,
    onSetRelayConsent: (Boolean) -> Unit,
    onSetEncryptSmsFallback: (Boolean) -> Unit,
    onUnblockUser: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var showEditProfile by remember { mutableStateOf(false) }
    var showTwoPhoneGuide by remember { mutableStateOf(false) }
    var nameBuf by remember(uiState.displayName) { mutableStateOf(uiState.displayName) }
    var phoneBuf by remember(uiState.phoneNumber) { mutableStateOf(uiState.phoneNumber) }
    var handleBuf by remember(uiState.handle) { mutableStateOf(uiState.handle) }
    var aboutBuf by remember(uiState.about) { mutableStateOf(uiState.about) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }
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
            // Profile Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AvatarBadge(name = uiState.displayName, size = 56.dp, online = uiState.isOnline)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(uiState.displayName, style = MaterialTheme.typography.titleLarge)
                                Text(uiState.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = uiState.phoneNumber.ifBlank { "No phone number added" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { showEditProfile = true },
                            modifier = Modifier.fillMaxWidth().testTag("edit_profile_button")
                        ) {
                            Text("Edit Profile & Mobile Number")
                        }
                    }
                }
            }

            // Theme Mode
            item {
                SectionCard(icon = Icons.Outlined.Palette, title = "Appearance") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }

            // E2E Security & Safety Number
            item {
                SectionCard(icon = Icons.Outlined.Lock, title = "Encryption & Safety Number") {
                    Text(
                        "Device ECDH P-256 identity key wrapped by hardware-backed Android Keystore AES-256-GCM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = uiState.safetyNumber,
                            fontFamily = JetBrainsMono,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Privacy & Offline toggles
            item {
                SectionCard(icon = Icons.Outlined.PhoneAndroid, title = "Privacy & SIM SMS") {
                    ToggleRow("Show last seen", "Share your real online presence", uiState.showLastSeen, onSetShowLastSeen)
                    HorizontalDivider()
                    ToggleRow("Read receipts", "Send blue ticks when you read messages", uiState.readReceipts, onSetReadReceipts)
                    HorizontalDivider()
                    ToggleRow("Discoverable in directory", "Let signed-in contacts find your public key", uiState.discoverable, onSetDiscoverable)
                    HorizontalDivider()
                    ToggleRow("Encrypt SIM SMS (ML1)", "Wrap outgoing MeshLink SMS text with ciphertext", uiState.encryptSmsFallback, onSetEncryptSmsFallback)
                    HorizontalDivider()
                    ToggleRow("Nearby relay (optional)", "Only for short-range Bluetooth/Wi-Fi Direct packets", uiState.relayConsent, onSetRelayConsent)
                }
            }

            // Blocked Contacts
            if (uiState.blockedContacts.isNotEmpty()) {
                item {
                    SectionCard(icon = Icons.Outlined.Block, title = "Blocked contacts") {
                        uiState.blockedContacts.forEach { contact ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(contact.displayName, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onUnblockUser(contact.uid) }) {
                                    Text("Unblock")
                                }
                            }
                        }
                    }
                }
            }

            // Two-Phone Testing Guide
            item {
                OutlinedButton(
                    onClick = { showTwoPhoneGuide = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.HelpOutline, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Two-Phone Offline Testing Guide")
                }
            }

            // Sign Out
            item {
                Button(
                    onClick = onSignOut,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showEditProfile) {
        AlertDialog(
            onDismissRequest = { showEditProfile = false },
            title = { Text("Edit Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = nameBuf, onValueChange = { nameBuf = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = phoneBuf, onValueChange = { phoneBuf = it }, label = { Text("Mobile Number") }, singleLine = true)
                    OutlinedTextField(value = handleBuf, onValueChange = { handleBuf = it }, label = { Text("Public Handle") }, singleLine = true)
                    OutlinedTextField(value = aboutBuf, onValueChange = { aboutBuf = it }, label = { Text("About") }, maxLines = 2)
                    Text(
                        "Note: Adding a phone number sets your identity and SMS fallback target. Carrier SMS still uses your SIM plan; it does not unlock free tower messaging.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveProfile(nameBuf, phoneBuf, handleBuf, aboutBuf)
                    showEditProfile = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfile = false }) { Text("Cancel") }
            }
        )
    }

    if (showTwoPhoneGuide) {
        AlertDialog(
            onDismissRequest = { showTwoPhoneGuide = false },
            title = { Text("Test on Two Android Phones") },
            text = {
                Text(
                    text = "1. Install the same MeshLink APK on Phone A and Phone B.\n" +
                        "2. Sign in once on each phone while online to sync Google identity & public keys.\n" +
                        "3. Long-distance offline (no Internet, no Bluetooth needed):\n" +
                        "   • Open the SIM SMS tab on both phones and grant SMS permissions.\n" +
                        "   • Pick your SIM slot (dual-SIM supported), enter Phone B's mobile number, and tap Send via SIM.\n" +
                        "   • Uses your active SIM SMS plan/balance. Status ticks update only from real carrier Sent/Delivered confirmations.\n" +
                        "   • Incoming SMS messages appear directly inside MeshLink.\n" +
                        "4. Optional short-range mode (only if phones are 10–100m apart with zero SIM signal):\n" +
                        "   • Inside SIM SMS tab, expand 'Optional: Short-range Bluetooth / Wi-Fi Direct' to open Nearby Diagnostics.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showTwoPhoneGuide = false }) { Text("Got it") }
            }
        )
    }
}

@Composable
private fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
