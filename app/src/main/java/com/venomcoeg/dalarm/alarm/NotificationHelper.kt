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
import com.venomcoeg.dalarm.MainActivity
import com.venomcoeg.dalarm.WargaCrosscheckEntryActivity
import com.venomcoeg.dalarm.model.InfoItem
import com.venomcoeg.dalarm.model.WargaCrosscheck
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_EMERGENCY = "channel_darurat"
    const val CHANNEL_INFO = "channel_info"
    const val CHANNEL_WARGA_CROSSCHECK = "channel_crosscheck_warga"

    const val ACTION_OPEN_CROSSCHECK = "com.venomcoeg.dalarm.action.OPEN_CROSSCHECK"
    const val EXTRA_CROSSCHECK_ID = "crosscheck_id"
    const val ACTION_OPEN_INFO = "com.venomcoeg.dalarm.action.OPEN_INFO"
    const val EXTRA_INFO_ID = "info_id"
    const val EXTRA_INFO_JUDUL = "info_judul"
    const val EXTRA_INFO_ISI = "info_isi"
    const val EXTRA_INFO_PENGIRIM = "info_pengirim"
    const val EXTRA_INFO_WAKTU = "info_waktu_kirim"
    const val EXTRA_INFO_GROUP_ID = "info_group_id"
    const val EXTRA_INFO_JENIS = "info_jenis"

    // Kategori terpadu: DARURAT (sirine + layar penuh) dan INFO (notifikasi biasa).
    const val CATEGORY_DARURAT = "darurat"
    const val CATEGORY_INFO = "info"

    // Kompatibilitas data lama sebelum kategori disatukan.
    private const val LEGACY_THEFT = "pencurian"
    private const val LEGACY_HELP = "pertolongan"

    const val EXTRA_CATEGORY = "alarm_kategori"
    const val EXTRA_REPORTER_NAME = "alarm_pelapor_nama"
    const val EXTRA_REPORTER_UID = "alarm_pelapor_uid"
    const val EXTRA_HOUSE = "alarm_nomor_rumah_blok"
    const val EXTRA_RT_ID = "alarm_rt_id"
    const val EXTRA_EVENT_TIME = "alarm_waktu_kejadian"
    const val EXTRA_ACTIVATION_TIME = "alarm_waktu_aktivasi"
    const val EXTRA_DETAIL = "alarm_detail_isi"
    const val EXTRA_TITLE = "alarm_judul_ringkas"
    const val EXTRA_LATITUDE = "alarm_latitude"
    const val EXTRA_LONGITUDE = "alarm_longitude"
    const val EXTRA_CRITERION = "alarm_kriteria"
    const val EXTRA_GROUP_ID = "alarm_group_id"

    fun shortReporterId(uid: String): String {
        val cleaned = uid.trim()
        return when {
            cleaned.isEmpty() -> "tidak tersedia"
            cleaned.length <= 8 -> cleaned
            else -> "${cleaned.take(8)}…"
        }
    }

    fun blockLabel(nomorRumahBlok: String): String {
        val cleaned = nomorRumahBlok.trim()
        return when {
            cleaned.isEmpty() -> "Blok belum diisi"
            cleaned.startsWith("blok", ignoreCase = true) -> cleaned
            else -> "Blok $cleaned"
        }
    }

    fun isUrgentCategory(category: String): Boolean {
        val clean = category.trim().lowercase(Locale.ROOT)
        return clean == CATEGORY_DARURAT || clean == LEGACY_THEFT || clean == LEGACY_HELP
    }

    private const val NOTIFICATION_ID_WARGA_BASE = 7000
    private const val NOTIFICATION_ID_INFO_BASE = 8000
    private val strongVibrationPattern = longArrayOf(0L, 700L, 250L, 700L, 250L, 1_000L)

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmAttributes = audioAttributes(AudioAttributes.USAGE_ALARM)
        val notificationAttributes = audioAttributes(AudioAttributes.USAGE_NOTIFICATION)

        val emergency = NotificationChannel(
            CHANNEL_EMERGENCY,
            "Darurat — Sirene & Layar Penuh",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alarm darurat warga (Pencurian, Pembegalan, Bencana, Perampokan, Kecelakaan, Bantuan Medis)."
            enableVibration(true)
            vibrationPattern = strongVibrationPattern
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(soundUri(context, CATEGORY_DARURAT), alarmAttributes)
            try {
                setBypassDnd(true)
            } catch (_: SecurityException) {
                // Bypass DND is honored only when the user granted policy access.
            }
        }

        val info = NotificationChannel(
            CHANNEL_INFO,
            "Info Lingkungan",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Berita duka, kerja bakti, kehilangan, pengumuman, dan kegiatan warga."
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(soundUri(context, CATEGORY_INFO), notificationAttributes)
        }

        val crosscheck = NotificationChannel(
            CHANNEL_WARGA_CROSSCHECK,
            "Crosscheck Warga Baru",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Pertanyaan ramah untuk memastikan apakah benar ada warga baru di lingkungan Anda."
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), notificationAttributes)
        }

        manager.createNotificationChannels(listOf(emergency, info, crosscheck))
    }

    fun showWargaCrosscheckNotification(context: Context, warga: WargaCrosscheck) {
        createNotificationChannels(context)
        val notificationId = wargaNotificationId(warga.id)
        val openIntent = Intent(context, WargaCrosscheckEntryActivity::class.java).apply {
            action = ACTION_OPEN_CROSSCHECK
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CROSSCHECK_ID, warga.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val detail = buildString {
            append("Apakah benar di lingkungan Anda ada warga baru?")
            if (warga.nama.isNotBlank()) {
                append("\nNama: ")
                append(warga.nama)
            }
            if (warga.alamat.isNotBlank()) {
                append("\nAlamat / Keterangan Rumah: ")
                append(warga.alamat)
            }
            if (warga.wilayah.isNotBlank()) {
                append("\nRT / Wilayah: ")
                append(warga.wilayah)
            }
            append("\nBuka dAlarm untuk memberi tanggapan.")
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_WARGA_CROSSCHECK)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Crosscheck Warga Baru")
            .setContentText("Apakah benar di lingkungan Anda ada warga baru?")
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(pendingIntent)

        val notification = builder.build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Android 13+ may deny notifications until the user grants POST_NOTIFICATIONS.
        }
    }

    fun cancelWargaCrosscheckNotification(context: Context, id: String) {
        try {
            NotificationManagerCompat.from(context).cancel(wargaNotificationId(id))
        } catch (_: Exception) {
            // Ignore cancellation failures.
        }
    }

    private fun wargaNotificationId(id: String): Int {
        val hash = if (id.isBlank()) 0 else id.hashCode() and 0x7FFFFFFF
        return NOTIFICATION_ID_WARGA_BASE + (hash % 100000)
    }

    fun showAlarmNotification(
        context: Context,
        kategori: String,
        pelaporNama: String,
        pelaporUid: String,
        nomorRumahBlok: String,
        rtId: String,
        waktuKejadian: String,
        detailIsi: String,
        judulRingkas: String,
        latitude: String,
        longitude: String,
        criterion: String = "",
        groupId: String = ""
    ) {
        createNotificationChannels(context)
        val normalizedCategory = kategori.trim().lowercase(Locale.ROOT)
        val isUrgent = isUrgentCategory(normalizedCategory)
        val channelId = if (isUrgent) CHANNEL_EMERGENCY else CHANNEL_INFO
        val notificationId = (System.currentTimeMillis() and 0x7fffffff).toInt()
        val activationTime = System.currentTimeMillis()

        val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CATEGORY, normalizedCategory)
            putExtra(EXTRA_REPORTER_NAME, pelaporNama)
            putExtra(EXTRA_REPORTER_UID, pelaporUid)
            putExtra(EXTRA_HOUSE, nomorRumahBlok)
            putExtra(EXTRA_RT_ID, rtId)
            putExtra(EXTRA_EVENT_TIME, waktuKejadian)
            putExtra(EXTRA_ACTIVATION_TIME, activationTime)
            putExtra(EXTRA_DETAIL, detailIsi)
            putExtra(EXTRA_TITLE, judulRingkas)
            putExtra(EXTRA_LATITUDE, latitude)
            putExtra(EXTRA_LONGITUDE, longitude)
            putExtra(EXTRA_CRITERION, criterion)
            putExtra(EXTRA_GROUP_ID, groupId)
        }
        val activityPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val reporterName = pelaporNama.trim().ifBlank { "Warga" }
        val shortId = shortReporterId(pelaporUid)
        val houseLabel = blockLabel(nomorRumahBlok)
        val criterionLabel = criterion.trim().uppercase(Locale.ROOT)
        val displayLabel = criterionLabel.ifBlank { categoryLabel(normalizedCategory) }
        val notificationTitle = buildString {
            if (isUrgent) append("DARURAT: ")
            append(if (isUrgent) displayLabel else judulRingkas.ifBlank { displayLabel })
            append(" — oleh ")
            append(reporterName)
            append(" (")
            append(houseLabel)
            append(" | ID: ")
            append(shortId)
            append(")")
        }
        val body = buildString {
            append("Pelapor: ")
            append(reporterName)
            append(" · ")
            append(houseLabel)
            if (rtId.isNotBlank()) {
                append(" · RT ")
                append(rtId.removePrefix("rt_"))
            }
            append(" · ID: ")
            append(shortId)
            if (waktuKejadian.isNotBlank()) {
                append("\nKejadian: ")
                append(waktuKejadian)
            }
            if (detailIsi.isNotBlank()) {
                append("\n")
                append(detailIsi)
            }
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(notificationTitle)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (isUrgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(if (isUrgent) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(if (isUrgent) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(false)
            .setOngoing(false)
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, isUrgent)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && isUrgent) {
            builder.setSound(soundUri(context, normalizedCategory))
            builder.setVibrate(strongVibrationPattern)
        }
        val notification = builder.build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Android 13+ may deny notifications until the user grants POST_NOTIFICATIONS.
        }
    }

    fun showInfoNotification(context: Context, info: InfoItem) {
        createNotificationChannels(context)
        val notificationId = infoNotificationId(info.id)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_INFO
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_INFO_ID, info.id)
            putExtra(EXTRA_INFO_JUDUL, info.judul)
            putExtra(EXTRA_INFO_ISI, info.isi)
            putExtra(EXTRA_INFO_PENGIRIM, info.pengirimNama)
            putExtra(EXTRA_INFO_WAKTU, info.waktuKirim)
            putExtra(EXTRA_INFO_GROUP_ID, info.groupId)
            putExtra(EXTRA_INFO_JENIS, info.jenis)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val sender = info.pengirimNama.trim().ifBlank { "Warga" }
        val body = buildString {
            append("Dari: ")
            append(sender)
            append(" · ")
            append(info.jenis.ifBlank { "Info Lingkungan" })
            if (info.isi.isNotBlank()) {
                append("\n")
                append(info.isi)
            }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_INFO)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("INFO: ${info.judul.ifBlank { info.jenis.ifBlank { "Info Lingkungan" } }}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(pendingIntent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Android 13+ may deny notifications until the user grants POST_NOTIFICATIONS.
        }
    }

    private fun infoNotificationId(id: String): Int {
        val hash = if (id.isBlank()) 0 else id.hashCode() and 0x7FFFFFFF
        return NOTIFICATION_ID_INFO_BASE + (hash % 100000)
    }

    fun soundUri(context: Context, kategori: String): Uri? {
        val urgent = isUrgentCategory(kategori)
        val rawName = if (urgent) "alarm_darurat" else "alarm_info"
        val fallbackType = if (urgent) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        val rawResourceId = context.resources.getIdentifier(rawName, "raw", context.packageName)
        if (rawResourceId != 0) {
            return Uri.parse("android.resource://${context.packageName}/$rawResourceId")
        }
        return RingtoneManager.getDefaultUri(fallbackType)
    }

    private fun categoryLabel(category: String): String =
        if (isUrgentCategory(category)) "DARURAT" else "INFO"

    private fun audioAttributes(usage: Int): AudioAttributes = AudioAttributes.Builder()
        .setUsage(usage)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
}
