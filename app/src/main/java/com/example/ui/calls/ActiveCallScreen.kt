package com.example.ui.calls

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.remote.CallSignalDoc
import com.example.ui.components.AvatarBadge
import com.example.ui.components.formatDuration
import com.example.viewmodel.ActiveCallSession

@Composable
fun IncomingCallBanner(
    signal: CallSignalDoc,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    Surface(
        color = Color(0xFF0B2E27),
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarBadge(name = signal.callerName, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(signal.callerName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Incoming ${signal.callType.lowercase()} call",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Surface(shape = CircleShape, color = Color(0xFFD93838), modifier = Modifier.size(48.dp)) {
                IconButton(onClick = onDecline) {
                    Icon(Icons.Outlined.CallEnd, contentDescription = "Decline call", tint = Color.White)
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(shape = CircleShape, color = Color(0xFF1FB574), modifier = Modifier.size(48.dp)) {
                IconButton(onClick = onAccept) {
                    Icon(Icons.Outlined.Call, contentDescription = "Accept call", tint = Color.White)
                }
            }
        }
    }
}

@Composable
fun ActiveCallScreen(
    session: ActiveCallSession,
    onHangUp: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit
) {
    val context = LocalContext.current
    val permsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(session.callType) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (session.callType == "VIDEO" &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (needed.isNotEmpty()) permsLauncher.launch(needed.toTypedArray())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A2923), Color(0xFF081412))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 64.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AvatarBadge(name = session.peerName, size = 104.dp)
            Spacer(Modifier.height(20.dp))
            Text(session.peerName, color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (session.callState) {
                    "ACCEPTED" -> formatDuration(session.durationSec)
                    "NO_NETWORK" -> "No Internet Connection"
                    "RINGING" -> "Ringing…"
                    else -> session.callState
                },
                color = if (session.callState == "NO_NETWORK") Color(0xFFFFB74D) else Color(0xFF4AD9AC),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = session.statusNote,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp, start = 24.dp, end = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = if (session.muted) Color.White else Color.White.copy(alpha = 0.16f),
                modifier = Modifier.size(56.dp)
            ) {
                IconButton(onClick = onToggleMute) {
                    Icon(
                        if (session.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        contentDescription = "Toggle mute",
                        tint = if (session.muted) Color.Black else Color.White
                    )
                }
            }
            if (session.callType == "VIDEO") {
                Surface(
                    shape = CircleShape,
                    color = if (!session.cameraEnabled) Color.White else Color.White.copy(alpha = 0.16f),
                    modifier = Modifier.size(56.dp)
                ) {
                    IconButton(onClick = onToggleCamera) {
                        Icon(
                            if (session.cameraEnabled) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                            contentDescription = "Toggle camera",
                            tint = if (!session.cameraEnabled) Color.Black else Color.White
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = if (session.speakerOn) Color.White else Color.White.copy(alpha = 0.16f),
                modifier = Modifier.size(56.dp)
            ) {
                IconButton(onClick = onToggleSpeaker) {
                    Icon(
                        Icons.Outlined.VolumeUp,
                        contentDescription = "Toggle speaker",
                        tint = if (session.speakerOn) Color.Black else Color.White
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color(0xFFD93838),
                modifier = Modifier.size(62.dp)
            ) {
                IconButton(onClick = onHangUp) {
                    Icon(Icons.Outlined.CallEnd, contentDescription = "End call", tint = Color.White)
                }
            }
        }
    }
}
