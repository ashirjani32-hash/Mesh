package com.example.data.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.data.local.ContactEntity

/**
 * Reads device contacts strictly when READ_CONTACTS runtime permission is granted.
 */
object DeviceContactsReader {
    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun readPhoneContacts(context: Context): List<ContactEntity> {
        if (!hasPermission(context)) return emptyList()
        val results = mutableMapOf<String, ContactEntity>()
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        ) ?: return emptyList()

        cursor.use { c ->
            val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext()) {
                val name = c.getString(nameIdx)?.trim().orEmpty()
                val rawPhone = c.getString(numIdx)?.trim().orEmpty()
                val normalized = rawPhone.filter { it.isDigit() || it == '+' }
                if (name.isNotBlank() && normalized.length >= 6) {
                    val uid = "phone_${normalized.filter { it.isDigit() }.takeLast(12)}"
                    if (!results.containsKey(uid)) {
                        results[uid] = ContactEntity(
                            uid = uid,
                            displayName = name,
                            phoneNumber = normalized,
                            about = "Device contact • Ready for SIM SMS fallback",
                            source = "DEVICE"
                        )
                    }
                }
            }
        }
        return results.values.toList()
    }
}
