package com.venomcoeg.dalarm

import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import com.venomcoeg.dalarm.data.SecurityManager

class SecurityLockActivity : AppCompatActivity() {
    private lateinit var securityManager: SecurityManager
    private lateinit var message: TextView
    private lateinit var pinDisplay: TextView
    private lateinit var actionButton: MaterialButton
    private lateinit var usePinButton: MaterialButton
    private lateinit var biometricSwitch: SwitchMaterial
    private lateinit var lengthGroup: RadioGroup
    private val pinDigits = StringBuilder()
    private var firstPin = ""
    private var awaitingConfirmation = false
    private var isVerifyMode = false
    private var biometricPrompt: BiometricPrompt? = null
    private var biometricStarted = false
    private var usingPin = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        securityManager = SecurityManager(this)
        isVerifyMode = intent.getStringExtra(EXTRA_MODE) == MODE_VERIFY
        setContentView(R.layout.activity_security_lock)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isVerifyMode) {
                    message.text = "Verifikasi diperlukan untuk membuka dAlarm."
                } else {
                    finish()
                }
            }
        })

        message = findViewById(R.id.securityMessage)
        pinDisplay = findViewById(R.id.pinDisplay)
        actionButton = findViewById(R.id.pinActionButton)
        usePinButton = findViewById(R.id.usePinButton)
        biometricSwitch = findViewById(R.id.biometricSwitch)
        lengthGroup = findViewById(R.id.pinLengthGroup)

        setupMode()
        setupKeypad()
        actionButton.setOnClickListener { onPinAction() }
        usePinButton.setOnClickListener { usePinInstead() }
        if (isVerifyMode && securityManager.isBiometricEnabled() && SecurityManager.canUseBiometric(this)) {
            window.decorView.post { showBiometricPrompt() }
        }
    }

    private fun setupMode() {
        val supported = SecurityManager.canUseBiometric(this)
        findViewById<TextView>(R.id.securityTitle).text =
            if (isVerifyMode) "Verifikasi Keamanan" else "Atur PIN Keamanan"
        message.text = if (isVerifyMode) "Masukkan PIN untuk membuka dAlarm." else "Buat PIN 4 atau 6 digit."
        lengthGroup.visibility = if (isVerifyMode) View.GONE else View.VISIBLE
        findViewById<View>(R.id.biometricUnavailable).visibility =
            if (!isVerifyMode && !supported) View.VISIBLE else View.GONE
        biometricSwitch.visibility = if (!isVerifyMode && supported) View.VISIBLE else View.GONE
        biometricSwitch.isChecked = supported && securityManager.isBiometricEnabled()
        usePinButton.visibility = if (
            isVerifyMode && securityManager.isBiometricEnabled() && supported
        ) View.VISIBLE else View.GONE
        actionButton.text = if (isVerifyMode) "Verifikasi PIN" else "Lanjut"
        updatePinDisplay()
    }

    private fun setupKeypad() {
        val numberIds = listOf(
            R.id.key0, R.id.key1, R.id.key2, R.id.key3, R.id.key4,
            R.id.key5, R.id.key6, R.id.key7, R.id.key8, R.id.key9
        )
        numberIds.forEach { id ->
            findViewById<MaterialButton>(id).setOnClickListener { button ->
                val maxDigits = if (isVerifyMode) 6 else activePinLength()
                if (pinDigits.length < maxDigits) {
                    pinDigits.append((button as MaterialButton).text.toString())
                    updatePinDisplay()
                }
            }
        }
        findViewById<MaterialButton>(R.id.keyBackspace).setOnClickListener {
            if (pinDigits.isNotEmpty()) pinDigits.deleteCharAt(pinDigits.lastIndex)
            updatePinDisplay()
        }
        findViewById<MaterialButton>(R.id.keyClear).setOnClickListener {
            pinDigits.clear()
            updatePinDisplay()
        }
        lengthGroup.setOnCheckedChangeListener { _, _ ->
            if (!awaitingConfirmation) {
                pinDigits.clear()
                updatePinDisplay()
            }
        }
    }

    private fun onPinAction() {
        val pin = pinDigits.toString()
        if (isVerifyMode) {
            if (pin.length != 4 && pin.length != 6) {
                message.text = "PIN harus terdiri dari 4 atau 6 angka."
                return
            }
            if (securityManager.verifyPin(pin)) {
                completeSuccessfully()
            } else {
                pinDigits.clear()
                updatePinDisplay()
                message.text = "PIN belum cocok. Silakan coba lagi."
            }
            return
        }

        val expectedLength = activePinLength()
        if (!awaitingConfirmation) {
            if (pin.length != expectedLength) {
                message.text = "Masukkan tepat $expectedLength angka untuk PIN baru."
                return
            }
            firstPin = pin
            pinDigits.clear()
            awaitingConfirmation = true
            lengthGroup.visibility = View.GONE
            actionButton.text = "Simpan PIN"
            message.text = "Masukkan ulang PIN untuk konfirmasi."
            updatePinDisplay()
            return
        }

        if (pin.length != firstPin.length || pin != firstPin) {
            pinDigits.clear()
            message.text = "PIN tidak sama. Masukkan ulang konfirmasi PIN."
            updatePinDisplay()
            return
        }

        if (!securityManager.setPin(pin)) {
            message.text = "PIN harus terdiri dari 4 atau 6 angka."
            return
        }
        securityManager.setBiometricEnabled(
            biometricSwitch.visibility == View.VISIBLE && biometricSwitch.isChecked
        )
        completeSuccessfully()
    }

    private fun activePinLength(): Int =
        if (lengthGroup.checkedRadioButtonId == R.id.pinLength6) 6 else 4

    private fun updatePinDisplay() {
        pinDisplay.text = "● ".repeat(pinDigits.length).trim()
    }

    private fun showBiometricPrompt() {
        if (biometricStarted || isFinishing) return
        biometricStarted = true
        val executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    completeSuccessfully()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    message.text = "Sidik jari belum cocok. Coba lagi atau gunakan PIN."
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (!isFinishing && !usingPin) {
                        message.text = "Gunakan PIN untuk melanjutkan."
                        usePinButton.visibility = View.VISIBLE
                    }
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verifikasi Sidik Jari")
            .setSubtitle("Buka keamanan dAlarm")
            .setNegativeButtonText("Gunakan PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        biometricPrompt?.authenticate(promptInfo)
    }

    private fun usePinInstead() {
        usingPin = true
        biometricPrompt?.cancelAuthentication()
        usePinButton.visibility = View.GONE
        message.text = "Masukkan PIN 4 atau 6 digit Anda."
    }

    private fun completeSuccessfully() {
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        const val EXTRA_MODE = "security_mode"
        const val MODE_CREATE = "create"
        const val MODE_VERIFY = "verify"
    }
}
