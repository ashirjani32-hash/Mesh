package com.example

import android.app.Application
import com.example.crypto.E2EEncryptionManager
import com.example.data.local.AppPreferences
import com.example.data.local.MeshLinkDatabase

class MeshLinkApp : Application() {
    val database: MeshLinkDatabase by lazy { MeshLinkDatabase.getInstance(this) }
    val preferences: AppPreferences by lazy { AppPreferences(this) }
    val encryption: E2EEncryptionManager by lazy { E2EEncryptionManager(this) }
}
