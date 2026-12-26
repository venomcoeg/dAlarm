package com.venomcoeg.dalarm

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus

class LoginActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        findViewById<TextView>(R.id.footerLink).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
            setOnClickListener { openReleasesPage() }
        }
    }

    private fun openReleasesPage() {
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/venomcoeg/dAlarm/releases")
                )
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Tidak ada aplikasi browser untuk membuka halaman rilis dAlarm.",
                Toast.LENGTH_LONG
            ).show()
        }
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
