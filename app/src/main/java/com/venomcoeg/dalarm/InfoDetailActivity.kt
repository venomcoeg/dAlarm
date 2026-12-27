package com.venomcoeg.dalarm

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.util.SecurityGuard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Halaman detail Info Lingkungan yang dibuka dari notifikasi biasa atau tab Info Lingkungan. */
class InfoDetailActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityGuard.verifyAppIntegrity(this)) return
        if (AuthRepository(this).currentSession() == null) {
            startActivity(
                android.content.Intent(this, LoginActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }
        setContentView(R.layout.activity_info_detail)

        val judul = intent.getStringExtra(NotificationHelper.EXTRA_INFO_JUDUL).orEmpty()
        val isi = intent.getStringExtra(NotificationHelper.EXTRA_INFO_ISI).orEmpty()
        val pengirim = intent.getStringExtra(NotificationHelper.EXTRA_INFO_PENGIRIM).orEmpty()
        val jenis = intent.getStringExtra(NotificationHelper.EXTRA_INFO_JENIS).orEmpty()
        val waktu = intent.getLongExtra(NotificationHelper.EXTRA_INFO_WAKTU, 0L)

        findViewById<TextView>(R.id.infoDetailJenis).text =
            jenis.ifBlank { "Info Lingkungan" }
        findViewById<TextView>(R.id.infoDetailJudul).text =
            judul.ifBlank { "Info Lingkungan" }
        findViewById<TextView>(R.id.infoDetailIsi).text =
            isi.ifBlank { "Tidak ada isi informasi." }
        findViewById<TextView>(R.id.infoDetailPengirim).text =
            "Pengirim: ${pengirim.ifBlank { "Warga" }}"
        findViewById<TextView>(R.id.infoDetailWaktu).text =
            "Waktu kirim: ${formatTime(waktu)}"

        findViewById<MaterialButton>(R.id.infoDetailCloseButton).setOnClickListener { finish() }
    }

    private fun formatTime(timestamp: Long): String {
        if (timestamp <= 0L) return "tidak tercatat"
        return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(timestamp))
    }
}
