package com.venomcoeg.dalarm

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.venomcoeg.dalarm.data.OnboardingStatus
import java.util.Locale

class OnboardingChecklistActivity : AppCompatActivity() {
    private val recheckMode: Boolean
        get() = intent.getBooleanExtra(EXTRA_RECHECK, false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatuses() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding_checklist)

        findViewById<MaterialButton>(R.id.notificationActionButton).setOnClickListener {
            explainAndRequestNotifications()
        }
        findViewById<MaterialButton>(R.id.fullScreenActionButton).setOnClickListener {
            explainAndOpenFullScreenSettings()
        }
        findViewById<MaterialButton>(R.id.batteryActionButton).setOnClickListener {
            explainAndOpenBatterySettings()
        }
        findViewById<MaterialButton>(R.id.autostartGuideButton).setOnClickListener {
            showAutostartGuide()
        }
        findViewById<MaterialButton>(R.id.autostartDoneButton).setOnClickListener {
            OnboardingStatus.setAutostartAcknowledged(this, true)
            refreshStatuses()
            Toast.makeText(this, "Terima kasih, status Autostart dicatat.", Toast.LENGTH_SHORT).show()
        }
        findViewById<MaterialButton>(R.id.continueButton).setOnClickListener {
            continueToHome()
        }

        refreshStatuses()
    }

    override fun onResume() {
        super.onResume()
        if (findViewById<TextView?>(R.id.notificationStatusText) != null) refreshStatuses()
    }

    private fun explainAndRequestNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            refreshStatuses()
            return
        }
        if (isNotificationPermissionGranted()) {
            refreshStatuses()
            Toast.makeText(this, "Izin notifikasi sudah aktif.", Toast.LENGTH_SHORT).show()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Izinkan notifikasi dAlarm")
            .setMessage("Izin ini diperlukan agar kabar dan suara alarm darurat dari tetangga dapat muncul, termasuk saat layar terkunci.")
            .setNegativeButton("Nanti") { _, _ -> refreshStatuses() }
            .setPositiveButton("Lanjutkan") { _, _ ->
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            .show()
    }

    private fun explainAndOpenFullScreenSettings() {
        if (Build.VERSION.SDK_INT < 34 || canUseFullScreenIntent()) {
            refreshStatuses()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Izinkan tampil di layar terkunci")
            .setMessage("Pengaturan ini membantu alarm Darurat dan Waspada tampil penuh ketika layar HP terkunci. Anda dapat mengubahnya kapan saja.")
            .setNegativeButton("Nanti") { _, _ -> refreshStatuses() }
            .setPositiveButton("Buka Pengaturan") { _, _ -> openFullScreenSettings() }
            .show()
    }

    private fun openFullScreenSettings() {
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:$packageName")
            }
        } else {
            appDetailsIntent()
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(appDetailsIntent())
        }
    }

    private fun explainAndOpenBatterySettings() {
        if (isIgnoringBatteryOptimizations()) {
            refreshStatuses()
            Toast.makeText(this, "dAlarm sudah dikecualikan dari penghemat baterai.", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Jangan tidurkan dAlarm")
            .setMessage("Jika HP menidurkan aplikasi, alarm penting mungkin terlambat. dAlarm tidak menjalankan layanan 24 jam; pengecualian ini membantu pesan FCM penting diterima tepat waktu.")
            .setNegativeButton("Nanti") { _, _ -> refreshStatuses() }
            .setPositiveButton("Buka Pengaturan") { _, _ -> openBatterySettings() }
            .show()
    }

    private fun openBatterySettings() {
        val requestIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(requestIntent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                startActivity(appDetailsIntent())
            }
        }
    }

    private fun showAutostartGuide() {
        val brand = (Build.BRAND + " " + Build.MANUFACTURER).lowercase(Locale.ROOT)
        val (deviceName, instructions) = when {
            listOf("xiaomi", "redmi", "poco").any(brand::contains) ->
                "Xiaomi / Redmi / POCO" to "Buka Info aplikasi dAlarm → Autostart, lalu aktifkan. Pada MIUI/HyperOS, pilih juga Penghemat baterai → Tanpa batasan jika tersedia."
            listOf("oppo", "realme", "oneplus").any(brand::contains) ->
                "OPPO / realme / OnePlus" to "Buka Info aplikasi dAlarm → Penggunaan baterai, izinkan aktivitas latar belakang dan mulai otomatis jika tersedia. Nama menu dapat berbeda menurut versi ColorOS/realme UI."
            brand.contains("vivo") || brand.contains("iqoo") ->
                "vivo / iQOO" to "Buka iManager → Pengelola aplikasi → Mulai otomatis, aktifkan dAlarm. Izinkan juga penggunaan daya latar belakang jika tersedia."
            brand.contains("samsung") ->
                "Samsung" to "Buka Info aplikasi dAlarm → Baterai → Tidak dibatasi. Pada Perawatan perangkat → Baterai → Batas penggunaan latar belakang, tambahkan dAlarm ke aplikasi yang tidak pernah tidur."
            else ->
                "HP Anda" to "Buka Info aplikasi dAlarm → Baterai, izinkan aktivitas latar belakang atau pilih Tidak dibatasi. Cari menu Mulai otomatis/Autostart bila tersedia pada merek HP Anda."
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Panduan Autostart · $deviceName")
            .setMessage(instructions)
            .setNegativeButton("Tutup", null)
            .setNeutralButton("Buka Info Aplikasi") { _, _ ->
                try {
                    startActivity(appDetailsIntent())
                } catch (_: Exception) {
                    Toast.makeText(this, "Buka Setelan HP untuk mencari dAlarm.", Toast.LENGTH_LONG).show()
                }
            }
            .setPositiveButton("Saya Sudah Mengaktifkan") { _, _ ->
                OnboardingStatus.setAutostartAcknowledged(this, true)
                refreshStatuses()
            }
            .show()
    }

    private fun refreshStatuses() {
        val notificationsAllowed = isNotificationPermissionGranted()
        val fullScreenAllowed = Build.VERSION.SDK_INT < 34 || canUseFullScreenIntent()
        val batteryAllowed = isIgnoringBatteryOptimizations()
        val autostartAcknowledged = OnboardingStatus.isAutostartAcknowledged(this)

        setStatus(
            R.id.notificationStatusIcon,
            R.id.notificationStatusText,
            notificationsAllowed,
            if (Build.VERSION.SDK_INT < 33) "Tidak diperlukan pada versi Android ini" else "Izin aktif",
            "Belum diizinkan"
        )
        setStatus(
            R.id.fullScreenStatusIcon,
            R.id.fullScreenStatusText,
            fullScreenAllowed,
            if (Build.VERSION.SDK_INT < 34) "Tidak diperlukan pada versi Android ini" else "Izin layar penuh aktif",
            "Belum diizinkan"
        )
        setStatus(
            R.id.batteryStatusIcon,
            R.id.batteryStatusText,
            batteryAllowed,
            "Penghemat baterai dikecualikan",
            "Masih mengikuti penghemat baterai"
        )
        setStatus(
            R.id.autostartStatusIcon,
            R.id.autostartStatusText,
            autostartAcknowledged,
            "Dikonfirmasi oleh Anda",
            "Belum dikonfirmasi"
        )

        val (deviceName, _) = deviceAutostartInstructions()
        findViewById<TextView>(R.id.autostartDescription).text =
            "Periksa pengaturan latar belakang pada $deviceName. Produsen dapat menamai menu ini berbeda."

        val enabledCount = listOf(
            notificationsAllowed,
            fullScreenAllowed,
            batteryAllowed,
            autostartAcknowledged
        ).count { it }
        findViewById<TextView>(R.id.checklistSummary).text =
            "$enabledCount dari 4 pemeriksaan siap. Anda tetap dapat melanjutkan kapan saja."
        findViewById<MaterialButton>(R.id.notificationActionButton).text = when {
            Build.VERSION.SDK_INT < 33 -> "Sudah siap"
            notificationsAllowed -> "Izin sudah aktif"
            else -> "Izinkan Notifikasi"
        }
        findViewById<MaterialButton>(R.id.fullScreenActionButton).text = when {
            Build.VERSION.SDK_INT < 34 -> "Tidak diperlukan pada Android ini"
            fullScreenAllowed -> "Izin sudah aktif"
            else -> "Buka Pengaturan Layar Penuh"
        }
        findViewById<MaterialButton>(R.id.batteryActionButton).text = if (batteryAllowed) {
            "Pengaturan sudah aktif"
        } else {
            "Atur Penghemat Baterai"
        }
        findViewById<MaterialButton>(R.id.autostartDoneButton).text = if (autostartAcknowledged) {
            "Status Autostart Tersimpan"
        } else {
            "Saya Sudah Mengaktifkan"
        }
    }

    private fun setStatus(iconId: Int, textId: Int, allowed: Boolean, success: String, failure: String) {
        findViewById<TextView>(iconId).apply {
            text = if (allowed) "✓" else "✕"
            setTextColor(getColor(if (allowed) R.color.app_status_success else R.color.app_status_error))
        }
        findViewById<TextView>(textId).apply {
            text = if (allowed) success else failure
            setTextColor(getColor(if (allowed) R.color.app_status_success else R.color.app_status_error))
        }
    }

    private fun continueToHome() {
        val missing = mutableListOf<String>()
        if (!isNotificationPermissionGranted()) missing.add("Notifikasi")
        if (Build.VERSION.SDK_INT >= 34 && !canUseFullScreenIntent()) missing.add("Layar penuh")
        if (!isIgnoringBatteryOptimizations()) missing.add("Penghemat baterai")
        if (!OnboardingStatus.isAutostartAcknowledged(this)) missing.add("Autostart (konfirmasi manual)")

        if (missing.isEmpty()) {
            finishChecklist()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Beberapa izin belum aktif")
            .setMessage(
                "Belum siap: ${missing.joinToString(", ")}. Alarm mungkin tidak muncul tepat waktu pada sebagian HP. Anda tetap boleh lanjut dan mengaturnya nanti melalui menu Cek Izin Sistem / HP."
            )
            .setNegativeButton("Periksa Lagi", null)
            .setPositiveButton("Tetap Lanjut") { _, _ -> finishChecklist() }
            .show()
    }

    private fun finishChecklist() {
        OnboardingStatus.markCompleted(this)
        OnboardingStatus.recordSnapshot(this)
        setResult(RESULT_OK)
        if (recheckMode) {
            finish()
            return
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    private fun isNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    private fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.canUseFullScreenIntent()
        } catch (_: Exception) {
            false
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean = try {
        val manager = getSystemService(POWER_SERVICE) as PowerManager
        manager.isIgnoringBatteryOptimizations(packageName)
    } catch (_: Exception) {
        false
    }

    private fun appDetailsIntent() = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:$packageName")
    )

    private fun deviceAutostartInstructions(): Pair<String, String> {
        val brand = (Build.BRAND + " " + Build.MANUFACTURER).lowercase(Locale.ROOT)
        return when {
            listOf("xiaomi", "redmi", "poco").any(brand::contains) -> "Xiaomi / Redmi / POCO" to "Autostart dan penghemat baterai"
            listOf("oppo", "realme", "oneplus").any(brand::contains) -> "OPPO / realme / OnePlus" to "Mulai otomatis dan aktivitas latar belakang"
            brand.contains("vivo") || brand.contains("iqoo") -> "vivo / iQOO" to "iManager dan mulai otomatis"
            brand.contains("samsung") -> "Samsung" to "Baterai dan aplikasi yang tidak pernah tidur"
            else -> "merek HP ini" to "Baterai dan mulai otomatis"
        }
    }

    companion object {
        const val EXTRA_RECHECK = "onboarding_recheck"
    }
}
