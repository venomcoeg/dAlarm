package com.venomcoeg.dalarm

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.venomcoeg.dalarm.data.OnboardingStatus

/**
 * Langkah opsi perizinan darurat sekali saja tepat setelah aktivasi Group ID + Key ID.
 * Status tiap kartu diperbarui real-time di onResume(); kedua tombol bawah menandai
 * onboarding_permissions_done = true lalu masuk ke Beranda.
 */
class EmergencyPermissionActivity : AppCompatActivity() {
    private lateinit var dndStatusText: TextView
    private lateinit var overlayStatusText: TextView
    private lateinit var batteryStatusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_emergency_permission)

        dndStatusText = findViewById(R.id.dndStatusText)
        overlayStatusText = findViewById(R.id.overlayStatusText)
        batteryStatusText = findViewById(R.id.batteryStatusText)

        findViewById<MaterialButton>(R.id.dndActionButton).setOnClickListener {
            safeStart(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                "Buka Setelan Jangan Ganggu untuk mengizinkan dAlarm."
            )
        }
        findViewById<MaterialButton>(R.id.overlayActionButton).setOnClickListener {
            safeStart(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                ),
                "Buka Setelan Izin Tampil di Atas Aplikasi untuk dAlarm."
            )
        }
        findViewById<MaterialButton>(R.id.batteryActionButton).setOnClickListener {
            openBatterySettings()
        }
        findViewById<MaterialButton>(R.id.emergencySkipButton).setOnClickListener {
            finishAndEnter()
        }
        findViewById<android.view.View>(R.id.emergencyFinishButton).setOnClickListener {
            finishAndEnter()
        }

        refreshStatuses()
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    private fun refreshStatuses() {
        applyStatus(dndStatusText, hasDndAccess())
        applyStatus(overlayStatusText, Settings.canDrawOverlays(this))
        applyStatus(batteryStatusText, isIgnoringBatteryOptimizations())
    }

    private fun applyStatus(statusView: TextView, active: Boolean) {
        statusView.text = if (active) "Aktif" else "Belum Aktif"
        statusView.setBackgroundResource(
            if (active) R.drawable.bg_status_active else R.drawable.bg_status_inactive
        )
        statusView.setTextColor(
            ContextCompat.getColor(
                this,
                if (active) R.color.app_status_success else R.color.app_text_secondary
            )
        )
    }

    private fun hasDndAccess(): Boolean = try {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.isNotificationPolicyAccessGranted
    } catch (_: Exception) {
        false
    }

    private fun isIgnoringBatteryOptimizations(): Boolean = try {
        val manager = getSystemService(Context.POWER_SERVICE) as PowerManager
        manager.isIgnoringBatteryOptimizations(packageName)
    } catch (_: Exception) {
        false
    }

    private fun openBatterySettings() {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(direct)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                safeStart(appDetailsIntent(), "Buka Setelan Baterai untuk dAlarm.")
            }
        }
    }

    private fun safeStart(intent: Intent, fallbackMessage: String) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(appDetailsIntent())
            } catch (_: Exception) {
                Toast.makeText(this, fallbackMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun appDetailsIntent() = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:$packageName")
    )

    private fun finishAndEnter() {
        if (isFinishing) return
        OnboardingStatus.markEmergencyPermissionsDone(this)
        OnboardingStatus.markCompleted(this)
        OnboardingStatus.recordSnapshot(this)
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(MainActivity.EXTRA_APP_LOCK_VERIFIED, true)
        )
        finish()
    }
}
