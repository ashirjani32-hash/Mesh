package com.example.transport

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.crypto.E2EEncryptionManager

/**
 * Zero-permission Play-Policy compliant SIM SMS fallback launcher.
 *
 * Uses Android's standard `ACTION_SENDTO` (`smsto:`) intent so no restricted SEND_SMS
 * permission is required. Lets the user explicitly send a message over their carrier's
 * cellular SIM SMS network (using their SIM SMS balance/pack) when completely offline
 * and out of Bluetooth/Wi-Fi Direct range.
 */
object SmsFallbackHelper {

    fun openSmsComposer(
        context: Context,
        phoneNumber: String,
        messageBody: String,
        encryptForMeshLink: Boolean,
        encryption: E2EEncryptionManager,
        peerPublicKey: String? = null
    ): Boolean {
        val payload = if (encryptForMeshLink) {
            encryption.encryptForPeer(messageBody, peerPublicKey?.ifBlank { null })
        } else {
            messageBody
        }
        val cleanPhone = phoneNumber.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$cleanPhone")
            putExtra("sms_body", payload)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
