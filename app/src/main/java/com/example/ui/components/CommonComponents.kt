package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.MeshAmber
import com.example.ui.theme.OnlineGreen
import com.example.ui.theme.ReadReceiptBlue
import com.example.ui.theme.SignalMintDark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val avatarPalette = listOf(
    Color(0xFF0B6B5A),
    Color(0xFF1F6E8C),
    Color(0xFF5D4E8C),
    Color(0xFF9C4A3A),
    Color(0xFF3E6E47),
    Color(0xFF7D5A2B)
)

@Composable
fun AvatarBadge(
    name: String,
    size: Dp = 48.dp,
    online: Boolean = false,
    isGroup: Boolean = false,
    modifier: Modifier = Modifier
) {
    val initials = name.trim().split(" ").filter { it.isNotBlank() }
        .take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
        .ifBlank { if (isGroup) "GR" else "ML" }
    val bgColor = avatarPalette[abs(name.hashCode()) % avatarPalette.size]

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        }
        if (online) {
            Box(
                modifier = Modifier
                    .size(size * 0.28f)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(OnlineGreen)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun DeliveryStatusIcon(
    status: String,
    transport: String,
    tintOverride: Color? = null,
    modifier: Modifier = Modifier
) {
    val icon = when (status) {
        "READ" -> Icons.Outlined.DoneAll
        "DELIVERED" -> Icons.Outlined.DoneAll
        "SENT" -> Icons.Outlined.Done
        "FAILED" -> Icons.Outlined.ErrorOutline
        else -> Icons.Outlined.AccessTime
    }
    val tint = when {
        status == "READ" -> ReadReceiptBlue
        status == "FAILED" -> MaterialTheme.colorScheme.error
        status == "QUEUED" || status == "PENDING" -> MeshAmber
        transport == "BLUETOOTH" || transport == "WIFI_DIRECT" -> SignalMintDark
        else -> tintOverride ?: MaterialTheme.colorScheme.onSurfaceVariant
    }
    val description = when (status) {
        "READ" -> "Read"
        "DELIVERED" -> "Delivered ($transport)"
        "SENT" -> "Sent"
        "FAILED" -> "Failed"
        else -> "Queued offline — awaiting delivery"
    }
    Icon(
        imageVector = icon,
        contentDescription = description,
        tint = tint,
        modifier = modifier.size(15.dp)
    )
}

@Composable
fun TransportChip(transport: String, modifier: Modifier = Modifier) {
    val (label, icon, color) = when (transport) {
        "BLUETOOTH" -> Triple("BT", Icons.Outlined.Bluetooth, EmeraldPrimary)
        "WIFI_DIRECT" -> Triple("Wi-Fi P2P", Icons.Outlined.Wifi, SignalMintDark)
        "RELAY" -> Triple("Relay", Icons.Outlined.Hub, MeshAmber)
        "SMS" -> Triple("SMS", Icons.Outlined.Sms, Color(0xFF47645C))
        "QUEUED" -> Triple("Queued", Icons.Outlined.CloudOff, MeshAmber)
        else -> Triple("Cloud", Icons.Outlined.CloudDone, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.13f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(3.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

fun formatShortTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = now - timestampMs
    return if (diff < 86_400_000L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
    } else if (diff < 604_800_000L) {
        SimpleDateFormat("EEE", Locale.getDefault()).format(Date(timestampMs))
    } else {
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(timestampMs))
    }
}

fun formatDuration(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format(Locale.getDefault(), "%d:%02d", mins, secs)
}

fun formatLastSeen(lastSeenMs: Long, online: Boolean): String {
    if (online) return "Online"
    if (lastSeenMs <= 0L) return "Offline"
    val diffMin = (System.currentTimeMillis() - lastSeenMs) / 60_000L
    return when {
        diffMin < 1 -> "Last seen just now"
        diffMin < 60 -> "Last seen ${diffMin}m ago"
        diffMin < 1440 -> "Last seen today at ${formatShortTime(lastSeenMs)}"
        else -> "Last seen ${formatShortTime(lastSeenMs)}"
    }
}
