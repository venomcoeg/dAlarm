package com.venomcoeg.dalarm

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.util.PoweredByFooter
import com.venomcoeg.dalarm.util.SecurityGuard

class LoginActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        authRepository = AuthRepository(this)

        if (authRepository.currentSession() != null) {
            openMain()
            return
        }

        setContentView(R.layout.activity_login)
        findViewById<MaterialButton>(R.id.loginButton).setOnClickListener { login() }
        findViewById<MaterialButton>(R.id.demoLoginButton).setOnClickListener {
            setButtonsEnabled(false)
            authRepository.loginDemo(::onAuthResult)
        }
        findViewById<TextView>(R.id.registerLink).setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
        PoweredByFooter.bind(findViewById(R.id.footerLink))
    }

    private fun login() {
        val email = findViewById<TextInputEditText>(R.id.emailInput).text?.toString().orEmpty()
        val password = findViewById<TextInputEditText>(R.id.passwordInput).text?.toString().orEmpty()
        setButtonsEnabled(false)
        authRepository.login(email, password, ::onAuthResult)
    }

    private fun onAuthResult(result: Result<com.venomcoeg.dalarm.model.UserProfile>) {
        runOnUiThread {
            setButtonsEnabled(true)
            result.onSuccess { openMain() }
                .onFailure { error ->
                    Toast.makeText(
                        this,
                        error.message ?: "Tidak dapat masuk. Silakan coba lagi.",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        findViewById<MaterialButton?>(R.id.loginButton)?.isEnabled = enabled
        findViewById<MaterialButton?>(R.id.demoLoginButton)?.isEnabled = enabled
    }

    private fun openMain() {
        val destination = if (OnboardingStatus.isCompleted(this)) {
            MainActivity::class.java
        } else {
            OnboardingChecklistActivity::class.java
        }
        startActivity(
            Intent(this, destination)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
