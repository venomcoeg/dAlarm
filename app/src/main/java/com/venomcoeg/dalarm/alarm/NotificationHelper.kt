package com.venomcoeg.dalarm.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.venomcoeg.dalarm.AlarmActivity
import com.venomcoeg.dalarm.R

object NotificationHelper {
    const val CHANNEL_EMERGENCY = "channel_darurat"
    const val CHANNEL_WARNING = "channel_waspada"
    const val CHANNEL_INFO = "channel_info"

    const val CATEGORY_THEFT = "pencurian"
    const val CATEGORY_HELP = "pertolongan"
    const val CATEGORY_WARNING = "waspada"
    const val CATEGORY_GATHERING = "kumpulan"
    const val CATEGORY_INFO = "info"

    const val EXTRA_CATEGORY = "alarm_kategori"
    const val EXTRA_REPORTER_NAME = "alarm_pelapor_nama"
    const val EXTRA_HOUSE = "alarm_nomor_rumah_blok"
    const val EXTRA_RT_ID = "alarm_rt_id"
    const val EXTRA_EVENT_TIME = "alarm_waktu_kejadian"
    const val EXTRA_DETAIL = "alarm_detail_isi"
    const val EXTRA_TITLE = "alarm_judul_ringkas"

    private val strongVibrationPattern = longArrayOf(0L, 700L, 250L, 700L, 250L, 1_000L)
    private val lightVibrationPattern = longArrayOf(0L, 250L, 300L, 250L)

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmAttributes = audioAttributes(AudioAttributes.USAGE_ALARM)
        val notificationAttributes = audioAttributes(AudioAttributes.USAGE_NOTIFICATION)

        val emergency = NotificationChannel(
            CHANNEL_EMERGENCY,
            "Darurat — Pencurian & Pertolongan",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Peringatan darurat warga yang memerlukan perhatian segera."
            enableVibration(true)
            vibrationPattern = strongVibrationPattern
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(soundUri(context, CATEGORY_THEFT), alarmAttributes)
            try {
                setBypassDnd(true)
            } catch (_: SecurityException) {
                // Bypass DND is honored only when the user granted policy access.
            }
        }

        val warning = NotificationChannel(
            CHANNEL_WARNING,
            "Waspada",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Peringatan kewaspadaan lingkungan."
            enableVibration(true)
            vibrationPattern = lightVibrationPattern
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(soundUri(context, CATEGORY_WARNING), notificationAttributes)
        }

        val info = NotificationChannel(
            CHANNEL_INFO,
            "Kumpulan & Info",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Informasi dan kegiatan warga."
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(soundUri(context, CATEGORY_INFO), notificationAttributes)
        }

        manager.createNotificationChannels(listOf(emergency, warning, info))
    }

    fun showAlarmNotification(
        context: Context,
        kategori: String,
        pelaporNama: String,
        nomorRumahBlok: String,
        rtId: String,
        waktuKejadian: String,
        detailIsi: String,
        judulRingkas: String
    ) {
        createNotificationChannels(context)
        val normalizedCategory = kategori.lowercase()
        val channelId = channelFor(normalizedCategory)
        val isUrgent = normalizedCategory == CATEGORY_THEFT || normalizedCategory == CATEGORY_HELP
        val showFullScreen = isUrgent || normalizedCategory == CATEGORY_WARNING
        val notificationId = (System.currentTimeMillis() and 0x7fffffff).toInt()

        val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CATEGORY, normalizedCategory)
            putExtra(EXTRA_REPORTER_NAME, pelaporNama)
            putExtra(EXTRA_HOUSE, nomorRumahBlok)
            putExtra(EXTRA_RT_ID, rtId)
            putExtra(EXTRA_EVENT_TIME, waktuKejadian)
            putExtra(EXTRA_DETAIL, detailIsi)
            putExtra(EXTRA_TITLE, judulRingkas)
        }
        val activityPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = buildString {
            if (pelaporNama.isNotBlank()) append(pelaporNama)
            if (nomorRumahBlok.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(nomorRumahBlok)
            }
            if (detailIsi.isNotBlank()) {
                if (isNotEmpty()) append(" — ")
                append(detailIsi)
            }
        }.ifBlank { "Ada laporan baru dari $rtId." }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(judulRingkas.ifBlank { categoryLabel(normalizedCategory) })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (showFullScreen) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(if (showFullScreen) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(if (showFullScreen) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(false)
            .setOngoing(false)
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, showFullScreen)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setSound(soundUri(context, normalizedCategory))
            if (isUrgent || normalizedCategory == CATEGORY_WARNING) {
                builder.setVibrate(if (isUrgent) strongVibrationPattern else lightVibrationPattern)
            }
        }
        val notification = builder.build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Android 13+ may deny notifications until the user grants POST_NOTIFICATIONS.
        }
    }

    fun soundUri(context: Context, kategori: String): Uri? {
        val (rawName, fallbackType) = when (kategori.lowercase()) {
            CATEGORY_THEFT, CATEGORY_HELP -> "alarm_darurat" to RingtoneManager.TYPE_ALARM
            CATEGORY_WARNING -> "alarm_waspada" to RingtoneManager.TYPE_NOTIFICATION
            else -> "alarm_info" to RingtoneManager.TYPE_NOTIFICATION
        }
        val rawResourceId = context.resources.getIdentifier(rawName, "raw", context.packageName)
        if (rawResourceId != 0) {
            return Uri.parse("android.resource://${context.packageName}/$rawResourceId")
        }
        return RingtoneManager.getDefaultUri(fallbackType)
    }

    private fun channelFor(category: String): String = when (category) {
        CATEGORY_THEFT, CATEGORY_HELP -> CHANNEL_EMERGENCY
        CATEGORY_WARNING -> CHANNEL_WARNING
        else -> CHANNEL_INFO
    }

    private fun categoryLabel(category: String): String = when (category) {
        CATEGORY_THEFT -> "Pencurian"
        CATEGORY_HELP -> "Pertolongan"
        CATEGORY_WARNING -> "Waspada"
        CATEGORY_GATHERING -> "Kumpulan"
        else -> "Info"
    }

    private fun audioAttributes(usage: Int): AudioAttributes = AudioAttributes.Builder()
        .setUsage(usage)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
}
