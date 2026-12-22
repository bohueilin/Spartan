// security-crypto 1.1.0 deprecates this whole API with no drop-in successor; this file is its only user.
@file:Suppress("DEPRECATION")

package com.spartan.data.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase-2 secure token storage: OAuth access/refresh tokens encrypted at rest via
 * `EncryptedSharedPreferences` with an AES-256-GCM master key held in the Android Keystore.
 * Used when a real integration is enabled or a previous installation left tokens to erase.
 * Values never touch Room, logs, analytics, or crash reports.
 */
@Singleton
class EncryptedTokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : SecureTokenStore {

    private val prefs by lazy {
        // Keyset corruption (backup restore to a new device, cleared Keystore, OS bug) would
        // otherwise crash-loop every token access. Recovery is safe here BECAUSE this store holds
        // only re-obtainable OAuth tokens: drop the unreadable file and let the user re-connect.
        try {
            createPrefs()
        } catch (_: Exception) {
            context.deleteSharedPreferences(PREFS_FILE)
            createPrefs()
        }
    }

    private fun createPrefs() = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun save(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun load(key: String): String? = prefs.getString(key, null)

    override fun clear(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    override fun replaceWhoopSession(access: String?, refresh: String?) {
        try {
            val editor = prefs.edit()
            if (access == null || refresh == null) {
                editor.remove(SecureTokenStore.WHOOP_ACCESS).remove(SecureTokenStore.WHOOP_REFRESH)
            } else {
                editor.putString(SecureTokenStore.WHOOP_ACCESS, access)
                    .putString(SecureTokenStore.WHOOP_REFRESH, refresh)
            }
            editor.apply()
        } catch (failure: Exception) {
            if (access != null || refresh != null) throw failure
            // An unreadable keyset cannot support selective erasure. Drop this tokens-only file.
            context.deleteSharedPreferences(PREFS_FILE)
        }
    }

    internal companion object {
        private const val PREFS_FILE = "spartan_secure_tokens"

        // An offline build installed over personal debug must still erase previously saved tokens.
        fun exists(context: Context): Boolean =
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE).all.isNotEmpty()
    }
}
