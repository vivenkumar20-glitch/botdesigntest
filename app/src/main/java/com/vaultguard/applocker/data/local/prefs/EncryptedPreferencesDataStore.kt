package com.vaultguard.applocker.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vaultguard.applocker.core.crypto.KeystoreCryptoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vaultguard_encrypted_prefs"
)

/**
 * Jetpack DataStore Preferences where every persisted value is envelope-encrypted
 * using Android Keystore AES-256-GCM before hitting disk (zero plaintext secrets).
 */
class EncryptedPreferencesDataStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private val dataStore = context.vaultDataStore

    fun observeEncryptedString(key: Preferences.Key<String>): Flow<String?> {
        return dataStore.data.map { prefs ->
            prefs[key]?.let { cryptoManager.decryptString(it) }
        }
    }

    suspend fun getString(key: Preferences.Key<String>): String? {
        val raw = dataStore.data.first()[key] ?: return null
        return cryptoManager.decryptString(raw)
    }

    suspend fun putString(key: Preferences.Key<String>, value: String?) {
        dataStore.edit { prefs ->
            if (value == null) {
                prefs.remove(key)
            } else {
                prefs[key] = cryptoManager.encryptString(value)
            }
        }
    }

    val allDecryptedFlow: Flow<Map<String, String>> = dataStore.data.map { prefs ->
        buildMap {
            prefs.asMap().forEach { (k, v) ->
                val str = v as? String ?: return@forEach
                cryptoManager.decryptString(str)?.let { put(k.name, it) }
            }
        }
    }

    suspend fun getAllDecryptedSnapshot(): Map<String, String> = allDecryptedFlow.first()

    suspend fun putBatch(entries: Map<Preferences.Key<String>, String?>) {
        dataStore.edit { prefs ->
            entries.forEach { (k, v) ->
                if (v == null) prefs.remove(k)
                else prefs[k] = cryptoManager.encryptString(v)
            }
        }
    }

    object Keys {
        val PIN_HASH = stringPreferencesKey("enc_pin_hash_v1")
        val PATTERN_HASH = stringPreferencesKey("enc_pattern_hash_v1")
        val FAILED_ATTEMPTS = stringPreferencesKey("enc_failed_attempts")
        val LOCKOUT_UNTIL_EPOCH_MS = stringPreferencesKey("enc_lockout_until_epoch_ms")

        val PROTECTION_ENABLED = stringPreferencesKey("enc_protection_enabled")
        val PRIMARY_AUTH_METHOD = stringPreferencesKey("enc_primary_auth")
        val PIN_LENGTH = stringPreferencesKey("enc_pin_length")
        val BIOMETRIC_ENABLED = stringPreferencesKey("enc_biometric_enabled")
        val SCRAMBLE_KEYPAD = stringPreferencesKey("enc_scramble_keypad")
        val INVISIBLE_PATTERN_LINE = stringPreferencesKey("enc_invisible_pattern")
        val FAKE_CRASH_MODE = stringPreferencesKey("enc_fake_crash_mode")
        val INTRUDER_SELFIE_ENABLED = stringPreferencesKey("enc_intruder_selfie")
        val INTRUDER_THRESHOLD = stringPreferencesKey("enc_intruder_threshold")
        val PROTECT_SYSTEM_SETTINGS = stringPreferencesKey("enc_protect_settings")
        val PROTECT_UNINSTALL = stringPreferencesKey("enc_protect_uninstall")
        val LOCK_SELF_ON_LAUNCH = stringPreferencesKey("enc_lock_self")
        val OVERLAY_SHIELD_ENABLED = stringPreferencesKey("enc_overlay_shield")
        val RELOCK_MODE = stringPreferencesKey("enc_relock_mode")
        val RELOCK_GRACE_SECONDS = stringPreferencesKey("enc_relock_grace_sec")
        val THEME_MODE = stringPreferencesKey("enc_theme_mode")
        val DISGUISE_MODE = stringPreferencesKey("enc_disguise_mode")
        val QUICK_PAUSE_UNTIL_EPOCH_MS = stringPreferencesKey("enc_quick_pause_epoch_ms")
        val CREDENTIAL_CONFIGURED = stringPreferencesKey("enc_credential_configured")
    }
}
