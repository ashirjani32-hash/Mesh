package com.example.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.media.VoiceRecorderManager
import com.example.ui.components.AvatarBadge
import com.example.ui.components.DeliveryStatusIcon
import com.example.ui.components.TransportChip
import com.example.ui.components.formatDuration
import com.example.ui.components.formatLastSeen
import com.example.ui.components.formatShortTime
import com.example.ui.theme.IncomingBubbleDark
import com.example.ui.theme.IncomingBubbleLight
import com.example.ui.theme.IncomingBubbleTextDark
import com.example.ui.theme.IncomingBubbleTextLight
import com.example.ui.theme.MeshAmber
import com.example.ui.theme.OutgoingBubbleDark
import com.example.ui.theme.OutgoingBubbleLight
import com.example.ui.theme.OutgoingBubbleTextDark
import com.example.ui.theme.OutgoingBubbleTextLight
import com.example.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    conversation: ConversationEntity,
    allConversations: List<ConversationEntity>,
    messages: List<MessageEntity>,
    currentUserId: String,
    safetyNumber: String,
    isOnline: Boolean,
    hasSendSmsPermission: Boolean = false,
    onRefreshSim: () -> Unit = {},
    themeMode: ThemeMode,
    voiceManager: VoiceRecorderManager,
    onBack: () -> Unit,
    onSendMessage: (
        body: String,
        messageType: String,
        replyToId: String,
        replyToPreview: String,
        attachmentUri: String,
        attachmentName: String,
        attachmentSize: Long,
        durationSec: Int,
        forceOfflineMesh: Boolean
    ) -> Unit,
    onSendViaSms: (String) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onReactMessage: (String, String) -> Unit,
    onForwardMessage: (String, MessageEntity) -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onStartCall: (String) -> Unit,
    onBlockUser: () -> Unit,
    onReportUser: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    var inputText by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var editBuffer by remember { mutableStateOf("") }
    var forwardTargetMsg by remember { mutableStateOf<MessageEntity?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var playingMsgId by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isRecordingVoice = voiceManager.startRecording() != null
        }
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshSim()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = queryDisplayNameAndSize(context, uri)
            onSendMessage(
                inputText.ifBlank { "Shared media: $name" },
                "IMAGE",
                replyTarget?.id.orEmpty(),
                replyTarget?.body.orEmpty(),
                uri.toString(),
                name,
                size,
                0,
                !isOnline
            )
            inputText = ""
            replyTarget = null
        }
    }

    val docPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = queryDisplayNameAndSize(context, uri)
            onSendMessage(
                "Document: $name",
                "DOCUMENT",
                replyTarget?.id.orEmpty(),
                replyTarget?.body.orEmpty(),
                uri.toString(),
                name,
                size,
                0,
                !isOnline
            )
            replyTarget = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarBadge(
                            name = conversation.title,
                            size = 38.dp,
                            online = conversation.onlineStatus,
                            isGroup = conversation.groupChat
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = conversation.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    conversation.typingIndicator -> "typing…"
                                    conversation.peerDeviceAddress.isNotBlank() -> "Nearby P2P • ${conversation.peerDeviceAddress}"
                                    else -> formatLastSeen(conversation.lastSeenMs, conversation.onlineStatus)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (conversation.typingIndicator) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { onStartCall("VIDEO") }, modifier = Modifier.testTag("video_call_button")) {
                        Icon(Icons.Outlined.Videocam, contentDescription = "Start video call")
                    }
                    IconButton(onClick = { onStartCall("AUDIO") }, modifier = Modifier.testTag("audio_call_button")) {
                        Icon(Icons.Outlined.Call, contentDescription = "Start audio call")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Conversation options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Verify safety number") },
                                leadingIcon = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                onClick = { showMenu = false; showSafetyDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Send via SIM SMS (any distance)") },
                                leadingIcon = { Icon(Icons.Outlined.Sms, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onSendViaSms(inputText.ifBlank { messages.lastOrNull()?.body.orEmpty() })
                                }
                            )
                            if (!conversation.groupChat) {
                                DropdownMenuItem(
                                    text = { Text("Block contact") },
                                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                                    onClick = { showMenu = false; onBlockUser() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Report user") },
                                    leadingIcon = { Icon(Icons.Outlined.Report, contentDescription = null) },
                                    onClick = { showMenu = false; onReportUser() }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (!isDark) {
                Image(
                    painter = painterResource(id = R.drawable.img_chat_wallpaper_light_1797963566152),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.65f)
                )
            }

            Column(modifier = Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Encrypted with ECDH P-256 & AES-256-GCM. Offline messages wait honestly for peer ACK.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    items(messages, key = { it.id }) { msg ->
                        val mine = msg.senderId == currentUserId
                        val bubbleColor = when {
                            mine && isDark -> OutgoingBubbleDark
                            mine && !isDark -> OutgoingBubbleLight
                            !mine && isDark -> IncomingBubbleDark
                            else -> IncomingBubbleLight
                        }
                        val textColor = when {
                            mine && isDark -> OutgoingBubbleTextDark
                            mine && !isDark -> OutgoingBubbleTextLight
                            !mine && isDark -> IncomingBubbleTextDark
                            else -> IncomingBubbleTextLight
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (mine) 16.dp else 4.dp,
                                    bottomEnd = if (mine) 4.dp else 16.dp
                                ),
                                color = bubbleColor,
                                tonalElevation = 1.dp,
                                modifier = Modifier
                                    .widthIn(max = 300.dp)
                                    .combinedClickable(
                                        onClick = {
                                            if (msg.messageType == "VOICE" && msg.attachmentUri.isNotBlank()) {
                                                if (playingMsgId == msg.id) {
                                                    voiceManager.stopPlayback()
                                                    playingMsgId = null
                                                } else {
                                                    val started = voiceManager.play(msg.attachmentUri) {
                                                        playingMsgId = null
                                                    }
                                                    if (started) playingMsgId = msg.id
                                                }
                                            }
                                        },
                                        onLongClick = { selectedMessage = msg }
                                    )
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    if (msg.forwarded) {
                                        Text(
                                            text = "Forwarded",
                                            style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                                            color = textColor.copy(alpha = 0.7f)
                                        )
                                    }
                                    if (msg.replyToPreview.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(bottom = 4.dp)
                                        ) {
                                            Text(
                                                text = msg.replyToPreview,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = textColor.copy(alpha = 0.85f),
                                                modifier = Modifier.padding(6.dp)
                                            )
                                        }
                                    }

                                    when (msg.messageType) {
                                        "VOICE" -> {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    if (playingMsgId == msg.id) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                                    contentDescription = "Play voice note",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "Voice note • ${formatDuration(msg.durationSec)}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = textColor
                                                )
                                            }
                                        }
                                        "DOCUMENT", "IMAGE" -> {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    if (msg.messageType == "IMAGE") Icons.Outlined.Image else Icons.Outlined.Description,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = msg.body,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = textColor
                                                )
                                            }
                                        }
                                        else -> {
                                            Text(
                                                text = msg.body,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontStyle = if (msg.deleted) FontStyle.Italic else FontStyle.Normal
                                                ),
                                                color = if (msg.deleted) textColor.copy(alpha = 0.6f) else textColor
                                            )
                                        }
                                    }

                                    if (msg.reactionSummary.isNotBlank()) {
                                        Text(
                                            text = msg.reactionSummary.replace(",", " "),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                    }

                                    Spacer(Modifier.height(3.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.End,
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        if (msg.edited && !msg.deleted) {
                                            Text(
                                                text = "edited · ",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = textColor.copy(alpha = 0.6f)
                                            )
                                        }
                                        if (msg.transport != "CLOUD") {
                                            TransportChip(transport = msg.transport)
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = formatShortTime(msg.createdAtMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textColor.copy(alpha = 0.68f)
                                        )
                                        if (mine) {
                                            Spacer(Modifier.width(4.dp))
                                            DeliveryStatusIcon(
                                                status = msg.deliveryStatus,
                                                transport = msg.transport,
                                                tintOverride = textColor.copy(alpha = 0.7f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }

                // Reply preview strip
                if (replyTarget != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = replyTarget?.body.orEmpty(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            IconButton(onClick = { replyTarget = null }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel reply")
                            }
                        }
                    }
                }

                // Honest Offline SIM SMS banner when offline
                if (!isOnline && conversation.peerPhone.isNotBlank()) {
                    Surface(
                        color = MeshAmber.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Sms, contentDescription = null, tint = MeshAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (hasSendSmsPermission)
                                    "Offline • Sends via SIM SMS (uses carrier SMS plan)"
                                else
                                    "Offline • Allow SIM SMS to send at any distance",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    if (hasSendSmsPermission) {
                                        onSendViaSms(inputText.ifBlank { messages.lastOrNull()?.body.orEmpty() })
                                    } else {
                                        smsPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.SEND_SMS,
                                                Manifest.permission.RECEIVE_SMS,
                                                Manifest.permission.READ_PHONE_STATE
                                            )
                                        )
                                    }
                                }
                            ) {
                                Text(if (hasSendSmsPermission) "Messages" else "Allow SMS")
                            }
                        }
                    }
                }

                // Composer bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = {
                                    inputText = it
                                    onTypingChanged(it.isNotBlank())
                                },
                                placeholder = {
                                    Text(
                                        when {
                                            isRecordingVoice -> "Recording voice note…"
                                            isOnline -> "Message"
                                            conversation.peerPhone.isNotBlank() -> "Message (sends via SIM SMS)"
                                            else -> "Message (offline queue)"
                                        }
                                    )
                                },
                                maxLines = 4,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 4.dp)
                                    .testTag("message_input")
                            )
                            IconButton(
                                onClick = { showAttachSheet = true },
                                modifier = Modifier.testTag("attach_button")
                            ) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = "Attach file")
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = CircleShape,
                        color = if (isRecordingVoice) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(50.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (inputText.isNotBlank()) {
                                    onSendMessage(
                                        inputText,
                                        "TEXT",
                                        replyTarget?.id.orEmpty(),
                                        replyTarget?.body.orEmpty(),
                                        "",
                                        "",
                                        0L,
                                        0,
                                        false
                                    )
                                    inputText = ""
                                    replyTarget = null
                                    onTypingChanged(false)
                                } else if (isRecordingVoice) {
                                    val result = voiceManager.stopRecording()
                                    isRecordingVoice = false
                                    if (result != null) {
                                        onSendMessage(
                                            "Voice message (${formatDuration(result.second)})",
                                            "VOICE",
                                            replyTarget?.id.orEmpty(),
                                            replyTarget?.body.orEmpty(),
                                            result.first,
                                            "voice_note.m4a",
                                            0L,
                                            result.second,
                                            !isOnline
                                        )
                                        replyTarget = null
                                    }
                                } else {
                                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (hasMic) {
                                        isRecordingVoice = voiceManager.startRecording() != null
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("send_or_mic_button")
                        ) {
                            Icon(
                                imageVector = when {
                                    inputText.isNotBlank() -> Icons.AutoMirrored.Outlined.Send
                                    isRecordingVoice -> Icons.Outlined.Stop
                                    else -> Icons.Outlined.Mic
                                },
                                contentDescription = if (inputText.isNotBlank()) "Send message" else if (isRecordingVoice) "Stop recording" else "Record voice message",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    // Message actions sheet
    if (selectedMessage != null) {
        val msg = selectedMessage!!
        ModalBottomSheet(onDismissRequest = { selectedMessage = null }) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf("👍", "❤️", "😂", "🔥", "🙏").forEach { emoji ->
                        TextButton(onClick = { onReactMessage(msg.id, emoji); selectedMessage = null }) {
                            Text(emoji, style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
                TextButton(
                    onClick = { replyTarget = msg; selectedMessage = null },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Reply", modifier = Modifier.weight(1f))
                }
                TextButton(
                    onClick = { forwardTargetMsg = msg; selectedMessage = null },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Forward, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Forward", modifier = Modifier.weight(1f))
                }
                TextButton(
                    onClick = { onSendViaSms(msg.body); selectedMessage = null },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Sms, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Send via SIM SMS", modifier = Modifier.weight(1f))
                }
                if (msg.senderId == currentUserId && !msg.deleted) {
                    TextButton(
                        onClick = {
                            editingMessage = msg
                            editBuffer = msg.body
                            selectedMessage = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("Edit", modifier = Modifier.weight(1f))
                    }
                    TextButton(
                        onClick = { onDeleteMessage(msg.id); selectedMessage = null },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Text("Delete", color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Attachments sheet
    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text("Attach & share", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                TextButton(
                    onClick = {
                        showAttachSheet = false
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Photo or Video (System Picker)", modifier = Modifier.weight(1f))
                }
                TextButton(
                    onClick = {
                        showAttachSheet = false
                        docPickerLauncher.launch(arrayOf("*/*"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Document", modifier = Modifier.weight(1f))
                }
                TextButton(
                    onClick = {
                        showAttachSheet = false
                        onSendViaSms(inputText.ifBlank { messages.lastOrNull()?.body.orEmpty() })
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Sms, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Send via SIM SMS (Any Distance)", modifier = Modifier.weight(1f))
                }
                TextButton(
                    onClick = {
                        showAttachSheet = false
                        onSendMessage(
                            inputText.ifBlank { "Offline nearby ping" },
                            "TEXT",
                            replyTarget?.id.orEmpty(),
                            replyTarget?.body.orEmpty(),
                            "",
                            "",
                            0L,
                            0,
                            true
                        )
                        inputText = ""
                        replyTarget = null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Optional: Nearby Bluetooth / Wi-Fi Direct", modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Edit dialog
    if (editingMessage != null) {
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("Edit message") },
            text = {
                OutlinedTextField(
                    value = editBuffer,
                    onValueChange = { editBuffer = it },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onEditMessage(editingMessage!!.id, editBuffer)
                    editingMessage = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("Cancel") }
            }
        )
    }

    // Forward dialog
    if (forwardTargetMsg != null) {
        AlertDialog(
            onDismissRequest = { forwardTargetMsg = null },
            title = { Text("Forward message to") },
            text = {
                Column {
                    allConversations.filter { it.id != conversation.id }.take(6).forEach { target ->
                        TextButton(
                            onClick = {
                                onForwardMessage(target.id, forwardTargetMsg!!)
                                forwardTargetMsg = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(target.title, modifier = Modifier.weight(1f))
                        }
                    }
                    if (allConversations.size <= 1) {
                        Text("Create another chat first to forward messages.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardTargetMsg = null }) { Text("Close") }
            }
        )
    }

    // E2E safety number verification dialog
    if (showSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showSafetyDialog = false },
            title = { Text("Verify Security Code") },
            text = {
                Column {
                    Text(
                        "Compare this SHA-256 fingerprint with ${conversation.title}'s device to confirm end-to-end encryption.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = safetyNumber,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSafetyDialog = false }) { Text("Done") }
            }
        )
    }
}

private fun queryDisplayNameAndSize(context: android.content.Context, uri: Uri): Pair<String, Long> {
    var name = "attachment"
    var size = 0L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
    }
    return name to size
}
