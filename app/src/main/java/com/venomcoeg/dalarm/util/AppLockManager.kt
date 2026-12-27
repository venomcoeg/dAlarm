package com.venomcoeg.dalarm.util

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.venomcoeg.dalarm.R
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.min

/**
 * Mandatory app lock used after registration and whenever dAlarm is reopened.
 * Only a salted SHA-256 digest of the PIN is persisted; the PIN itself is never stored.
 */
class AppLockManager(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    val isLockEnabled: Boolean
        get() = preferences.getBoolean(KEY_IS_LOCK_ENABLED, false)

    val lockType: String
        get() = preferences.getString(KEY_LOCK_TYPE, TYPE_NONE) ?: TYPE_NONE

    val hasPin: Boolean
        get() = !preferences.getString(KEY_PIN_HASH, null).isNullOrBlank() &&
            !preferences.getString(KEY_PIN_SALT, null).isNullOrBlank()

    /** Validates a 4-6 digit PIN, stores its salted digest, and enables PIN lock. */
    fun enablePin(pin: String): Boolean {
        if (!PIN_PATTERN.matches(pin)) return false
        val salt = generateSalt()
        val hash = hashPin(pin, salt)
        preferences.edit()
            .putString(KEY_PIN_SALT, salt)
            .putString(KEY_PIN_HASH, hash)
            .putString(KEY_LOCK_TYPE, TYPE_PIN)
            .putBoolean(KEY_IS_LOCK_ENABLED, true)
            .apply()
        return true
    }

    /** Enables biometric lock; an existing PIN digest is kept as a fallback. */
    fun enableBiometric(): Boolean {
        preferences.edit()
            .putString(KEY_LOCK_TYPE, TYPE_BIOMETRIC)
            .putBoolean(KEY_IS_LOCK_ENABLED, true)
            .apply()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        if (!PIN_PATTERN.matches(pin)) return false
        val salt = preferences.getString(KEY_PIN_SALT, null) ?: return false
        val savedHash = preferences.getString(KEY_PIN_HASH, null) ?: return false
        return MessageDigest.isEqual(
            savedHash.toByteArray(Charsets.US_ASCII),
            hashPin(pin, salt).toByteArray(Charsets.US_ASCII)
        )
    }

    fun disableLock() {
        preferences.edit()
            .putBoolean(KEY_IS_LOCK_ENABLED, false)
            .remove(KEY_LOCK_TYPE)
            .apply()
    }

    /**
     * Non-cancelable PIN setup dialog (PIN 4-6 digits + confirmation).
     * Calls [onSuccess] only after a valid PIN has been hashed and saved.
     */
    fun showPinSetupDialog(
        activity: AppCompatActivity,
        title: String = "Buat PIN Keamanan",
        message: String = "Masukkan PIN 4–6 digit, lalu ulangi untuk konfirmasi.",
        onSuccess: () -> Unit
    ): AlertDialog {
        val content = LayoutInflater.from(activity).inflate(R.layout.dialog_app_lock_pin, null)
        val titleView = content.findViewById<TextView>(R.id.appLockDialogTitle)
        val messageView = content.findViewById<TextView>(R.id.appLockDialogMessage)
        val pinLayout = content.findViewById<TextInputLayout>(R.id.appLockPinLayout)
        val pinInput = content.findViewById<TextInputEditText>(R.id.appLockPinInput)
        val confirmLayout = content.findViewById<TextInputLayout>(R.id.appLockConfirmLayout)
        val confirmInput = content.findViewById<TextInputEditText>(R.id.appLockConfirmInput)
        val actionButton = content.findViewById<MaterialButton>(R.id.appLockActionButton)
        titleView.text = title
        messageView.text = message
        pinLayout.hint = "PIN 4–6 digit"
        confirmLayout.visibility = View.VISIBLE
        confirmLayout.hint = "Ulangi PIN"
        actionButton.text = "Simpan PIN"

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(content)
            .setCancelable(false)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        actionButton.setOnClickListener {
            val pin = pinInput.text?.toString().orEmpty()
            val confirmation = confirmInput.text?.toString().orEmpty()
            pinLayout.error = null
            confirmLayout.error = null
            when {
                !PIN_PATTERN.matches(pin) -> {
                    pinLayout.error = "PIN harus 4–6 digit angka."
                    pinInput.requestFocus()
                }
                pin != confirmation -> {
                    confirmLayout.error = "Konfirmasi PIN tidak sama."
                    confirmInput.requestFocus()
                }
                !enablePin(pin) -> {
                    pinLayout.error = "PIN gagal disimpan. Coba lagi."
                }
                else -> {
                    dialog.dismiss()
                    onSuccess()
                }
            }
        }
        dialog.show()
        styleCardDialog(dialog)
        return dialog
    }

    /**
     * Non-cancelable PIN verification dialog. It cannot be dismissed by back or
     * outside touch; only the stored salted hash can unlock it.
     */
    fun showPinVerifyDialog(
        activity: AppCompatActivity,
        title: String = "Verifikasi Keamanan",
        message: String = "Masukkan PIN untuk membuka dAlarm.",
        onSuccess: () -> Unit
    ): AlertDialog {
        val content = LayoutInflater.from(activity).inflate(R.layout.dialog_app_lock_pin, null)
        val titleView = content.findViewById<TextView>(R.id.appLockDialogTitle)
        val messageView = content.findViewById<TextView>(R.id.appLockDialogMessage)
        val pinLayout = content.findViewById<TextInputLayout>(R.id.appLockPinLayout)
        val pinInput = content.findViewById<TextInputEditText>(R.id.appLockPinInput)
        val confirmLayout = content.findViewById<TextInputLayout>(R.id.appLockConfirmLayout)
        val actionButton = content.findViewById<MaterialButton>(R.id.appLockActionButton)
        titleView.text = title
        messageView.text = message
        confirmLayout.visibility = View.GONE
        pinLayout.hint = "PIN (4–6 digit)"
        actionButton.text = "Buka"
        pinInput.imeOptions = EditorInfo.IME_ACTION_DONE
        pinInput.setImeActionLabel("Buka", EditorInfo.IME_ACTION_DONE)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(content)
            .setCancelable(false)
            .create()
        dialog.setCanceledOnTouchOutside(false)

        fun submit() {
            val pin = pinInput.text?.toString().orEmpty()
            pinLayout.error = null
            when {
                !PIN_PATTERN.matches(pin) -> {
                    pinLayout.error = "PIN harus 4–6 digit angka."
                    pinInput.requestFocus()
                }
                !verifyPin(pin) -> {
                    pinLayout.error = "PIN belum cocok. Coba lagi."
                    pinInput.setText("")
                    pinInput.requestFocus()
                }
                else -> {
                    dialog.dismiss()
                    onSuccess()
                }
            }
        }

        actionButton.setOnClickListener { submit() }
        pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        dialog.show()
        styleCardDialog(dialog)
        pinInput.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        return dialog
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun hashPin(pin: String, salt: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest("$salt|$pin".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        const val PREFERENCES_NAME = "dalarm_lock_prefs"
        const val TYPE_NONE = ""
        const val TYPE_PIN = "PIN"
        const val TYPE_BIOMETRIC = "BIOMETRIC"

        private const val KEY_IS_LOCK_ENABLED = "isLockEnabled"
        private const val KEY_LOCK_TYPE = "lockType"
        private const val KEY_PIN_HASH = "pinHash"
        private const val KEY_PIN_SALT = "pinSalt"
        val PIN_PATTERN = Regex("^[0-9]{4,6}$")

        /** Applies the shared dark rounded card window style to custom-view dialogs. */
        fun styleCardDialog(dialog: AlertDialog) {
            val window = dialog.window ?: return
            val metrics = dialog.context.resources.displayMetrics
            val desiredWidth = (metrics.widthPixels * 0.92f).toInt()
            val maxWidth = (440f * metrics.density).toInt()
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setLayout(
                min(desiredWidth, maxWidth),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        /** True when strong biometric or device credential authentication is usable. */
        fun isBiometricAvailable(context: Context): Boolean = try {
            val manager = BiometricManager.from(context)
            val combined = manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            ) == BiometricManager.BIOMETRIC_SUCCESS
            if (combined) {
                true
            } else if (android.os.Build.VERSION.SDK_INT in 28..29) {
                // Combined biometric + device credential is unsupported on API 28-29;
                // fall back to strong biometric authentication on those versions.
                manager.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG
                ) == BiometricManager.BIOMETRIC_SUCCESS
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }

        /**
         * Shows the system BiometricPrompt (fingerprint with device-credential
         * fallback). [onSuccess] runs only after successful authentication.
         */
        fun showBiometricPrompt(
            activity: FragmentActivity,
            onSuccess: () -> Unit,
            onError: (errorCode: Int, errorMessage: CharSequence) -> Unit
        ) {
            if (activity.isFinishing || activity.isDestroyed) return
            try {
                val executor = ContextCompat.getMainExecutor(activity)
                val prompt = BiometricPrompt(
                    activity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(
                            result: BiometricPrompt.AuthenticationResult
                        ) {
                            super.onAuthenticationSucceeded(result)
                            onSuccess()
                        }

                        override fun onAuthenticationError(
                            errorCode: Int,
                            errString: CharSequence
                        ) {
                            super.onAuthenticationError(errorCode, errString)
                            onError(errorCode, errString)
                        }
                    }
                )
                val builder = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Verifikasi Biometrik dAlarm")
                    .setSubtitle("Buka akses aplikasi")
                if (android.os.Build.VERSION.SDK_INT in 28..29) {
                    // API 28-29 does not support combining biometric and device credential.
                    builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                    )
                    builder.setNegativeButtonText("Gunakan PIN")
                } else {
                    builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                }
                val promptInfo = builder.build()
                prompt.authenticate(promptInfo)
            } catch (error: Exception) {
                onError(
                    BiometricPrompt.ERROR_HW_UNAVAILABLE,
                    "Biometrik tidak dapat dibuka."
                )
            }
        }
    }
}
