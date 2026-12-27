package com.venomcoeg.dalarm.alarm

import android.content.Context
import android.os.PowerManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.venomcoeg.dalarm.data.AuthRepository
import com.venomcoeg.dalarm.data.InfoRepository
import com.venomcoeg.dalarm.data.WargaCrosscheckParser
import com.venomcoeg.dalarm.data.WargaCrosscheckRepository
import com.venomcoeg.dalarm.model.InfoItem
import com.venomcoeg.dalarm.util.RtIdNormalizer
import java.util.Locale

/** Event-driven FCM entry point. It performs no polling and keeps no service running. */
class MyFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data.isEmpty()) return

        val session = AuthRepository(applicationContext).currentSession()
        val payloadGroupId = firstValue(data, "groupId", NotificationHelper.EXTRA_GROUP_ID)
            .uppercase(Locale.ROOT)
        if (payloadGroupId.isNotBlank() &&
            (session == null || payloadGroupId != session.effectiveGroupId)
        ) {
            // Isolasi wilayah: abaikan pesan yang bukan milik Group ID perangkat ini.
            return
        }

        if (isWargaBaruPayload(data)) {
            handleWargaBaru(data, session?.rtId.orEmpty(), session?.effectiveGroupId.orEmpty())
            return
        }

        val category = firstValue(
            data,
            NotificationHelper.EXTRA_CATEGORY,
            "kategori"
        ).lowercase(Locale.ROOT)
        val isUrgent = NotificationHelper.isUrgentCategory(category) ||
            firstValue(data, "type").equals(NotificationHelper.CATEGORY_DARURAT, ignoreCase = true)

        if (!isUrgent) {
            handleInfo(
                data,
                payloadGroupId.ifBlank { session?.effectiveGroupId.orEmpty() },
                session?.rtId.orEmpty()
            )
            return
        }

        var wakeLock: PowerManager.WakeLock? = null
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "$packageName:dAlarmFcmAlert"
            )
            wakeLock.acquire(10_000L)

            NotificationHelper.showAlarmNotification(
                context = this,
                kategori = category.ifBlank { NotificationHelper.CATEGORY_DARURAT },
                pelaporNama = firstValue(data, "pelaporNama"),
                pelaporUid = firstValue(data, "pelaporUid"),
                nomorRumahBlok = firstValue(data, "nomorRumahBlok"),
                rtId = firstValue(data, "rtId"),
                waktuKejadian = firstValue(data, "waktuKejadian"),
                detailIsi = firstValue(data, "detailIsi"),
                judulRingkas = firstValue(data, "judulRingkas"),
                latitude = firstValue(data, "latitude"),
                longitude = firstValue(data, "longitude"),
                criterion = firstValue(data, "criterion", "kriteria"),
                groupId = payloadGroupId.ifBlank { session?.effectiveGroupId.orEmpty() }
            )
        } catch (_: Exception) {
            // Notification failures must not keep a wake lock or crash the FCM handler.
        } finally {
            try {
                if (wakeLock?.isHeld == true) wakeLock.release()
            } catch (_: RuntimeException) {
                // The timeout is an additional safety net if release races with system timeout.
            }
        }
    }

    private fun handleInfo(data: Map<String, String>, groupId: String, fallbackRtId: String) {
        try {
            val judul = firstValue(data, "judul", "judulRingkas").trim()
            val isi = firstValue(data, "isi", "detailIsi").trim()
            if (judul.isBlank() && isi.isBlank()) return
            val rtId = RtIdNormalizer.normalize(firstValue(data, "rtId"))
                .ifBlank { RtIdNormalizer.normalize(fallbackRtId) }
            val info = InfoItem(
                id = firstValue(data, "infoId", "id").ifBlank {
                    "info-" + (judul + isi).hashCode().toUInt().toString(16)
                },
                groupId = groupId,
                jenis = firstValue(data, "jenis").ifBlank { "Info Lingkungan" },
                judul = judul.ifBlank { "Info Lingkungan" },
                isi = isi,
                pengirimUid = firstValue(data, "pengirimUid", "pelaporUid"),
                pengirimNama = firstValue(data, "pengirimNama", "pelaporNama").ifBlank { "Warga" },
                nomorRumahBlok = firstValue(data, "nomorRumahBlok"),
                rtId = rtId,
                waktuKirim = firstValue(data, "waktuKirim", "timestamp")
                    .toLongOrNull() ?: System.currentTimeMillis()
            )
            InfoRepository(applicationContext).cacheIncoming(info)
            NotificationHelper.showInfoNotification(applicationContext, info)
        } catch (_: Exception) {
            // Payload info yang gagal diproses tidak boleh membuat layanan crash.
        }
    }

    private fun isWargaBaruPayload(data: Map<String, String>): Boolean {
        val type = data["type"] ?: data["jenis"] ?: data["event"] ?: data["kind"]
        return type != null && type.equals(PAYLOAD_WARGA_BARU, ignoreCase = true)
    }

    private fun handleWargaBaru(data: Map<String, String>, sessionRtId: String, sessionGroupId: String) {
        try {
            val rtId = RtIdNormalizer.normalize(firstValue(data, "rtId", "rt_id"))
            val normalizedSessionRtId = RtIdNormalizer.normalize(sessionRtId)
            val groupId = firstValue(data, "groupId").trim()
            if (groupId.isNotBlank() && sessionGroupId.isNotBlank() &&
                !groupId.equals(sessionGroupId, ignoreCase = true)
            ) return
            if (rtId.isNotBlank() && normalizedSessionRtId.isNotBlank() &&
                !normalizedSessionRtId.equals(rtId, ignoreCase = true)
            ) return

            val parsed = WargaCrosscheckParser.fromKeyValues(data, "fcm") ?: return
            val enriched = if (parsed.rtId.isBlank() && normalizedSessionRtId.isNotBlank()) {
                parsed.copy(rtId = normalizedSessionRtId)
            } else {
                parsed
            }
            val result = WargaCrosscheckRepository(applicationContext).upsert(enriched)
            if (!result.item.isResponded) {
                NotificationHelper.showWargaCrosscheckNotification(applicationContext, result.item)
            }
        } catch (_: Exception) {
            // Payload warga baru yang gagal diproses tidak boleh membuat layanan crash.
        }
    }

    private fun firstValue(data: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val value = data[key]
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    companion object {
        private const val PAYLOAD_WARGA_BARU = "warga_baru"
    }
}
