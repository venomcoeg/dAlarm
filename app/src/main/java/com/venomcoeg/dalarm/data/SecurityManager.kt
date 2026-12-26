package com.venomcoeg.dalarm.data

import android.content.Context
import androidx.biometric.BiometricManager
import java.security.MessageDigest

class SecurityManager(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun isPinSet(): Boolean = !preferences.getString(KEY_PIN_HASH, null).isNullOrBlank()

    /** Stores only the SHA-256 digest; valid PINs are exactly 4 or 6 digits. */
    fun setPin(pin: String): Boolean {
        if (!PIN_PATTERN.matches(pin)) return false
        preferences.edit().putString(KEY_PIN_HASH, sha256(pin)).apply()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        if (!PIN_PATTERN.matches(pin)) return false
        val savedHash = preferences.getString(KEY_PIN_HASH, null) ?: return false
        return MessageDigest.isEqual(
            savedHash.toByteArray(Charsets.US_ASCII),
            sha256(pin).toByteArray(Charsets.US_ASCII)
        )
    }

    fun isBiometricEnabled(): Boolean = preferences.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    private fun sha256(value: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    companion object {
        private const val PREFERENCES_NAME = "dalarm_local_security"
        private const val KEY_PIN_HASH = "pin_sha256"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private val PIN_PATTERN = Regex("(?:[0-9]{4}|[0-9]{6})")

        fun canUseBiometric(context: Context): Boolean = try {
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }
}
