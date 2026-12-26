package com.venomcoeg.dalarm

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.OnboardingStatus
import com.venomcoeg.dalarm.util.PoweredByFooter

class RegisterActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authRepository = AuthRepository(this)
        setContentView(R.layout.activity_register)
        setupDropdowns()

        findViewById<MaterialButton>(R.id.registerButton).setOnClickListener { register() }
        findViewById<android.widget.TextView>(R.id.backToLoginLink).setOnClickListener { finish() }
        PoweredByFooter.bind(findViewById(R.id.footerLink))
    }

    private fun setupDropdowns() {
        val rtInput = findViewById<MaterialAutoCompleteTextView>(R.id.rtInput)
        rtInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, listOf("rt_01", "rt_02")))
        rtInput.setText("rt_01", false)

        val roleInput = findViewById<MaterialAutoCompleteTextView>(R.id.roleInput)
        roleInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, listOf("warga", "pengurus_rt"))
        )
        roleInput.setText("warga", false)
    }

    private fun register() {
        val name = input(R.id.nameInput)
        val email = input(R.id.emailInput)
        val password = input(R.id.passwordInput)
        val house = input(R.id.houseInput)
        val wa = input(R.id.whatsappInput)
        val rt = findViewById<MaterialAutoCompleteTextView>(R.id.rtInput).text.toString()
        val role = findViewById<MaterialAutoCompleteTextView>(R.id.roleInput).text.toString()

        if (role == "pengurus_rt" && authRepository.usesFirebaseBackend()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Peran pengurus perlu persetujuan")
                .setMessage("Aplikasi tidak dapat memberi hak pengurus RT kepada dirinya sendiri. Akun Firebase akan didaftarkan sebagai warga; minta admin proyek RT mengubah peran setelah memverifikasi akun.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Daftar sebagai warga") { _, _ ->
                    submitRegistration(name, email, password, house, wa, rt, "warga")
                }
                .show()
            return
        }

        submitRegistration(name, email, password, house, wa, rt, role)
    }

    private fun submitRegistration(
        name: String,
        email: String,
        password: String,
        house: String,
        wa: String,
        rt: String,
        role: String
    ) {
        findViewById<MaterialButton>(R.id.registerButton).isEnabled = false
        authRepository.register(name, email, password, house, wa, rt, role) { result ->
            runOnUiThread {
                findViewById<MaterialButton>(R.id.registerButton).isEnabled = true
                result.onSuccess {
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
                }.onFailure { error ->
                    Toast.makeText(
                        this,
                        error.message ?: "Pendaftaran belum berhasil. Periksa kembali data Anda.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun input(id: Int): String =
        findViewById<TextInputEditText>(id).text?.toString().orEmpty()
}
