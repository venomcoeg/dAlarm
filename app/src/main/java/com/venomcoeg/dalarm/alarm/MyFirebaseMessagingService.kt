package com.venomcoeg.dalarm.alarm

import android.content.Context
import android.os.PowerManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Event-driven FCM entry point. It performs no polling and keeps no service running. */
class MyFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data.isEmpty()) return

        val category = data[NotificationHelper.EXTRA_CATEGORY] ?: data["kategori"] ?: return
        val isUrgent = category.equals(NotificationHelper.CATEGORY_THEFT, ignoreCase = true) ||
            category.equals(NotificationHelper.CATEGORY_HELP, ignoreCase = true) ||
            category.equals(NotificationHelper.CATEGORY_WARNING, ignoreCase = true)

        var wakeLock: PowerManager.WakeLock? = null
        try {
            if (isUrgent) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "$packageName:dAlarmFcmAlert"
                )
                wakeLock.acquire(10_000L)
            }

            NotificationHelper.showAlarmNotification(
                context = this,
                kategori = category,
                pelaporNama = data["pelaporNama"].orEmpty(),
                pelaporUid = data["pelaporUid"].orEmpty(),
                nomorRumahBlok = data["nomorRumahBlok"].orEmpty(),
                rtId = data["rtId"].orEmpty(),
                waktuKejadian = data["waktuKejadian"].orEmpty(),
                detailIsi = data["detailIsi"].orEmpty(),
                judulRingkas = data["judulRingkas"].orEmpty(),
                latitude = data["latitude"].orEmpty(),
                longitude = data["longitude"].orEmpty()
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
}
