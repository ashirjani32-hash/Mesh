package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.meshLinkDataStore by preferencesDataStore(name = "meshlink_prefs")

class AppPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RELAY_CONSENT = booleanPreferencesKey("relay_consent")
        val SHOW_LAST_SEEN = booleanPreferencesKey("show_last_seen")
        val READ_RECEIPTS = booleanPreferencesKey("read_receipts")
        val DISCOVERABLE = booleanPreferencesKey("discoverable")
        val ENCRYPT_SMS = booleanPreferencesKey("encrypt_sms")
        val PHONE_NUMBER = stringPreferencesKey("phone_number")
        val LOCAL_HANDLE = stringPreferencesKey("local_handle")
        val PROFILE_ABOUT = stringPreferencesKey("profile_about")
    }

    val themeMode: Flow<ThemeMode> = context.meshLinkDataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        enumValues<ThemeMode>().firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    val relayConsent: Flow<Boolean> = context.meshLinkDataStore.data.map { it[Keys.RELAY_CONSENT] ?: false }
    val showLastSeen: Flow<Boolean> = context.meshLinkDataStore.data.map { it[Keys.SHOW_LAST_SEEN] ?: true }
    val readReceipts: Flow<Boolean> = context.meshLinkDataStore.data.map { it[Keys.READ_RECEIPTS] ?: true }
    val discoverable: Flow<Boolean> = context.meshLinkDataStore.data.map { it[Keys.DISCOVERABLE] ?: true }
    val encryptSmsFallback: Flow<Boolean> = context.meshLinkDataStore.data.map { it[Keys.ENCRYPT_SMS] ?: false }
    val phoneNumber: Flow<String> = context.meshLinkDataStore.data.map { it[Keys.PHONE_NUMBER] ?: "" }
    val localHandle: Flow<String> = context.meshLinkDataStore.data.map { it[Keys.LOCAL_HANDLE] ?: "" }
    val profileAbout: Flow<String> = context.meshLinkDataStore.data.map { it[Keys.PROFILE_ABOUT] ?: "Available on MeshLink" }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.meshLinkDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setRelayConsent(enabled: Boolean) {
        context.meshLinkDataStore.edit { it[Keys.RELAY_CONSENT] = enabled }
    }

    suspend fun setShowLastSeen(enabled: Boolean) {
        context.meshLinkDataStore.edit { it[Keys.SHOW_LAST_SEEN] = enabled }
    }

    suspend fun setReadReceipts(enabled: Boolean) {
        context.meshLinkDataStore.edit { it[Keys.READ_RECEIPTS] = enabled }
    }

    suspend fun setDiscoverable(enabled: Boolean) {
        context.meshLinkDataStore.edit { it[Keys.DISCOVERABLE] = enabled }
    }

    suspend fun setEncryptSmsFallback(enabled: Boolean) {
        context.meshLinkDataStore.edit { it[Keys.ENCRYPT_SMS] = enabled }
    }

    suspend fun setPhoneNumber(phone: String) {
        context.meshLinkDataStore.edit { it[Keys.PHONE_NUMBER] = phone.trim() }
    }

    suspend fun setLocalHandle(handle: String) {
        context.meshLinkDataStore.edit { it[Keys.LOCAL_HANDLE] = handle.trim() }
    }

    suspend fun setProfileAbout(about: String) {
        context.meshLinkDataStore.edit { it[Keys.PROFILE_ABOUT] = about.trim() }
    }
}
