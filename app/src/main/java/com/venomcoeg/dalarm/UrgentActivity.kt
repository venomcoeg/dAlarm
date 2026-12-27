package com.venomcoeg.dalarm

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.ReportRepository
import com.venomcoeg.dalarm.data.SecurityManager
import com.venomcoeg.dalarm.model.ReportItem
import com.venomcoeg.dalarm.util.SecurityGuard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jalur Darurat Cepat: 6 kriteria besar grid 2x3 tanpa scroll, aksen merah saat dipilih,
 * dan tombol KIRIM di bagian paling bawah. Verifikasi biometrik (BiometricPrompt) atau PIN
 * wajib sebelum alarm dikirim ke topik Group ID.
 */
class UrgentActivity : AppCompatActivity() {
    private lateinit var reportRepository: ReportRepository
    private lateinit var securityManager: SecurityManager

    private data class Criterion(
        val code: String,
        val label: String
    )

    private val criteria = listOf(
        Criterion("PENCURIAN", "Pencurian"),
        Criterion("PEMBEGALAN", "Pembegalan"),
        Criterion("BENCANA", "Bencana"),
        Criterion("PERAMPOKAN", "Perampokan"),
        Criterion("KECELAKAAN", "Kecelakaan"),
        Criterion("BANTUAN MEDIS", "Bantuan Medis")
    )

    private lateinit var criterionButtons: List<MaterialButton>
    private lateinit var sendButton: MaterialButton
    private var selectedIndex = -1
    private var pendingCriterion: Criterion? = null
    private var sending = false
    private var verifying = false
    private var biometricPrompt: BiometricPrompt? = null

    private val securityLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        verifying = false
        val criterion = pendingCriterion
        pendingCriterion = null
        if (result.resultCode == RESULT_OK && criterion != null) {
            sendUrgent(criterion)
        } else if (!sending) {
            updateSelection()
            Toast.makeText(
                this,
                "Verifikasi dibatalkan. Laporan darurat belum dikirim.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        setContentView(R.layout.activity_urgent)
        applySystemBarInsets(findViewById(R.id.urgentRoot))
        reportRepository = ReportRepository(this)
        securityManager = SecurityManager(this)
        val profile = AuthRepository(this).currentSession()
        if (profile == null) {
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }

        findViewById<TextView>(R.id.urgentGroupId).text =
            "Group ID: ${profile.effectiveGroupId}"
        criterionButtons = listOf(
            findViewById(R.id.criterionPencurian),
            findViewById(R.id.criterionPembegalan),
            findViewById(R.id.criterionBencana),
            findViewById(R.id.criterionPerampokan),
            findViewById(R.id.criterionKecelakaan),
            findViewById(R.id.criterionBantuanMedis)
        )
        sendButton = findViewById(R.id.urgentSendButton)
        criterionButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                if (sending || verifying) return@setOnClickListener
                selectedIndex = if (selectedIndex == index) -1 else index
                updateSelection()
            }
        }
        sendButton.setOnClickListener { onSendPressed() }
        updateSelection()
    }

    private fun updateSelection() {
        val surface = ContextCompat.getColor(this, R.color.app_surface)
        val outline = ContextCompat.getColor(this, R.color.app_button_outline)
        val primaryText = ContextCompat.getColor(this, R.color.app_text_primary)
        val accent = ContextCompat.getColor(this, R.color.app_accent)
        val accentLight = ContextCompat.getColor(this, R.color.app_accent_light)
        val onAccent = ContextCompat.getColor(this, R.color.app_on_accent)

        criterionButtons.forEachIndexed { index, button ->
            val selected = index == selectedIndex
            button.backgroundTintList = ColorStateList.valueOf(if (selected) accent else surface)
            button.strokeColor = ColorStateList.valueOf(if (selected) accentLight else outline)
            button.strokeWidth = dp(if (selected) 3 else 1)
            button.elevation = if (selected) dp(6).toFloat() else 0f
            button.setTextColor(if (selected) onAccent else primaryText)
            button.isSelected = selected
        }
        val ready = selectedIndex in criteria.indices && !sending && !verifying
        sendButton.isEnabled = ready
        sendButton.alpha = if (ready) 1f else 0.55f
        sendButton.text = when {
            sending -> "MENGIRIM…"
            verifying -> "VERIFIKASI…"
            else -> "KIRIM"
        }
        sendButton.backgroundTintList = ColorStateList.valueOf(accent)
        sendButton.setTextColor(onAccent)
    }

    private fun onSendPressed() {
        if (sending || verifying) return
        val criterion = criteria.getOrNull(selectedIndex)
        if (criterion == null) {
            Toast.makeText(this, "Pilih salah satu kriteria darurat terlebih dahulu.", Toast.LENGTH_LONG).show()
            return
        }
        pendingCriterion = criterion
        if (securityManager.isPinSet() &&
            securityManager.isBiometricEnabled() &&
            SecurityManager.canUseBiometric(this)
        ) {
            showBiometricPrompt(criterion)
        } else {
            launchPinVerification()
        }
    }

    private fun showBiometricPrompt(criterion: Criterion) {
        verifying = true
        updateSelection()
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    if (sending) return
                    verifying = false
                    pendingCriterion = null
                    sendUrgent(criterion)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(
                        this@UrgentActivity,
                        "Sidik jari belum cocok. Coba lagi atau gunakan PIN.",
                        Toast.LENGTH_SHORT
                    ).show()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (sending) return
                    if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        launchPinVerification()
                    } else if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                        verifying = false
                        pendingCriterion = null
                        updateSelection()
                        Toast.makeText(
                            this@UrgentActivity,
                            "Verifikasi dibatalkan. Laporan darurat belum dikirim.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(
                            this@UrgentActivity,
                            "Biometrik tidak berhasil. Gunakan PIN untuk verifikasi.",
                            Toast.LENGTH_LONG
                        ).show()
                        launchPinVerification()
                    }
                }
            }
        )
        biometricPrompt = prompt
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verifikasi Kirim Darurat")
            .setSubtitle("Konfirmasi ${criterion.label} dengan sidik jari atau PIN")
            .setNegativeButtonText("Gunakan PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(promptInfo)
    }

    private fun launchPinVerification() {
        val mode = if (securityManager.isPinSet()) {
            SecurityLockActivity.MODE_VERIFY
        } else {
            SecurityLockActivity.MODE_CREATE
        }
        securityLauncher.launch(
            Intent(this, SecurityLockActivity::class.java)
                .putExtra(SecurityLockActivity.EXTRA_MODE, mode)
        )
    }

    private fun sendUrgent(criterion: Criterion) {
        val profile = AuthRepository(this).currentSession()
        if (profile == null) {
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }
        sending = true
        updateSelection()
        val report = ReportItem(
            pelaporUid = profile.uid,
            pelaporNama = profile.namaLengkap,
            nomorRumahBlok = profile.nomorRumahBlok,
            rtId = profile.rtId,
            groupId = profile.effectiveGroupId,
            kategori = NotificationHelper.CATEGORY_DARURAT,
            criterion = criterion.code,
            judulRingkas = criterion.label,
            detailIsi = "Kriteria darurat: ${criterion.label}",
            waktuKejadian = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()),
            timestamp = System.currentTimeMillis()
        )
        reportRepository.saveReport(profile.effectiveGroupId, report) { result ->
            runOnUiThread {
                sending = false
                result.onSuccess {
                    Toast.makeText(
                        this,
                        "DARURAT ${criterion.label} dikirim ke Group ID ${profile.effectiveGroupId}.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                }.onFailure { error ->
                    updateSelection()
                    Toast.makeText(
                        this,
                        error.message ?: "Gagal mengirim laporan darurat. Periksa koneksi.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun applySystemBarInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = dp(20) + bars.left,
                top = dp(24) + bars.top,
                right = dp(20) + bars.right,
                bottom = dp(24) + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
