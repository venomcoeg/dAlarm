package com.venomcoeg.dalarm.util

import java.security.MessageDigest
import java.util.Locale

/**
 * Device-bound registration token generator.
 *
 * Token formula: first 8 hex chars of SHA-256("$deviceIdShort|$SECRET_SALT"),
 * formatted as XXXX-XXXX. Keep [SECRET_SALT] identical to the constant in
 * dAlarm-Master.html.
 */
object RegistrationTokenGuard {
    const val SECRET_SALT = "DALARM_MASTER_2026_9f4c2a7b81e6d035"
    private const val SHORT_ID_LENGTH = 16

    fun shortDeviceId(deviceId: String): String = deviceId
        .trim()
        .lowercase(Locale.ROOT)
        .filter { it in 'a'..'z' || it in '0'..'9' }
        .take(SHORT_ID_LENGTH)

    fun generateToken(deviceId: String): String {
        val deviceIdShort = shortDeviceId(deviceId)
        require(deviceIdShort.length >= SHORT_ID_LENGTH) {
            "ID perangkat terlalu pendek."
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$deviceIdShort|$SECRET_SALT".toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
            .uppercase(Locale.ROOT)
        return digest.take(8).chunked(4).joinToString("-")
    }

    fun verifyToken(deviceId: String, token: String): Boolean {
        val normalizedToken = token.trim().uppercase(Locale.ROOT)
        val expected = runCatching { generateToken(deviceId) }.getOrNull() ?: return false
        return MessageDigest.isEqual(
            normalizedToken.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }
}
