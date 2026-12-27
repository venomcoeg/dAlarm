package com.venomcoeg.dalarm

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.FirebaseApp
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.InfoRepository
import com.venomcoeg.dalarm.model.InfoItem
import com.venomcoeg.dalarm.util.SecurityGuard
import java.util.Locale

/**
 * Layar penuh Kirim Info Lingkungan: grid 2x3 kriteria dengan stroke tipis & bayangan,
 * satu input multiline besar, lalu tombol Batal dan Kirim Info.
 */
class InfoComposerActivity : AppCompatActivity() {
    private data class InfoCriterion(
        val label: String,
        val containerId: Int,
        val textId: Int
    )

    private val criteria = listOf(
        InfoCriterion("Pengumuman Lingkungan", R.id.infoCriterionPengumuman, R.id.infoCriterionPengumumanText),
        InfoCriterion("Berita Duka", R.id.infoCriterionDuka, R.id.infoCriterionDukaText),
        InfoCriterion("Kerja Bakti", R.id.infoCriterionKerjaBakti, R.id.infoCriterionKerjaBaktiText),
        InfoCriterion("Kegiatan Warga", R.id.infoCriterionKegiatan, R.id.infoCriterionKegiatanText),
        InfoCriterion("Kehilangan / Temuan", R.id.infoCriterionKehilangan, R.id.infoCriterionKehilanganText),
        InfoCriterion("Lainnya", R.id.infoCriterionLainnya, R.id.infoCriterionLainnyaText)
    )

    private lateinit var infoRepository: InfoRepository
    private lateinit var profile: com.venomcoeg.dalarm.model.UserProfile
    private lateinit var isiLayout: TextInputLayout
    private lateinit var isiInput: TextInputEditText
    private lateinit var sendButton: View
    private lateinit var sendLabel: TextView
    private var selectedJenis: String? = null
    private var sending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        val session = AuthRepository(this).currentSession()
        if (session == null) {
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }
        profile = session
        infoRepository = InfoRepository(this)
        setContentView(R.layout.activity_info_composer)
        applySystemBarInsets(findViewById(R.id.infoComposerRoot))

        isiLayout = findViewById(R.id.infoIsiLayout)
        isiInput = findViewById(R.id.infoIsiInput)
        sendButton = findViewById(R.id.infoSendButton)
        sendLabel = findViewById(R.id.infoSendButtonText)
        val cancelButton = findViewById<MaterialButton>(R.id.infoCancelButton)

        criteria.forEach { criterion ->
            findViewById<View>(criterion.containerId).setOnClickListener {
                if (sending) return@setOnClickListener
                selectedJenis = criterion.label
                isiLayout.error = null
                isiLayout.hint = "Isi ${criterion.label.lowercase(Locale("id", "ID"))}"
                updateUi()
            }
        }

        cancelButton.setOnClickListener {
            if (!sending) finish()
        }

        sendButton.setOnClickListener { onSendPressed() }

        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        updateUi()
    }

    private fun updateUi() {
        val primary = ContextCompat.getColor(this, R.color.app_text_primary)
        val white = ContextCompat.getColor(this, R.color.app_on_accent)
        val selected = selectedJenis

        criteria.forEach { criterion ->
            val active = criterion.label == selected
            val container = findViewById<FrameLayout>(criterion.containerId)
            container.setBackgroundResource(
                if (active) R.drawable.bg_info_criterion_selected
                else R.drawable.bg_info_criterion_default
            )
            container.elevation = dp(if (active) 8 else 4).toFloat()
            container.isSelected = active
            findViewById<TextView>(criterion.textId).setTextColor(if (active) white else primary)
        }

        isiLayout.visibility = if (selected != null) View.VISIBLE else View.GONE
        val canSend = selected != null && !sending
        sendButton.isEnabled = canSend
        sendButton.alpha = if (canSend) 1f else 0.55f
        sendLabel.text = if (sending) "Mengirim…" else "Kirim Info"
    }

    private fun onSendPressed() {
        if (sending) return
        val jenis = selectedJenis
        if (jenis == null) {
            Toast.makeText(
                this,
                "Pilih salah satu kriteria info terlebih dahulu.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val isi = isiInput.text?.toString()?.trim().orEmpty()
        if (isi.isBlank()) {
            isiLayout.error = "Isi informasi wajib diisi."
            return
        }
        isiLayout.error = null
        sending = true
        updateUi()

        val item = InfoItem(
            groupId = profile.effectiveGroupId,
            jenis = jenis,
            judul = jenis,
            isi = isi,
            pengirimUid = profile.uid,
            pengirimNama = profile.namaLengkap,
            nomorRumahBlok = profile.nomorRumahBlok,
            rtId = profile.rtId,
            waktuKirim = System.currentTimeMillis()
        )
        infoRepository.saveInfo(item) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { saved ->
                    sending = false
                    Toast.makeText(
                        this,
                        "INFO $jenis dikirim ke Group ID ${profile.effectiveGroupId}.",
                        Toast.LENGTH_LONG
                    ).show()
                    if (!isFirebaseConfigured()) {
                        NotificationHelper.showInfoNotification(this, saved)
                    }
                    finish()
                }.onFailure { error ->
                    sending = false
                    updateUi()
                    Toast.makeText(
                        this,
                        error.message ?: "Gagal mengirim Info Lingkungan.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun isFirebaseConfigured(): Boolean = try {
        FirebaseApp.getApps(this).isNotEmpty()
    } catch (_: Exception) {
        false
    }

    private fun applySystemBarInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = bars.left,
                top = dp(24) + bars.top,
                right = bars.right,
                bottom = dp(24) + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
