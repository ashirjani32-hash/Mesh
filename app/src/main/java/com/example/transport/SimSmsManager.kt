package com.example.transport

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.crypto.E2EEncryptionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SimCardInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val displayName: String
)

data class SmsStatusEvent(
    val messageId: String,
    val status: String, // SENT, DELIVERED, FAILED
    val detail: String
)

/**
 * Genuine long-distance offline SIM SMS engine using Android's SmsManager & SubscriptionManager.
 *
 * Works at ANY distance with cellular SIM signal (no Internet or Bluetooth needed).
 * Uses the user's SIM carrier SMS plan/balance. Delivery ticks update ONLY from real
 * carrier SMS_SENT and SMS_DELIVERED BroadcastReceiver callbacks.
 */
class SimSmsManager(
    private val context: Context,
    private val onStatusEvent: (SmsStatusEvent) -> Unit
) {
    private val _hasSendPermission = MutableStateFlow(checkPermission(Manifest.permission.SEND_SMS))
    val hasSendPermission: StateFlow<Boolean> = _hasSendPermission.asStateFlow()

    private val _hasReceivePermission = MutableStateFlow(checkPermission(Manifest.permission.RECEIVE_SMS))
    val hasReceivePermission: StateFlow<Boolean> = _hasReceivePermission.asStateFlow()

    private val _simCards = MutableStateFlow<List<SimCardInfo>>(emptyList())
    val simCards: StateFlow<List<SimCardInfo>> = _simCards.asStateFlow()

    private val _selectedSubscriptionId = MutableStateFlow(-1)
    val selectedSubscriptionId: StateFlow<Int> = _selectedSubscriptionId.asStateFlow()

    private val _carrierLabel = MutableStateFlow("Checking SIM…")
    val carrierLabel: StateFlow<String> = _carrierLabel.asStateFlow()

    private var receiversRegistered = false

    private val sentReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val messageId = intent?.getStringExtra(EXTRA_MESSAGE_ID).orEmpty()
            if (messageId.isBlank()) return
            when (resultCode) {
                Activity.RESULT_OK -> onStatusEvent(
                    SmsStatusEvent(messageId, "SENT", "Carrier accepted SMS for transmission")
                )
                SmsManager.RESULT_ERROR_NO_SERVICE -> onStatusEvent(
                    SmsStatusEvent(messageId, "FAILED", "No SIM cellular service")
                )
                SmsManager.RESULT_ERROR_RADIO_OFF -> onStatusEvent(
                    SmsStatusEvent(messageId, "FAILED", "Cellular radio is off (check Airplane Mode)")
                )
                SmsManager.RESULT_ERROR_GENERIC_FAILURE -> onStatusEvent(
                    SmsStatusEvent(messageId, "FAILED", "Carrier rejected SMS (check SMS balance/plan)")
                )
                else -> onStatusEvent(
                    SmsStatusEvent(messageId, "FAILED", "SMS send failed (code $resultCode)")
                )
            }
        }
    }

    private val deliveredReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val messageId = intent?.getStringExtra(EXTRA_MESSAGE_ID).orEmpty()
            if (messageId.isBlank()) return
            if (resultCode == Activity.RESULT_OK) {
                onStatusEvent(SmsStatusEvent(messageId, "DELIVERED", "Delivered by SIM carrier"))
            } else {
                onStatusEvent(SmsStatusEvent(messageId, "FAILED", "Carrier reported SMS delivery failed"))
            }
        }
    }

    init {
        registerReceivers()
        refreshSimState()
    }

    fun checkPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun refreshSimState() {
        _hasSendPermission.value = checkPermission(Manifest.permission.SEND_SMS)
        _hasReceivePermission.value = checkPermission(Manifest.permission.RECEIVE_SMS)

        val tm = context.getSystemService(TelephonyManager::class.java)
        val opName = runCatching { tm?.networkOperatorName }.getOrNull().orEmpty()
        val hasSim = runCatching { tm?.simState == TelephonyManager.SIM_STATE_READY }.getOrDefault(false)
        _carrierLabel.value = when {
            opName.isNotBlank() -> opName
            hasSim -> "SIM Ready"
            else -> "No SIM detected"
        }

        if (checkPermission(Manifest.permission.READ_PHONE_STATE)) {
            val subMgr = context.getSystemService(SubscriptionManager::class.java)
            val active = runCatching { subMgr?.activeSubscriptionInfoList }.getOrNull().orEmpty()
            val list = active.map { info ->
                SimCardInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    carrierName = info.carrierName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" },
                    displayName = info.displayName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" }
                )
            }
            _simCards.value = list
            if (_selectedSubscriptionId.value == -1 && list.isNotEmpty()) {
                _selectedSubscriptionId.value = list.first().subscriptionId
            }
        }
    }

    fun selectSim(subscriptionId: Int) {
        _selectedSubscriptionId.value = subscriptionId
    }

    /**
     * Sends a real SMS directly over the cellular SIM network with carrier SENT/DELIVERED callbacks.
     * Falls back cleanly with an error if permission is denied or number is invalid.
     */
    fun sendDirectSms(
        messageId: String,
        phoneNumber: String,
        body: String,
        encryptForMeshLink: Boolean,
        encryption: E2EEncryptionManager,
        peerPublicKey: String? = null
    ): Result<Unit> {
        refreshSimState()
        if (!hasSendPermission.value) {
            return Result.failure(SecurityException("Grant SIM SMS permission to send directly from MeshLink."))
        }
        val cleanPhone = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleanPhone.length < 6) {
            return Result.failure(IllegalArgumentException("Enter a valid mobile number (at least 6 digits)."))
        }
        val text = body.trim()
        if (text.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message cannot be empty."))
        }

        val payload = if (encryptForMeshLink) {
            encryption.encryptForPeer(text, peerPublicKey?.ifBlank { null })
        } else {
            text
        }

        return runCatching {
            val smsManager = resolveSmsManager()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val reqCode = messageId.hashCode()

            val sentIntent = Intent(ACTION_SMS_SENT).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_MESSAGE_ID, messageId)
            }
            val deliveredIntent = Intent(ACTION_SMS_DELIVERED).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_MESSAGE_ID, messageId)
            }

            val parts = smsManager.divideMessage(payload)
            if (parts.size <= 1) {
                val sentPi = PendingIntent.getBroadcast(context, reqCode, sentIntent, flags)
                val deliveredPi = PendingIntent.getBroadcast(context, reqCode + 1, deliveredIntent, flags)
                smsManager.sendTextMessage(cleanPhone, null, payload, sentPi, deliveredPi)
            } else {
                val sentList = ArrayList<PendingIntent>(parts.size)
                val deliveredList = ArrayList<PendingIntent>(parts.size)
                parts.indices.forEach { i ->
                    sentList.add(PendingIntent.getBroadcast(context, reqCode + i * 2, sentIntent, flags))
                    deliveredList.add(PendingIntent.getBroadcast(context, reqCode + i * 2 + 1, deliveredIntent, flags))
                }
                smsManager.sendMultipartTextMessage(cleanPhone, null, parts, sentList, deliveredList)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(): SmsManager {
        val subId = _selectedSubscriptionId.value
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subId > 0) base.createForSubscriptionId(subId) else base
        } else {
            if (subId > 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        ContextCompat.registerReceiver(
            context,
            sentReceiver,
            IntentFilter(ACTION_SMS_SENT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            context,
            deliveredReceiver,
            IntentFilter(ACTION_SMS_DELIVERED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiversRegistered = true
    }

    fun release() {
        if (receiversRegistered) {
            runCatching { context.unregisterReceiver(sentReceiver) }
            runCatching { context.unregisterReceiver(deliveredReceiver) }
            receiversRegistered = false
        }
    }

    companion object {
        const val ACTION_SMS_SENT = "com.example.meshlink.ACTION_SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.example.meshlink.ACTION_SMS_DELIVERED"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
    }
}
