package com.venomcoeg.dalarm.data

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

object OnboardingStatus {
    private const val PREFERENCES = "dalarm_onboarding"
    private const val KEY_COMPLETED = "onboarding_completed"
    private const val KEY_EMERGENCY_PERMISSIONS_DONE = "onboarding_permissions_done"
    private const val KEY_AUTOSTART_ACKNOWLEDGED = "autostart_acknowledged"
    private const val KEY_SNAPSHOT_SAVED = "permission_snapshot_saved"
    private const val KEY_NOTIFICATIONS = "snapshot_notifications"
    private const val KEY_FULLSCREEN = "snapshot_fullscreen"
    private const val KEY_BATTERY = "snapshot_battery"
    private const val KEY_AUTOSTART = "snapshot_autostart"

    fun isCompleted(context: Context): Boolean =
        preferences(context).getBoolean(KEY_COMPLETED, false)

    fun markCompleted(context: Context) {
        preferences(context).edit().putBoolean(KEY_COMPLETED, true).apply()
    }

    /** Satu kali tampil tepat setelah aktivasi Group ID + Key ID berhasil. */
    fun isEmergencyPermissionsDone(context: Context): Boolean =
        preferences(context).getBoolean(KEY_EMERGENCY_PERMISSIONS_DONE, false)

    fun markEmergencyPermissionsDone(context: Context) {
        preferences(context).edit().putBoolean(KEY_EMERGENCY_PERMISSIONS_DONE, true).apply()
    }

    fun isAutostartAcknowledged(context: Context): Boolean =
        preferences(context).getBoolean(KEY_AUTOSTART_ACKNOWLEDGED, false)

    fun setAutostartAcknowledged(context: Context, acknowledged: Boolean) {
        preferences(context).edit().putBoolean(KEY_AUTOSTART_ACKNOWLEDGED, acknowledged).apply()
    }

    fun snapshot(context: Context): Map<String, Boolean> {
        val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val fullscreenAllowed = if (Build.VERSION.SDK_INT >= 34) {
            try {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.canUseFullScreenIntent()
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }
        val batteryAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                powerManager.isIgnoringBatteryOptimizations(context.packageName)
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }
        return mapOf(
            KEY_NOTIFICATIONS to notificationsAllowed,
            KEY_FULLSCREEN to fullscreenAllowed,
            KEY_BATTERY to batteryAllowed,
            KEY_AUTOSTART to isAutostartAcknowledged(context)
        )
    }

    fun recordSnapshot(context: Context) {
        val current = snapshot(context)
        preferences(context).edit()
            .putBoolean(KEY_SNAPSHOT_SAVED, true)
            .putBoolean(KEY_NOTIFICATIONS, current.getValue(KEY_NOTIFICATIONS))
            .putBoolean(KEY_FULLSCREEN, current.getValue(KEY_FULLSCREEN))
            .putBoolean(KEY_BATTERY, current.getValue(KEY_BATTERY))
            .putBoolean(KEY_AUTOSTART, current.getValue(KEY_AUTOSTART))
            .apply()
    }

    /** Returns permissions that changed from granted to denied and stores the current state. */
    fun findRevokedPermissions(context: Context): List<String> {
        val current = snapshot(context)
        val prefs = preferences(context)
        val previousExists = prefs.getBoolean(KEY_SNAPSHOT_SAVED, false)
        val previous = mapOf(
            KEY_NOTIFICATIONS to prefs.getBoolean(KEY_NOTIFICATIONS, false),
            KEY_FULLSCREEN to prefs.getBoolean(KEY_FULLSCREEN, false),
            KEY_BATTERY to prefs.getBoolean(KEY_BATTERY, false),
            KEY_AUTOSTART to prefs.getBoolean(KEY_AUTOSTART, false)
        )
        prefs.edit()
            .putBoolean(KEY_SNAPSHOT_SAVED, true)
            .putBoolean(KEY_NOTIFICATIONS, current.getValue(KEY_NOTIFICATIONS))
            .putBoolean(KEY_FULLSCREEN, current.getValue(KEY_FULLSCREEN))
            .putBoolean(KEY_BATTERY, current.getValue(KEY_BATTERY))
            .putBoolean(KEY_AUTOSTART, current.getValue(KEY_AUTOSTART))
            .apply()

        if (!previousExists) return emptyList()
        return buildList {
            if (previous.getValue(KEY_NOTIFICATIONS) && !current.getValue(KEY_NOTIFICATIONS)) {
                add("Izin notifikasi")
            }
            if (previous.getValue(KEY_FULLSCREEN) && !current.getValue(KEY_FULLSCREEN)) {
                add("Tampil di layar terkunci")
            }
            if (previous.getValue(KEY_BATTERY) && !current.getValue(KEY_BATTERY)) {
                add("Penghemat baterai")
            }
            if (previous.getValue(KEY_AUTOSTART) && !current.getValue(KEY_AUTOSTART)) {
                add("Mulai otomatis")
            }
        }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
