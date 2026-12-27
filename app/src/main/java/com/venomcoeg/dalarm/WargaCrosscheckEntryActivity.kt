package com.venomcoeg.dalarm

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.venomcoeg.dalarm.alarm.NotificationHelper
import com.venomcoeg.dalarm.data.WargaCrosscheckParser
import com.venomcoeg.dalarm.data.WargaCrosscheckRepository
import com.venomcoeg.dalarm.model.WargaCrosscheck
import java.util.Locale

/**
 * Pintu masuk aman untuk pengumuman warga baru dari share sheet WhatsApp /
 * aplikasi lain, deep link dalarm://warga-baru, dan tap notifikasi.
 *
 * Activity ini hanya menyimpan data ke penyimpanan lokal lalu meneruskan
 * pengguna ke LoginActivity/MainActivity sehingga seluruh gerbang keamanan
 * (login, onboarding, app lock, PIN) tetap berlaku.
 */
class WargaCrosscheckEntryActivity : Activity() {
    private lateinit var repository: WargaCrosscheckRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = WargaCrosscheckRepository(this)
        val shouldOpenApp = processIntent(intent)
        if (shouldOpenApp) routeToApp()
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (processIntent(intent)) routeToApp()
        finish()
    }

    private fun processIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action.orEmpty()
        if (action == NotificationHelper.ACTION_OPEN_CROSSCHECK) return true

        if (action == Intent.ACTION_SEND) {
            val shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            val parsed = WargaCrosscheckParser.parseSharedText(shared, "share")
            return accept(parsed)
        }

        if (action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return false
            if (!uri.scheme.equals("dalarm", ignoreCase = true)) return false
            if (!uri.host.equals("warga-baru", ignoreCase = true)) return false

            val path = uri.pathSegments.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
            if (path == "open") return true

            val parsed = WargaCrosscheckParser.parseDeepLink(uri)
            if (parsed != null) {
                accept(parsed)
                return true
            }
            // Link pembuka biasa tanpa payload tetap membuka aplikasi.
            val hasPayload = !uri.getQueryParameter("data").isNullOrBlank() ||
                !uri.getQueryParameter("text").isNullOrBlank() ||
                !uri.getQueryParameter("q").isNullOrBlank() ||
                !uri.getQueryParameter("payload").isNullOrBlank() ||
                !uri.getQueryParameter("nama").isNullOrBlank() ||
                !uri.getQueryParameter("alamat").isNullOrBlank()
            if (hasPayload) {
                Toast.makeText(
                    applicationContext,
                    "Data pengumuman warga baru tidak dikenali.",
                    Toast.LENGTH_LONG
                ).show()
            }
            return true
        }

        return false
    }

    private fun accept(parsed: WargaCrosscheck?): Boolean {
        if (parsed == null) {
            Toast.makeText(
                applicationContext,
                "Data pengumuman warga baru tidak dikenali.",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        return try {
            val result = repository.upsert(parsed)
            if (!result.item.isResponded) {
                NotificationHelper.showWargaCrosscheckNotification(applicationContext, result.item)
            }
            Toast.makeText(
                applicationContext,
                "Pengumuman warga baru diterima. Buka dAlarm untuk konfirmasi.",
                Toast.LENGTH_LONG
            ).show()
            true
        } catch (_: Exception) {
            Toast.makeText(
                applicationContext,
                "Gagal menyimpan pengumuman warga baru.",
                Toast.LENGTH_LONG
            ).show()
            false
        }
    }

    private fun routeToApp() {
        try {
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        } catch (_: Exception) {
            // Abaikan; pengguna tetap bisa membuka aplikasi secara manual.
        }
    }
}
