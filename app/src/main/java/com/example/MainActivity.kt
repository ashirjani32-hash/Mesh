package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOut
import com.example.data.local.MessageEntity
import com.example.data.remote.FirestoreChatRepository
import com.example.transport.SmsFallbackHelper
import com.example.ui.auth.AuthScreen
import com.example.ui.calls.ActiveCallScreen
import com.example.ui.calls.CallsScreen
import com.example.ui.calls.IncomingCallBanner
import com.example.ui.chat.ConversationScreen
import com.example.ui.chats.ChatsListScreen
import com.example.ui.contacts.ContactsScreen
import com.example.ui.offline.OfflineMeshScreen
import com.example.ui.offline.SimSmsHubScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.MeshLinkTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.updates.StatusScreen
import com.example.viewmodel.MessengerViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.collectLatest

enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CHATS("Chats", Icons.AutoMirrored.Filled.Chat, Icons.AutoMirrored.Outlined.Chat),
    UPDATES("Updates", Icons.Filled.RadioButtonChecked, Icons.Outlined.RadioButtonChecked),
    SMS("SIM SMS", Icons.Filled.Sms, Icons.Outlined.Sms),
    CALLS("Calls", Icons.Filled.Call, Icons.Outlined.Call),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MeshLinkRoot()
        }
    }
}

@Composable
private fun MeshLinkRoot() {
    val app = LocalContext.current.applicationContext as MeshLinkApp
    val themeMode by app.preferences.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    MeshLinkTheme(themeMode = themeMode) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        } else {
            val uid = user.uid
            key(uid) {
                AuthenticatedMessengerShell(
                    currentUserId = uid,
                    displayName = user.displayName ?: "MeshLink User",
                    email = user.email ?: ""
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedMessengerShell(
    currentUserId: String,
    displayName: String,
    email: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MessengerViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as MeshLinkApp
                val dbId = app.getString(R.string.firestore_database_id)
                val firestore = FirebaseFirestore.getInstance(dbId)
                MessengerViewModel(
                    appContext = app,
                    currentUserId = currentUserId,
                    initialDisplayName = displayName,
                    initialEmail = email,
                    dao = app.database.meshLinkDao(),
                    prefs = app.preferences,
                    encryption = app.encryption,
                    remoteRepo = FirestoreChatRepository(firestore)
                )
            }
        }
    )

    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    var currentTab by remember { mutableStateOf(MainTab.CHATS) }
    var showNearbyDiagnostics by remember { mutableStateOf(false) }
    var activeConversationId by remember { mutableStateOf<String?>(null) }
    var showContactsScreen by remember { mutableStateOf(false) }
    var openGroupOnContacts by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MessageEntity>>(emptyList()) }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            searchResults = emptyList()
        } else {
            viewModel.searchMessages(searchQuery).collectLatest { searchResults = it }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val openConv = uiState.conversations.firstOrNull { it.id == activeConversationId }

        if (uiState.activeCall != null) {
            ActiveCallScreen(
                session = uiState.activeCall!!,
                onHangUp = { viewModel.hangUpCall() },
                onToggleMute = { viewModel.toggleCallMute() },
                onToggleSpeaker = { viewModel.toggleCallSpeaker() },
                onToggleCamera = { viewModel.toggleCallCamera() }
            )
        } else if (openConv != null) {
            val messages by viewModel.observeMessagesForChat(openConv.id)
                .collectAsStateWithLifecycle(initialValue = emptyList())
            LaunchedEffect(openConv.id) {
                viewModel.markConversationRead(openConv.id)
            }
            ConversationScreen(
                conversation = openConv,
                allConversations = uiState.conversations,
                messages = messages,
                currentUserId = currentUserId,
                safetyNumber = viewModel.encryption.getSafetyNumber(openConv.peerPublicKey.ifBlank { null }),
                isOnline = uiState.isOnline,
                hasSendSmsPermission = uiState.hasSendSmsPermission,
                onRefreshSim = { viewModel.refreshSimState() },
                themeMode = uiState.themeMode,
                voiceManager = viewModel.voiceManager,
                onBack = { activeConversationId = null },
                onSendMessage = { body, type, replyId, replyPreview, uri, name, size, duration, forceOffline ->
                    viewModel.sendMessage(
                        conversationId = openConv.id,
                        body = body,
                        messageType = type,
                        replyToId = replyId,
                        replyToPreview = replyPreview,
                        attachmentUri = uri,
                        attachmentName = name,
                        attachmentSize = size,
                        durationSec = duration,
                        forceOfflineMesh = forceOffline
                    )
                },
                onSendViaSms = { body -> viewModel.sendViaSimSms(openConv, body) },
                onEditMessage = { msgId, newBody -> viewModel.editMessage(openConv.id, msgId, newBody) },
                onDeleteMessage = { msgId -> viewModel.deleteMessage(openConv.id, msgId) },
                onReactMessage = { msgId, emoji -> viewModel.reactToMessage(openConv.id, msgId, emoji) },
                onForwardMessage = { targetId, msg -> viewModel.forwardMessage(targetId, msg) },
                onTypingChanged = { typing -> viewModel.setTyping(openConv.id, typing) },
                onStartCall = { type ->
                    viewModel.initiateCall(openConv.peerUid, openConv.title, type)
                },
                onBlockUser = {
                    viewModel.blockUser(openConv.peerUid, openConv.title)
                    activeConversationId = null
                },
                onReportUser = {
                    viewModel.reportUser(openConv.peerUid, "Reported from conversation")
                }
            )
        } else if (showContactsScreen) {
            ContactsScreen(
                uiState = uiState,
                openGroupDialogImmediately = openGroupOnContacts,
                onBack = {
                    showContactsScreen = false
                    openGroupOnContacts = false
                },
                onSelectContact = { contact ->
                    viewModel.openOrCreateDirectChat(contact) { convId ->
                        showContactsScreen = false
                        openGroupOnContacts = false
                        activeConversationId = convId
                    }
                },
                onAddManualContact = { name, phone, about -> viewModel.addManualContact(name, phone, about) },
                onImportDeviceContacts = { viewModel.importDeviceContacts() },
                onCreateGroup = { title, members ->
                    viewModel.createGroupChat(title, members) { convId ->
                        showContactsScreen = false
                        openGroupOnContacts = false
                        activeConversationId = convId
                    }
                }
            )
        } else {
            val totalUnread = uiState.conversations.sumOf { it.unreadCount }
            val queuedCount = uiState.queuedMessages.size

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar {
                                MainTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            currentTab = tab
                                            if (tab != MainTab.SMS) showNearbyDiagnostics = false
                                        },
                                        icon = {
                                            TabIconWithBadge(
                                                tab = tab,
                                                selected = selected,
                                                unreadCount = if (tab == MainTab.CHATS) totalUnread else 0,
                                                queuedCount = if (tab == MainTab.SMS) queuedCount else 0
                                            )
                                        },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                        if (useRail) {
                            NavigationRail {
                                MainTab.entries.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = {
                                            currentTab = tab
                                            if (tab != MainTab.SMS) showNearbyDiagnostics = false
                                        },
                                        icon = {
                                            TabIconWithBadge(
                                                tab = tab,
                                                selected = selected,
                                                unreadCount = if (tab == MainTab.CHATS) totalUnread else 0,
                                                queuedCount = if (tab == MainTab.SMS) queuedCount else 0
                                            )
                                        },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            when (currentTab) {
                                MainTab.CHATS -> ChatsListScreen(
                                    uiState = uiState,
                                    onOpenConversation = { activeConversationId = it },
                                    onOpenContacts = {
                                        openGroupOnContacts = false
                                        showContactsScreen = true
                                    },
                                    onOpenMeshHub = {
                                        showNearbyDiagnostics = false
                                        currentTab = MainTab.SMS
                                    },
                                    onOpenSettings = { currentTab = MainTab.SETTINGS },
                                    onOpenNewGroup = {
                                        openGroupOnContacts = true
                                        showContactsScreen = true
                                    },
                                    searchResults = searchResults,
                                    onSearchQueryChanged = { searchQuery = it }
                                )

                                MainTab.UPDATES -> StatusScreen(
                                    uiState = uiState,
                                    onPostStatus = { text, hex -> viewModel.postStatus(text, hex) },
                                    onMarkViewed = { viewModel.markStatusViewed(it) }
                                )

                                MainTab.SMS -> {
                                    if (showNearbyDiagnostics) {
                                        OfflineMeshScreen(
                                            uiState = uiState,
                                            onStartScan = { viewModel.transportManager.startDiscoveryAndListeners() },
                                            onStopScan = { viewModel.transportManager.stopDiscovery() },
                                            onConnectWifiDirect = { addr -> viewModel.transportManager.wifiDirectService.connectToPeer(addr) },
                                            onOpenPeerChat = { addr, name ->
                                                viewModel.openOrCreatePeerChat(addr, name) { convId ->
                                                    showNearbyDiagnostics = false
                                                    activeConversationId = convId
                                                }
                                            },
                                            onRetryQueue = { viewModel.retryOfflineQueue() },
                                            onSetRelayConsent = { viewModel.setRelayConsent(it) },
                                            onBack = { showNearbyDiagnostics = false }
                                        )
                                    } else {
                                        SimSmsHubScreen(
                                            uiState = uiState,
                                            onRefreshSim = { viewModel.refreshSimState() },
                                            onSelectSim = { subId -> viewModel.selectSimSubscription(subId) },
                                            onSendDirectSms = { phone, body ->
                                                viewModel.sendDirectSmsToNumber(phone, body) { convId ->
                                                    activeConversationId = convId
                                                }
                                            },
                                            onOpenNativeSmsFallback = { phone, body ->
                                                SmsFallbackHelper.openSmsComposer(
                                                    context = context,
                                                    phoneNumber = phone,
                                                    messageBody = body,
                                                    encryptForMeshLink = uiState.encryptSmsFallback,
                                                    encryption = viewModel.encryption,
                                                    peerPublicKey = null
                                                )
                                            },
                                            onSetEncryptSms = { viewModel.setEncryptSmsFallback(it) },
                                            onRetryQueue = { viewModel.retryOfflineQueue() },
                                            onOpenNearbyOptional = { showNearbyDiagnostics = true }
                                        )
                                    }
                                }

                                MainTab.CALLS -> CallsScreen(
                                    uiState = uiState,
                                    onStartCall = { uid, name, type ->
                                        viewModel.initiateCall(uid, name, type)
                                    }
                                )

                                MainTab.SETTINGS -> SettingsScreen(
                                    uiState = uiState,
                                    onSaveProfile = { name, phone, handle, about ->
                                        viewModel.saveProfile(name, phone, handle, about)
                                    },
                                    onSetThemeMode = { viewModel.setThemeMode(it) },
                                    onSetShowLastSeen = { viewModel.setShowLastSeen(it) },
                                    onSetReadReceipts = { viewModel.setReadReceipts(it) },
                                    onSetDiscoverable = { viewModel.setDiscoverable(it) },
                                    onSetRelayConsent = { viewModel.setRelayConsent(it) },
                                    onSetEncryptSmsFallback = { viewModel.setEncryptSmsFallback(it) },
                                    onUnblockUser = { viewModel.unblockUser(it) },
                                    onSignOut = {
                                        signOut(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            beforeSignOut = { viewModel.prepareSignOut() }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Incoming real-time call banner overlay
        AnimatedVisibility(visible = uiState.incomingCallSignal != null && uiState.activeCall == null) {
            uiState.incomingCallSignal?.let { signal ->
                IncomingCallBanner(
                    signal = signal,
                    onAccept = { viewModel.answerIncomingCall() },
                    onDecline = { viewModel.declineIncomingCall() }
                )
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: MainTab,
    selected: Boolean,
    unreadCount: Int,
    queuedCount: Int
) {
    val count = if (unreadCount > 0) unreadCount else queuedCount
    if (count > 0) {
        BadgedBox(badge = { Badge { Text(count.coerceAtMost(99).toString()) } }) {
            Icon(
                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                contentDescription = tab.label
            )
        }
    } else {
        Icon(
            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
            contentDescription = tab.label
        )
    }
}
